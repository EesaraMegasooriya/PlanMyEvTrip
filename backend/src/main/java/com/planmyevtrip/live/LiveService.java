package com.planmyevtrip.live;

import com.planmyevtrip.station.StationStore;
import com.planmyevtrip.station.StationStore.Station;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class LiveService {
    public record ChargerLive(String id, LiveStatus status, List<LiveAdapter.Plug> plugs) {}

    public record StationLive(LiveStatus status, Instant checkedAt, Instant expiresAt, List<ChargerLive> chargers) {}

    private final StationStore store;
    private final Map<String, LiveFeed> feeds = new LinkedHashMap<>();

    public LiveService(StationStore store, List<LiveAdapter> adapters, Clock clock) {
        this.store = store;
        Map<String, LiveAdapter> byName = adapters.stream().collect(Collectors.toMap(LiveAdapter::sourceName, Function.identity()));
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        for (StationStore.Source s : store.sources()) {
            if ("LIVE".equals(s.mode())) {
                LiveAdapter adapter = byName.get(s.name());
                if (adapter == null || s.live() == null) {
                    throw new IllegalStateException("Source is marked LIVE but has no adapter or settings: " + s.name());
                }
                feeds.put(s.name(), new LiveFeed(adapter, s.live(), http, clock));
            }
        }
    }

    /** Only locations that have a live source appear here; the rest are "not provided". */
    public Map<String, StationLive> current() {
        Map<String, LiveFeed.Snapshot> now = new LinkedHashMap<>();
        feeds.forEach((name, feed) -> now.put(name, feed.current()));
        Map<String, StationLive> out = new LinkedHashMap<>();
        for (Station s : store.stations().stations()) {
            List<ChargerLive> chargers = new ArrayList<>();
            LiveFeed.Snapshot used = null;
            for (StationStore.Charger c : s.chargers()) {
                LiveFeed.Snapshot snapshot = now.get(c.source());
                if (snapshot == null || c.id().isEmpty()) {
                    continue;
                }
                used = snapshot;
                LiveAdapter.Reading r = snapshot.readings().get(c.id());
                chargers.add(r == null ? new ChargerLive(c.id(), LiveStatus.UNKNOWN, List.of())
                        : new ChargerLive(c.id(), r.status(), r.plugs()));
            }
            if (used != null) {
                out.put(s.id(), new StationLive(summary(chargers), used.checkedAt(), used.expiresAt(), chargers));
            }
        }
        return out;
    }

    /** The best news wins, but one unknown charger stops us from calling the whole place busy or offline. */
    static LiveStatus summary(List<ChargerLive> chargers) {
        List<LiveStatus> all = chargers.stream().map(ChargerLive::status).toList();
        if (all.contains(LiveStatus.AVAILABLE)) {
            return LiveStatus.AVAILABLE;
        }
        if (all.isEmpty() || all.contains(LiveStatus.UNKNOWN)) {
            return LiveStatus.UNKNOWN;
        }
        return all.contains(LiveStatus.CHARGING) ? LiveStatus.CHARGING : all.getFirst();
    }

    public List<LiveFeed.Health> health() {
        return feeds.values().stream().map(LiveFeed::health).toList();
    }
}
