package com.planmyevtrip.station;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Reads the list made by tools/build_stations.py, and reads it again when the file changes. */
@Component
public class StationStore {
    public record Charger(String source, String id, String current, Double powerKw, List<String> plugs) {}

    public record Station(String id, String operator, String name, double lat, double lng, String address, String level,
                          List<String> sources, List<String> plugs, List<String> currents, Double maxPowerKw,
                          List<Charger> chargers) {}

    public record StationFile(String generatedAt, List<Station> stations) {}

    public record LiveConfig(String url, int minSecondsBetweenCalls, int expireAfterSeconds) {}

    public record Source(String name, String operator, String mode, String refresh, String note, LiveConfig live) {}

    private record SourceFile(String comment, List<Source> sources) {}

    private static final Logger log = LoggerFactory.getLogger(StationStore.class);
    private final Path file;
    private final JsonMapper json;
    private final List<Source> sources;
    private StationFile loaded;
    private FileTime loadedVersion;

    public StationStore(@Value("${app.data-dir}") String dataDir, JsonMapper json) {
        this.file = Path.of(dataDir, "stations.json");
        this.json = json;
        this.sources = json.readValue(Path.of(dataDir, "sources.json").toFile(), SourceFile.class).sources();
        stations(); // a missing or broken list should stop the start-up, not surprise someone later
    }

    public List<Source> sources() {
        return sources;
    }

    public synchronized StationFile stations() {
        try {
            FileTime version = Files.getLastModifiedTime(file);
            if (!version.equals(loadedVersion)) {
                StationFile next = json.readValue(file.toFile(), StationFile.class);
                validate(next);
                loaded = next;
                loadedVersion = version;
                log.info("Loaded {} locations", next.stations().size());
            }
        } catch (IOException | RuntimeException e) {
            if (loaded == null) {
                throw new IllegalStateException("Cannot read " + file + ". Run: python3 tools/build_stations.py", e);
            }
            log.warn("Keeping the previous station list; the new file could not be read: {}", e.getMessage());
        }
        return loaded;
    }

    private static void validate(StationFile f) {
        Set<String> ids = new HashSet<>();
        if (f.stations() == null || f.stations().isEmpty() || !f.stations().stream().allMatch(s -> ids.add(s.id()))) {
            throw new IllegalArgumentException("station list is empty or has repeated ids");
        }
    }
}
