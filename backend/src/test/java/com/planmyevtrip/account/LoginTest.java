package com.planmyevtrip.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class LoginTest {
    static final String PASSWORD = "a long test phrase";
    @TempDir static Path dir;
    @LocalServerPort int port;
    @Autowired Accounts accounts;
    @Autowired JdbcClient db;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) throws Exception {
        Files.writeString(dir.resolve("sources.json"), "{\"sources\":[]}");
        Files.writeString(dir.resolve("stations.json"), "{\"stations\":[{\"id\":\"abc\",\"name\":\"A\",\"lat\":7.0,\"lng\":80.0,\"sources\":[],\"plugs\":[],\"currents\":[],\"chargers\":[]}]}");
        r.add("app.data-dir", dir::toString);
        r.add("app.state-dir", dir::toString);
        r.add("app.owner", () -> "boss");
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:t;DB_CLOSE_DELAY=-1");
    }

    record Reply(int getStatus, String getContentAsString, String cookie, String setCookie) {}

    Reply send(String method, String path, String body, String cookie, String ip, boolean csrf) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("CF-Connecting-IP", ip)
                .header("Content-Type", "application/json").header("Cookie", "XSRF-TOKEN=t0ken" + (cookie == null ? "" : "; " + cookie))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (csrf) b.header("X-XSRF-TOKEN", "t0ken");
        HttpResponse<String> r = HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
        String set = r.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith("planmyevtrip=")).findFirst().orElse("");
        return new Reply(r.statusCode(), r.body(), set.split(";")[0], set);
    }

    Reply json(String path, String body, String cookie, String ip) throws Exception {
        return send("POST", "/api/v1" + path, body, cookie, ip, true);
    }

    String join(String user, String token) throws Exception {
        Reply r = json("/auth/accept", "{\"token\":\"%s\",\"password\":\"%s\"}".formatted(token, PASSWORD), null, "9.9.9." + user.length());
        assertThat(r.getStatus()).isEqualTo(200);
        return r.cookie();
    }

    String owner() throws Exception {
        long id = accounts.people().stream().filter(p -> p.role().equals("OWNER")).findFirst().orElseThrow().id();
        return join("boss", accounts.newInvite(id));
    }

    int status(String path, String c) throws Exception {
        return send("GET", "/api/v1" + path, null, c, "7.7.7.7", false).getStatus();
    }

    @Test
    void nothingIsServedWithoutLogin() throws Exception {
        for (String p : new String[] {"/stations", "/stations/abc", "/stations/abc/nearby", "/live", "/places?q=kandy", "/admin/people", "/admin/sources", "/auth/me", "/unknown"}) {
            Reply r = send("GET", "/api/v1" + p, null, null, "7.7.7.8", false);
            assertThat(r.getStatus()).as(p).isEqualTo(401);
            assertThat(r.getContentAsString()).as(p).isEmpty();
        }
        assertThat(json("/trip", "{}", null, "1.1.1.1").getStatus()).isEqualTo(401);
        assertThat(send("GET", "/actuator/health", null, null, "7.7.7.8", false).getStatus()).isEqualTo(200);
    }

    @Test
    void loginNeedsTheRightPasswordAndTheCsrfToken() throws Exception {
        join("ann", accounts.invite("Ann"));
        String good = "{\"username\":\"ANN \",\"password\":\"" + PASSWORD + "\"}";
        assertThat(send("POST", "/api/v1/auth/login", good, null, "2.2.2.1", false).getStatus()).isIn(401, 403);
        Reply wrong = json("/auth/login", "{\"username\":\"ann\",\"password\":\"no\"}", null, "2.2.2.1");
        Reply nobody = json("/auth/login", "{\"username\":\"zed\",\"password\":\"no\"}", null, "2.2.2.1");
        assertThat(wrong.getStatus()).isEqualTo(401);
        assertThat(wrong.getContentAsString()).isEqualTo(nobody.getContentAsString()); // does not reveal who has an account
        Reply ok = json("/auth/login", good, null, "2.2.2.1");
        String c = ok.cookie();
        assertThat(ok.setCookie()).contains("HttpOnly", "SameSite=Lax");
        assertThat(status("/stations", c)).isEqualTo(200);
        assertThat(json("/auth/logout", "", c, "2.2.2.1").getStatus()).isEqualTo(204);
        assertThat(status("/stations", c)).isEqualTo(401);
    }

    @Test
    void wrongTriesAreLimited() throws Exception {
        join("bob", accounts.invite("bob"));
        for (int i = 0; i < 6; i++) json("/auth/login", "{\"username\":\"bob\",\"password\":\"no\"}", null, "3.3.3.3");
        String good = "{\"username\":\"bob\",\"password\":\"" + PASSWORD + "\"}";
        assertThat(json("/auth/login", good, null, "3.3.3.3").getStatus()).isEqualTo(429);
        assertThat(json("/auth/login", good, null, "3.3.3.4").getStatus()).isEqualTo(200); // a stranger cannot lock bob out
    }

    @Test
    void invitationsWorkOnceAndExpire() throws Exception {
        String t = accounts.invite("cat");
        assertThatThrownBy(() -> accounts.accept(t, "short")).isInstanceOf(Accounts.BadRequest.class);
        join("cat", t);
        assertThatThrownBy(() -> accounts.accept(t, PASSWORD)).isInstanceOf(Accounts.BadRequest.class);
        String old = accounts.invite("dan");
        db.sql("update account set invite_expires = dateadd(day, -1, current_timestamp) where username = 'dan'").update();
        assertThatThrownBy(() -> accounts.invited(old)).isInstanceOf(Accounts.BadRequest.class);
        assertThatThrownBy(() -> accounts.invite("cat")).hasMessageContaining("already used");
        assertThat(db.sql("select count(*) from account where invite_hash = ? or password_hash like ?").params(t, "%" + PASSWORD + "%").query(Integer.class).single()).isZero();
    }

    @Test
    void onlyTheOwnerManagesPeopleAndBlockingWorksAtOnce() throws Exception {
        String boss = owner(), eve = join("eve", accounts.invite("eve"));
        assertThat(Files.exists(dir.resolve("owner-invite.txt"))).isFalse();
        long id = accounts.people().stream().filter(p -> p.username().equals("eve")).findFirst().orElseThrow().id();
        long bossId = accounts.people().stream().filter(p -> p.username().equals("boss")).findFirst().orElseThrow().id();
        assertThat(status("/admin/people", eve)).isEqualTo(403);
        assertThat(json("/admin/people", "{\"username\":\"friend\"}", eve, "4.4.4.4").getStatus()).isEqualTo(403);
        assertThat(status("/admin/people", boss)).isEqualTo(200);
        assertThat(json("/admin/people/" + id + "/block", "", boss, "4.4.4.4").getStatus()).isEqualTo(204);
        assertThat(status("/stations", eve)).isEqualTo(401);
        assertThat(json("/auth/login", "{\"username\":\"eve\",\"password\":\"" + PASSWORD + "\"}", null, "4.4.4.5").getStatus()).isEqualTo(401);
        assertThat(json("/admin/people/" + bossId + "/block", "", boss, "4.4.4.4").getStatus()).isEqualTo(422);
        assertThat(send("DELETE", "/api/v1/admin/people/" + id, null, boss, "4.4.4.4", true).getStatus()).isEqualTo(204);
        assertThat(accounts.people()).noneMatch(p -> p.username().equals("eve"));
    }

    @Test
    void activityIsCountedWithoutTypedText() throws Exception {
        String c = join("fay", accounts.invite("fay"));
        for (int i = 0; i < 2; i++) json("/events", "{\"kind\":\"open\",\"id\":\"abc\"}", c, "5.5.5.5");
        json("/events", "{\"kind\":\"search\",\"id\":\"12 Home Road\"}", c, "5.5.5.5");
        json("/events", "{\"kind\":\"<script>\",\"id\":\"abc\"}", c, "5.5.5.5");
        assertThat(accounts.activity(30).stream().filter(a -> a.username().equals("fay")).map(a -> a.kind() + ":" + a.item() + ":" + a.times()))
                .containsExactlyInAnyOrder("open:abc:2", "search::1");
        assertThat(accounts.people()).anyMatch(p -> p.username().equals("fay") && p.lastSeen() != null);
    }

    @Test
    void oneAccountCannotSendTooMuch() throws Exception {
        String c = join("gus", accounts.invite("gus"));
        int last = 0;
        for (int i = 0; i < 13; i++) last = json("/trip", "{\"maxExtraMinutes\":0}", c, "6.6.6.6").getStatus(); // 13 > 2 x 6, whichever minute it starts in
        assertThat(last).isEqualTo(429);
    }
}
