package com.planmyevtrip.trip;

import com.planmyevtrip.station.StationStore;
import com.planmyevtrip.station.StationStore.Station;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Place search (Photon) and trips (OSRM). Both use OpenStreetMap data. */
@Service
public class TripService {
    public record Point(double lat, double lng) {
        boolean inSriLanka() {
            return lat >= 5.8 && lat <= 10.0 && lng >= 79.4 && lng <= 82.0;
        }

        String lngLat() {
            return String.format(Locale.ROOT, "%.5f,%.5f", lng, lat);
        }
    }

    public record Place(String name, String area, double lat, double lng) {}

    /** alongKm is how far into the trip the nearest point of the route is; extraMinutes is the added driving time. */
    public record Stop(String id, double alongKm, double extraMinutes, boolean checkAccess) {}

    public record Trip(double km, double minutes, List<double[]> line, List<Stop> stops) {}

    public static class BadTrip extends RuntimeException {
        public BadTrip(String message) {
            super(message);
        }
    }

    private static final int CHARGERS_PER_CALL = 95;
    private static final double KM_PER_DEGREE = 111.195;
    private final StationStore store;
    private final SharedService routes;
    private final SharedService places;

    @Autowired
    public TripService(StationStore store, JsonMapper json, Clock clock, @Value("${app.routing-url}") String routingUrl,
                       @Value("${app.places-url}") String placesUrl) {
        this(store, SharedService.of("The route service", routingUrl, json, clock), SharedService.of("The place search", placesUrl, json, clock));
    }

    TripService(StationStore store, SharedService routes, SharedService places) {
        this.store = store;
        this.routes = routes;
        this.places = places;
    }

    public List<Place> places(String text) {
        String q = text.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        if (q.length() < 3 || q.length() > 100) {
            return List.of();
        }
        JsonNode answer = places.get("/api/?limit=12&lang=en&bbox=79.4,5.8,82.0,10.0&q=" + URLEncoder.encode(q, StandardCharsets.UTF_8));
        List<Place> out = new ArrayList<>();
        for (JsonNode f : answer.path("features")) {
            JsonNode p = f.path("properties");
            JsonNode at = f.path("geometry").path("coordinates");
            String name = Stream.of("name", "street").map(k -> p.path(k).asString("")).filter(v -> !v.isBlank()).findFirst().orElse("");
            if (name.isEmpty() || !"LK".equals(p.path("countrycode").asString("")) || at.size() != 2) {
                continue;
            }
            String kind = "highway".equals(p.path("osm_key").asString("")) && !"bus_stop".equals(p.path("osm_value").asString(""))
                    ? "road" : p.path("osm_value").asString("").replace('_', ' ');
            if (kind.equals("stop") || kind.equals("platform")) {
                continue; // train tracks and platforms repeat the station
            }
            String area = Stream.concat(Stream.of("yes".equals(kind) ? "" : kind),
                            Stream.of("city", "county").map(k -> p.path(k).asString("")))
                    .filter(v -> !v.isBlank() && !v.equals(name)).distinct().collect(Collectors.joining(", "));
            if (out.size() < 6 && out.stream().noneMatch(o -> o.name().equals(name) && o.area().equals(area))) {
                out.add(new Place(name, area, at.path(1).asDouble(), at.path(0).asDouble()));
            }
        }
        return out;
    }

