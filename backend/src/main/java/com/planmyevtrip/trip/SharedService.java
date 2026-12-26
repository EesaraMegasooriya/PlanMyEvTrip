package com.planmyevtrip.trip;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls one free public service within its fair-use rules: one call at a time with a gap between calls, answers
 * remembered for a day, a pause after a failure, and no more calls after a refusal until the server restarts.
 */
public class SharedService {
    public static class Unavailable extends RuntimeException {
        public Unavailable(String message) {
            super(message);
        }
    }

    private record Saved(byte[] body, Instant until) {}

    private static final Logger log = LoggerFactory.getLogger(SharedService.class);
    private static final int MAX_BYTES = 8_000_000;
    private static final int MAX_WAITING = 8; // more than this and people are asked to try again, so the site itself stays fast
    private static final int MAX_SAVED_BYTES = 20_000_000;
    private final String name;
    private final String baseUrl;
    private final Duration gap;
    private final HttpClient http;
    private final JsonMapper json;
    private final Clock clock;
    private final ReentrantLock turn = new ReentrantLock(true);
    private final Map<String, Saved> saved = new LinkedHashMap<>(16, 0.75f, true); // least recently used first
    private int savedBytes;
    private long lastCallNanos;
    private boolean called;
    private boolean refused;
    private Instant pausedUntil = Instant.MIN;

    public SharedService(String name, String baseUrl, Duration gap, HttpClient http, JsonMapper json, Clock clock) {
        this.name = name;
        this.baseUrl = baseUrl;
        this.gap = gap;
        this.http = http;
        this.json = json;
        this.clock = clock;
    }

    /** At most one call per second, the strictest rule among the services used. */
    static SharedService of(String name, String baseUrl, JsonMapper json, Clock clock) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
        return new SharedService(name, baseUrl, Duration.ofMillis(1100), http, json, clock);
    }

    /** Returns the answer for status 200, and also for 400, which these services use for "no route found". */
    public JsonNode get(String pathAndQuery) {
        JsonNode known = known(pathAndQuery);
        if (known != null) {
            return known; // a remembered answer never waits in line
        }
        try {
            if (turn.getQueueLength() >= MAX_WAITING || !turn.tryLock(20, TimeUnit.SECONDS)) {
                throw new Unavailable(name + " is busy. Try again in a moment.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable(name + " was interrupted.");
        }
        try {
            known = known(pathAndQuery); // someone ahead in the line may have asked the same
            if (known != null) {
                return known;
            }
            if (refused) {
                throw new Unavailable(name + " refused our requests, so calls are stopped.");
            }
            if (clock.instant().isBefore(pausedUntil)) {
                throw new Unavailable(name + " is not reachable right now. Try again in a minute.");
            }
            return call(pathAndQuery);
        } finally {
            turn.unlock();
        }
    }

    private JsonNode known(String key) {
        Saved s;
        synchronized (saved) {
            s = saved.get(key);
        }
        return s != null && clock.instant().isBefore(s.until()) ? json.readTree(s.body()) : null;
    }

    private void remember(String key, byte[] body) {
        synchronized (saved) {
            Saved old = saved.put(key, new Saved(body, clock.instant().plus(Duration.ofDays(1))));
            savedBytes += body.length - (old == null ? 0 : old.body().length);
            for (var it = saved.values().iterator(); savedBytes > MAX_SAVED_BYTES && it.hasNext(); ) {
                savedBytes -= it.next().body().length;
                it.remove();
            }
        }
    }

    private JsonNode call(String pathAndQuery) {
        long pause = 30;
        try {
            if (called) {
                long wait = gap.toNanos() - (System.nanoTime() - lastCallNanos);
                if (wait > 0) {
                    TimeUnit.NANOSECONDS.sleep(wait);
                }
            }
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + pathAndQuery)).timeout(Duration.ofSeconds(15))
                    .header("Accept", "application/json").header("User-Agent", "ev-charger-map/0.2").build();
            HttpResponse<java.io.InputStream> response;
            try {
                response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            } finally {
                called = true;
                lastCallNanos = System.nanoTime();
            }
            try (var in = response.body()) {
                int code = response.statusCode();
                refused = code == 401 || code == 403;
                if (code != 200 && code != 400) {
                    pause = Math.max(pause, response.headers().firstValue("Retry-After").filter(v -> v.matches("\\d{1,6}"))
                            .map(Long::parseLong).orElse(0L));
                    throw new IllegalStateException("answered " + code);
                }
                byte[] body = in.readNBytes(MAX_BYTES + 1);
                if (body.length > MAX_BYTES) {
                    throw new IllegalStateException("answer too large");
                }
                JsonNode answer = json.readTree(body);
                if (code == 200 && !answer.has("remark")) { // Overpass reports its own time-outs in "remark"
                    remember(pathAndQuery, body);
                }
                return answer;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable(name + " was interrupted.");
        } catch (Exception e) {
            pausedUntil = clock.instant().plusSeconds(pause);
            // The request itself is not logged: it holds the user's start and destination.
            log.warn("{}: {}", name, e instanceof IllegalStateException ? e.getMessage() : e.getClass().getSimpleName());
            throw new Unavailable(refused ? name + " refused our requests, so calls are stopped."
                    : name + " is not reachable right now. Try again in a minute.");
        }
    }
}
