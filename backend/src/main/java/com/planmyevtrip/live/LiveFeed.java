package com.planmyevtrip.live;

import com.planmyevtrip.station.StationStore.LiveConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Manages every call to one live source.
 * <ul>
 * <li>Calls only when someone is looking, and never more often than the configured gap, however many pages are open.</li>
 * <li>After a failure it waits 1, 2, 4, 8 then 15 minutes, or longer if the source asks.</li>
 * <li>If the source refuses (401 or 403) it stops until the server is restarted.</li>
 * <li>Old readings are never shown once they expire.</li>
 * </ul>
 */
public class LiveFeed {
    public record Snapshot(Map<String, LiveAdapter.Reading> readings, Instant checkedAt, Instant expiresAt) {}

    public record Health(String source, String state, Instant lastSuccess, Instant nextCall, String lastError) {}

    private static final Logger log = LoggerFactory.getLogger(LiveFeed.class);
    private static final int MAX_BYTES = 5_000_000;
    private static final Duration MAX_BACKOFF = Duration.ofMinutes(15);
    private final LiveAdapter adapter;
    private final LiveConfig config;
    private final HttpClient http;
    private final Clock clock;
    private Snapshot last;
    private Instant nextCall = Instant.MIN;
    private int failures;
    private boolean refused;
    private String lastError;

    public LiveFeed(LiveAdapter adapter, LiveConfig config, HttpClient http, Clock clock) {
        this.adapter = adapter;
        this.config = config;
        this.http = http;
        this.clock = clock;
    }

    /** Synchronized so that simultaneous page loads share one outside call. */
    public synchronized Snapshot current() {
        Instant now = clock.instant();
        if (!refused && !now.isBefore(nextCall)) {
            call(now);
        }
        boolean usable = last != null && clock.instant().isBefore(last.expiresAt());
        return usable ? last : new Snapshot(Map.of(), last == null ? null : last.checkedAt(), null);
    }

    public synchronized Health health() {
        boolean fresh = last != null && clock.instant().isBefore(last.expiresAt());
        String state = refused ? "REFUSED" : failures > 0 ? "FAILING" : fresh ? "OK" : "IDLE";
        return new Health(adapter.sourceName(), state, last == null ? null : last.checkedAt(),
                nextCall.equals(Instant.MIN) || refused ? null : nextCall, lastError);
    }

    private void call(Instant now) {
        long retryAfter = 0;
        try {
            HttpRequest request = adapter.prepare(HttpRequest.newBuilder(URI.create(config.url())))
                    .timeout(Duration.ofSeconds(10)).header("Accept", "application/json")
                    .header("User-Agent", "Mozilla/5.0 (compatible; personal-ev-map)").build();
            HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var in = response.body()) {
                int code = response.statusCode();
                if (code == 401 || code == 403) {
                    refused = true;
                    throw new IllegalStateException("source refused the request (" + code + ")");
                }
                if (code != 200) {
                    retryAfter = response.headers().firstValue("Retry-After").filter(v -> v.matches("\\d{1,6}"))
                            .map(Long::parseLong).orElse(0L);
                    throw new IllegalStateException("source answered " + code);
                }
                byte[] body = in.readNBytes(MAX_BYTES + 1);
                if (body.length > MAX_BYTES) {
                    throw new IllegalStateException("answer too large");
                }
                Map<String, LiveAdapter.Reading> readings = adapter.parse(body);
                if (readings.isEmpty()) {
                    throw new IllegalStateException("answer had no chargers");
                }
                Instant at = clock.instant();
                last = new Snapshot(Map.copyOf(readings), at, at.plusSeconds(config.expireAfterSeconds()));
            }
            failures = 0;
            lastError = null;
            nextCall = now.plusSeconds(config.minSecondsBetweenCalls());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            failures++;
            lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Duration wait = Duration.ofMinutes(1L << Math.min(failures - 1, 4));
            wait = wait.compareTo(MAX_BACKOFF) > 0 ? MAX_BACKOFF : wait;
            long seconds = Math.max(Math.max(wait.toSeconds(), retryAfter), config.minSecondsBetweenCalls());
            nextCall = now.plusSeconds(seconds);
            log.warn("{}: {}. {}", adapter.sourceName(), lastError, refused ? "Stopped." : "Next try in " + seconds + " s");
        }
    }
}
