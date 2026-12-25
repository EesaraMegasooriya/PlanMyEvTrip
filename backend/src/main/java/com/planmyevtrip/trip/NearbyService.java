package com.planmyevtrip.trip;

import com.planmyevtrip.station.StationStore.Station;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Places to use while charging, from OpenStreetMap through the public Overpass service. */
@Service
public class NearbyService {
    /** openingHours is OpenStreetMap's own text, or empty when nobody recorded it. */
    public record Nearby(String group, String name, String kind, int metres, double lat, double lng, String openingHours) {}

    static final int RADIUS_METRES = 1000;
    private static final int PER_GROUP = 4;
    private static final Map<String, String> GROUPS = new HashMap<>();

    static {
        Map.of("Food", "restaurant cafe fast_food food_court bakery", "Toilets", "toilets",
                "Shops", "supermarket convenience mall department_store", "Cash", "atm bank",
                "Health", "pharmacy hospital clinic", "Stay", "hotel guest_house", "See", "attraction viewpoint museum park")
                .forEach((group, kinds) -> Stream.of(kinds.split(" ")).forEach(k -> GROUPS.put(k, group)));
    }

    private final SharedService overpass;

    @Autowired
    public NearbyService(JsonMapper json, Clock clock, @Value("${app.nearby-url}") String url) {
        this(SharedService.of("The nearby places service", url, json, clock));
    }

    NearbyService(SharedService overpass) {
        this.overpass = overpass;
    }

    public List<Nearby> around(Station s) {
        String kinds = String.join("|", GROUPS.keySet().stream().sorted().toList());
        String query = String.format(Locale.ROOT,
                "[out:json][timeout:10];nwr(around:%d,%.5f,%.5f)[~\"^(amenity|shop|tourism|leisure)$\"~\"^(%s)$\"];out center tags 400;",
                RADIUS_METRES, s.lat(), s.lng(), kinds);
        JsonNode answer = overpass.get("/api/interpreter?data=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
        if (answer.has("remark") || !answer.path("elements").isArray()) {
            throw new SharedService.Unavailable("The nearby places service is busy. Try again in a minute.");
        }
        List<Nearby> all = new ArrayList<>();
        for (JsonNode e : answer.path("elements")) {
            JsonNode tags = e.path("tags");
            String kind = Stream.of("amenity", "shop", "tourism", "leisure").map(k -> tags.path(k).asString(""))
                    .filter(GROUPS::containsKey).findFirst().orElse("");
            JsonNode at = e.has("center") ? e.path("center") : e;
            String name = Stream.of("name:en", "name").map(k -> tags.path(k).asString("")).filter(v -> !v.isBlank()).findFirst().orElse("");
            boolean usefulUnnamed = kind.equals("toilets") || kind.equals("atm");
            if (kind.isEmpty() || !at.path("lat").isNumber() || !at.path("lon").isNumber() || (name.isEmpty() && !usefulUnnamed)) {
                continue;
            }
            double lat = at.path("lat").asDouble();
            double lng = at.path("lon").asDouble();
            double metres = 111_195 * Math.hypot(lat - s.lat(), (lng - s.lng()) * Math.cos(Math.toRadians(s.lat())));
            all.add(new Nearby(GROUPS.get(kind), name, kind.replace('_', ' '), (int) Math.round(metres / 10) * 10, lat, lng,
                    tags.path("opening_hours").asString("")));
        }
        all.sort(Comparator.comparingInt(Nearby::metres));
        Map<String, Integer> used = new HashMap<>();
        Set<String> names = new HashSet<>(); // one mall or shop is often mapped twice
        return all.stream().filter(n -> n.name().isEmpty() || names.add(n.group() + n.name().toLowerCase(Locale.ROOT)))
                .filter(n -> used.merge(n.group(), 1, Integer::sum) <= PER_GROUP).toList();
    }
}
