package com.planmyevtrip.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.login=off")
class ReportsTest {
    @TempDir static Path dir;
    static int next;
    @LocalServerPort int port;
    @Autowired JdbcClient db;
    @Autowired Reports reports;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) throws Exception {
        Files.writeString(dir.resolve("sources.json"), "{\"sources\":[]}");
        Files.writeString(dir.resolve("stations.json"), "{\"stations\":[{\"id\":\"abc\",\"name\":\"A\",\"lat\":7.0,\"lng\":80.0,\"sources\":[],\"plugs\":[],\"currents\":[],\"chargers\":[]}]}");
        r.add("app.data-dir", dir::toString);
        r.add("app.state-dir", dir::toString);
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:r;DB_CLOSE_DELAY=-1");
    }

    record Person(String device, String ip) {}

    Person person() {
        next++;
        return new Person("00000000-0000-4000-8000-%012d".formatted(next), "10.1.%d.%d".formatted(next / 250, next % 250 + 1));
    }

    @BeforeEach
    void empty() {
        db.sql("delete from report").update();
        reports.show(-1, true); // forgets the remembered summary
    }

    HttpResponse<String> send(String method, String path, String body, Person p, String key) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path)).header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=t").header("X-XSRF-TOKEN", "t").header("CF-Connecting-IP", p.ip()).header("X-Device", p.device())
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (key != null) b.header("X-Moderator", key);
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    int report(Person p, String kind, String note) throws Exception {
        return send("POST", "/stations/abc/reports", "{\"kind\":\"%s\",\"note\":\"%s\"}".formatted(kind, note), p, null).statusCode();
    }

    String list(Person p) throws Exception {
        return send("GET", "/stations/abc/reports", null, p, null).body();
    }

    Reports.Summary summary() {
        return reports.summaries().get("abc");
    }

    void age(int days) {
        db.sql("update report set created_at = ?").param(OffsetDateTime.now().minusDays(days)).update();
        reports.show(-1, true);
    }

    @Test
    void differentPeopleAreCountedAndANewerWorkingReportClearsTheWarning() throws Exception {
        Person a = person(), b = person(), c = person();
        assertThat(summary()).isNull();
        assertThat(report(a, "BROKEN", "Screen is dead")).isEqualTo(200);
        assertThat(summary()).matches(s -> s.problem() && s.people() == 1 && s.kind().equals("BROKEN"));
        assertThat(report(new Person(person().device(), a.ip()), "BROKEN", "")).isEqualTo(200); // same address, other browser
        assertThat(summary().people()).isEqualTo(1);
        report(b, "GONE", "");
        assertThat(summary()).matches(s -> s.problem() && s.people() == 2 && s.kind().equals("GONE"));
        report(c, "WORKING", "");
        assertThat(summary()).matches(s -> !s.problem() && s.people() == 1);
        assertThat(send("GET", "/reports", null, a, null).body()).contains("\"abc\"").doesNotContain(a.ip());
    }

    @Test
    void aSecondReportReplacesTheFirstButKeepsTheTip() throws Exception {
        Person a = person();
        report(a, "TIP", "Ask the guard for the key");
        report(a, "BROKEN", "one");
        report(a, "WORKING", "two");
        assertThat(list(a)).contains("Ask the guard", "two").doesNotContain("\"one\"");
        assertThat(summary().problem()).isFalse();
    }

    @Test
    void oldReportsStopCountingAndAreDeletedLater() throws Exception {
        Person a = person();
        report(a, "BROKEN", "old one");
        age(31);
        assertThat(summary()).isNull();
        assertThat(list(a)).contains("old one");
    }

    @Test
    void notesCannotHoldLinksOrPhoneNumbersAndMayBeSinhalaOrTamil() throws Exception {
        for (String bad : new String[] {"see www.spam.example", "https://x.y", "cheap at spam.lk now", "mail a@b.c", "call 077 123 4567", "+94-77-123-4567", "x".repeat(201)}) {
            assertThatThrownBy(() -> Reports.clean(bad)).as(bad).isInstanceOf(Reports.BadReport.class);
        }
        for (String good : new String[] {"ක්‍රියා කරයි", "வேலை செய்யவில்லை", "Rs. 120 per kWh, open 8.00-17.00. Broken since 2026-12-20", "Two guns.One works", "2026-12-20 8.00-17.30, 2026-12-21 9:00-17:00"}) {
            assertThat(Reports.clean(good)).isEqualTo(good);
        }
        assertThat(Reports.clean(" a\n\n b\u202Ec ")).isEqualTo("a b c");
        assertThat(report(person(), "TIP", "")).isEqualTo(422);
        assertThat(report(person(), "NICE", "x")).isEqualTo(422);
        assertThat(send("POST", "/stations/nope/reports", "{\"kind\":\"WORKING\"}", person(), null).statusCode()).isEqualTo(404);
    }

    @Test
    void onlyTheSameBrowserCanDeleteAReport() throws Exception {
        Person a = person(), b = person();
        report(a, "BROKEN", "mine");
        long id = db.sql("select id from report").query(Long.class).single();
        assertThat(list(a)).contains("\"mine\":true");
        assertThat(list(b)).contains("\"mine\":false");
        assertThat(send("DELETE", "/reports/" + id, null, b, null).statusCode()).isEqualTo(422);
        assertThat(send("DELETE", "/reports/" + id, null, a, null).statusCode()).isEqualTo(204);
        assertThat(summary()).isNull();
    }

    @Test
    void threePeopleHideANoteAndTheOwnerDecides() throws Exception {
        Person a = person();
        report(a, "BROKEN", "rude words");
        long id = db.sql("select id from report").query(Long.class).single();
        Person same = person();
        for (int i = 0; i < 4; i++) send("POST", "/reports/" + id + "/flag", null, same, null);
        assertThat(list(a)).contains("rude words"); // one person cannot hide it alone
        send("POST", "/reports/" + id + "/flag", null, person(), null);
        send("POST", "/reports/" + id + "/flag", null, person(), null);
        assertThat(list(a)).isEqualTo("[]");
        assertThat(summary()).isNull();

        Path file = dir.resolve("moderator-link.txt");
        assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file))).isEqualTo("rw-------");
        String link = Files.readString(file).strip(), key = link.substring(link.lastIndexOf('/') + 1);
        assertThat(send("GET", "/moderate", null, a, null).statusCode()).isEqualTo(422);
        assertThat(send("GET", "/moderate", null, a, key).body()).contains("rude words", "\"flags\":3");
        assertThat(send("POST", "/moderate/" + id + "/show", null, a, key).statusCode()).isEqualTo(200);
        assertThat(list(a)).contains("rude words");
        assertThat(send("POST", "/moderate/" + id + "/hide", null, a, "wrong").statusCode()).isEqualTo(422);
        send("POST", "/moderate/" + id + "/hide", null, a, key);
        assertThat(list(a)).isEqualTo("[]");
    }

    @Test
    void guessingAndFloodingAreStopped() throws Exception {
        Person a = person();
        for (int i = 0; i < 10; i++) send("GET", "/moderate", null, a, "wrong" + i);
        assertThat(send("GET", "/moderate", null, a, "wrong").statusCode()).isEqualTo(429);
        Person b = person();
        for (int i = 0; i < 5; i++) assertThat(report(b, "WORKING", "")).isEqualTo(200);
        assertThat(report(b, "WORKING", "")).isEqualTo(429);
    }
}