    public Trip trip(Point from, Point to, int maxExtraMinutes) {
        if (!from.inSriLanka() || !to.inSriLanka()) {
            throw new BadTrip("Start and destination must be in Sri Lanka.");
        }
        JsonNode answer = ok(routes.get("/route/v1/driving/" + from.lngLat() + ";" + to.lngLat() + "?overview=full&geometries=geojson"));
        for (JsonNode w : answer.path("waypoints")) {
            if (w.path("distance").asDouble(0) > 2000) {
                throw new BadTrip("The start or destination is more than 2 km from a road.");
            }
        }
        JsonNode route = answer.path("routes").path(0);
        List<double[]> line = new ArrayList<>();
        for (JsonNode p : route.path("geometry").path("coordinates")) {
            line.add(new double[] {p.path(0).asDouble(), p.path(1).asDouble()});
        }
        if (line.size() < 2) {
            throw new BadTrip("The start and destination are the same place.");
        }
        // A first, cheap filter: going further than this and back would need more than 60 km/h on average.
        double reachKm = maxExtraMinutes * 0.5;
        record Near(Station station, double alongKm) {}
        List<Near> near = store.stations().stations().stream().map(s -> {
            double[] offAndAlong = position(line, s.lat(), s.lng());
            return offAndAlong[0] <= reachKm ? new Near(s, offAndAlong[1]) : null;
        }).filter(Objects::nonNull).toList();
        // The real test uses roads, so a charger beside an expressway with no nearby exit is not called close.
        List<Stop> stops = new ArrayList<>();
        double direct = route.path("duration").asDouble();
        for (int start = 0; start < near.size(); start += CHARGERS_PER_CALL) {
            List<Near> part = near.subList(start, Math.min(near.size(), start + CHARGERS_PER_CALL));
            String chargers = part.stream().map(n -> new Point(n.station().lat(), n.station().lng()).lngLat()).collect(Collectors.joining(";"));
            String indexes = IntStream.rangeClosed(2, part.size() + 1).mapToObj(String::valueOf).collect(Collectors.joining(";"));
            // One call covers both directions, because the service makes a second call wait about 8 seconds.
            JsonNode table = ok(routes.get("/table/v1/driving/" + from.lngLat() + ";" + to.lngLat() + ";" + chargers
                    + "?annotations=duration&sources=0;" + indexes + "&destinations=1;" + indexes));
            for (int i = 0; i < part.size(); i++) {
                JsonNode a = table.path("durations").path(0).path(i + 1);
                JsonNode b = table.path("durations").path(i + 1).path(0);
                if (!a.isNumber() || !b.isNumber()) {
                    continue;
                }
                double extra = Math.max(0, (a.asDouble() + b.asDouble() - direct) / 60);
                if (extra <= maxExtraMinutes) {
                    JsonNode road = table.path("destinations").path(i + 1);
                    boolean check = road.path("distance").asDouble(0) > 300
                            || road.path("name").asString("").toLowerCase(Locale.ROOT).contains("expressway");
                    stops.add(new Stop(part.get(i).station().id(), round(part.get(i).alongKm()), round(extra), check));
                }
            }
        }
        stops.sort(Comparator.comparingDouble(Stop::alongKm));
        return new Trip(round(route.path("distance").asDouble() / 1000), round(direct / 60), line, stops);
    }

    private static JsonNode ok(JsonNode answer) {
        String code = answer.path("code").asString("");
        if (code.equals("NoRoute") || code.equals("NoSegment")) {
            throw new BadTrip("No road route was found between these places.");
        }
        if (!code.equals("Ok")) {
            throw new SharedService.Unavailable("The route service gave an unexpected answer.");
        }
        return answer;
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }

    /** Straight-line km from the route, and km along the route to that nearest point. */
    static double[] position(List<double[]> line, double lat, double lng) {
        double kx = KM_PER_DEGREE * Math.cos(Math.toRadians(lat));
        double best = Double.MAX_VALUE;
        double along = 0;
        double bestAlong = 0;
        for (int i = 1; i < line.size(); i++) {
            double ax = (line.get(i - 1)[0] - lng) * kx;
            double ay = (line.get(i - 1)[1] - lat) * KM_PER_DEGREE;
            double dx = (line.get(i)[0] - lng) * kx - ax;
            double dy = (line.get(i)[1] - lat) * KM_PER_DEGREE - ay;
            double length = Math.hypot(dx, dy);
            double t = length == 0 ? 0 : Math.clamp(-(ax * dx + ay * dy) / (length * length), 0.0, 1.0);
            double off = Math.hypot(ax + t * dx, ay + t * dy);
            if (off < best) {
                best = off;
                bestAlong = along + t * length;
            }
            along += length;
        }
        return new double[] {best, bestAlong};
    }
}
