package com.planmyevtrip.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The site as it is hosted: open to everyone, with no way to sign in. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.login=off")
class PublicTest {
    @TempDir static Path dir;
    @LocalServerPort int port;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry r) throws Exception {
        Files.writeString(dir.resolve("sources.json"), "{\"sources\":[]}");
        Files.writeString(dir.resolve("stations.json"), "{\"stations\":[{\"id\":\"abc\",\"name\":\"A\",\"lat\":7.0,\"lng\":80.0,\"sources\":[],\"plugs\":[],\"currents\":[],\"chargers\":[]}]}");
        r.add("app.data-dir", dir::toString);
        r.add("app.state-dir", dir::toString);
        r.add("spring.datasource.url", () -> "jdbc:h2:mem:p;DB_CLOSE_DELAY=-1");
    }

    HttpResponse<String> send(String method, String path, String body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).header("Content-Type", "application/json")
                .header("Cookie", "XSRF-TOKEN=t0ken").header("X-XSRF-TOKEN", "t0ken")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void everyoneCanUseTheMapWithoutASession() throws Exception {
        for (String p : new String[] {"/api/v1/stations", "/api/v1/stations/abc", "/api/v1/live", "/api/v1/auth/me", "/actuator/health"}) {
            var r = send("GET", p, null);
            assertThat(r.statusCode()).as(p).isEqualTo(200);
            assertThat(r.headers().allValues("Set-Cookie")).as(p).noneMatch(c -> c.startsWith("planmyevtrip="));
        }
    }

    @Test
    void nobodyCanSignInOrReachTheOwnerPages() throws Exception {
        for (String p : new String[] {"/api/v1/admin/people", "/api/v1/admin/activity", "/api/v1/admin/sources", "/actuator/env"}) {
            assertThat(send("GET", p, null).statusCode()).as(p).isEqualTo(401);
        }
        for (String p : new String[] {"/api/v1/auth/login", "/api/v1/auth/invite", "/api/v1/auth/accept", "/api/v1/admin/people"}) {
            assertThat(send("POST", p, "{}").statusCode()).as(p).isEqualTo(401);
        }
        assertThat(dir.resolve("owner-invite.txt")).doesNotExist();
    }
}
