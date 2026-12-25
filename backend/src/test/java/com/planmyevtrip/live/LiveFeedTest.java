package com.planmyevtrip.live;

import static org.assertj.core.api.Assertions.assertThat;

import com.planmyevtrip.station.StationStore.LiveConfig;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class LiveFeedTest {
    static final String GOOD = """
        {"status":"success","data":[
         {"id":"1","status":"Available","ConnectorType1":"CHADEMO","ConnectorStatus1":"Available","ConnectorType2":"CCS2","ConnectorStatus2":"Busy","ConnectorType3":"BLANK","ConnectorStatus3":"Available"},
         {"id":"2","status":"Occupied","ConnectorType1":"TYPE2","ConnectorStatus1":"Busy","ConnectorType2":"BLANK","ConnectorStatus2":"Available"},
         {"id":"3","status":"Offline","ConnectorType1":"TYPE2","ConnectorStatus1":"Offline"},
         {"id":"4","status":"SomethingNew","ConnectorType1":"TYPE2","ConnectorStatus1":""}]}""";

    static class TestClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId z) { return this; }
        public Instant instant() { return now; }
        void add(long seconds) { now = now.plusSeconds(seconds); }
    }

    HttpServer server;
    final AtomicInteger calls = new AtomicInteger();
    volatile int code = 200;
    volatile String body = GOOD;
    volatile String retryAfter;
    final TestClock clock = new TestClock();
    LiveFeed feed;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            calls.incrementAndGet();
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            if (retryAfter != null) x.getResponseHeaders().add("Retry-After", retryAfter);
            x.sendResponseHeaders(code, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
        feed = new LiveFeed(new VoltChargeAdapter(JsonMapper.builder().build()),
                new LiveConfig("http://127.0.0.1:" + server.getAddress().getPort() + "/", 60, 300),
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build(), clock);
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void readsStatusesAndIgnoresUnusedPlugSlots() {
        var r = feed.current().readings();
        assertThat(r.get("1").status()).isEqualTo(LiveStatus.AVAILABLE);
        assertThat(r.get("1").plugs()).containsExactly(new LiveAdapter.Plug("CHAdeMO", LiveStatus.AVAILABLE),
                new LiveAdapter.Plug("CCS2", LiveStatus.CHARGING));
        assertThat(r.get("2").status()).isEqualTo(LiveStatus.CHARGING);
        assertThat(r.get("2").plugs()).hasSize(1);
        assertThat(r.get("3").status()).isEqualTo(LiveStatus.INOPERATIVE);
        assertThat(r.get("4").status()).isEqualTo(LiveStatus.UNKNOWN);
    }

    @Test
    void callsAtMostOncePerGapEvenWithManyVisitors() throws Exception {
        try (var pool = Executors.newFixedThreadPool(10)) {
            for (int i = 0; i < 50; i++) pool.submit(feed::current);
        }
        assertThat(calls).hasValue(1);
        clock.add(59);
        feed.current();
        assertThat(calls).hasValue(1);
        clock.add(1);
        feed.current();
        assertThat(calls).hasValue(2);
    }

    @Test
    void keepsRecentReadingsDuringAFailureThenExpiresThem() {
        feed.current();
        code = 500;
        clock.add(60);
        assertThat(feed.current().readings()).isNotEmpty();
        clock.add(240);
        assertThat(feed.current().readings()).isEmpty();
        assertThat(feed.health().state()).isEqualTo("FAILING");
    }

    @Test
    void waitsLongerAfterEachFailureAndRecovers() {
        code = 500;
        feed.current();                       // fails, wait 60 s
        clock.add(60); feed.current();        // fails, wait 120 s
        clock.add(119); feed.current();
        assertThat(calls).hasValue(2);
        code = 200;
        clock.add(1);
        assertThat(feed.current().readings()).isNotEmpty();
        assertThat(feed.health().state()).isEqualTo("OK");
    }

    @Test
    void obeysRetryAfter() {
        code = 429; retryAfter = "3600";
        feed.current();
        clock.add(3599); feed.current();
        assertThat(calls).hasValue(1);
        clock.add(1); feed.current();
        assertThat(calls).hasValue(2);
    }

    @Test
    void stopsWhenRefused() {
        code = 403;
        feed.current();
        clock.add(86_400); feed.current();
        assertThat(calls).hasValue(1);
        assertThat(feed.health().state()).isEqualTo("REFUSED");
    }

    @Test
    void rejectsBrokenAnswers() {
        for (String bad : List.of("<html>", "{\"status\":\"error\"}", "{\"status\":\"success\",\"data\":[]}")) {
            body = bad;
            clock.add(3600);
            assertThat(feed.current().readings()).isEmpty();
        }
        assertThat(feed.health().lastError()).isNotBlank();
    }

    @Test
    void summaryNeverGuesses() {
        var a = new LiveService.ChargerLive("1", LiveStatus.AVAILABLE, List.of());
        var c = new LiveService.ChargerLive("2", LiveStatus.CHARGING, List.of());
        var u = new LiveService.ChargerLive("3", LiveStatus.UNKNOWN, List.of());
        assertThat(LiveService.summary(List.of(c, a))).isEqualTo(LiveStatus.AVAILABLE);
        assertThat(LiveService.summary(List.of(c, u))).isEqualTo(LiveStatus.UNKNOWN);
        assertThat(LiveService.summary(List.of())).isEqualTo(LiveStatus.UNKNOWN);
    }
}
