package com.planmyevtrip.trip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.planmyevtrip.station.StationStore;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

class TripServiceTest {
    static final TripService.Point A = new TripService.Point(7.0, 80.0), B = new TripService.Point(7.0, 80.5);
    static final String ROUTE = """
        {"code":"Ok","waypoints":[{"distance":5},{"distance":5}],"routes":[{"distance":55000,"duration":3600,
         "geometry":{"coordinates":[[80.0,7.0],[80.25,7.0],[80.5,7.0]]}}]}""";
    @TempDir Path dir;
    HttpServer server;
    final List<String> asked = new CopyOnWriteArrayList<>();
    volatile int code = 200;
    volatile Function<String, String> reply;
    SharedService shared;
    TripService trips;

    static String station(String id, double lat, double lng) {
        return "{\"id\":\"%s\",\"name\":\"%s\",\"lat\":%s,\"lng\":%s,\"sources\":[],\"plugs\":[],\"currents\":[],\"chargers\":[]}".formatted(id, id, lat, lng);
    }

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            asked.add(x.getRequestURI().toString());
            byte[] b = reply.apply(x.getRequestURI().toString()).getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(code, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
        JsonMapper json = JsonMapper.builder().build();
        Files.writeString(dir.resolve("sources.json"), "{\"sources\":[]}");
        Files.writeString(dir.resolve("stations.json"), "{\"stations\":[" + String.join(",", station("late", 7.01, 80.4),
                station("early", 7.01, 80.1), station("noexit", 7.001, 80.2), station("unreachable", 7.0, 80.3), station("far", 8.0, 80.2)) + "]}");
        shared = new SharedService("Test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ofMillis(120),
                HttpClient.newHttpClient(), json, Clock.systemUTC());
        trips = new TripService(new StationStore(dir.toString(), json), shared, shared);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    String osrm(String url) {
        if (url.startsWith("/route")) return ROUTE;
        // Order: destination, then late, early, noexit, unreachable. Values between chargers are not used.
        return """
            {"code":"Ok","durations":[[3600,3000,800,1500,null],[720,0,9,9,9],[3100,9,0,9,9],[4000,9,9,0,9],[10,9,9,9,0]],
             "destinations":[{"distance":4,"name":"Expressway"},{"distance":4,"name":"Main Road"},{"distance":900,"name":""},{"distance":4,"name":""},{"distance":4,"name":""}]}""";
    }

    @Test
    void ordersStopsAndMeasuresExtraTimeByRoad() {
        reply = this::osrm;
        TripService.Trip t = trips.trip(A, B, 10);
        assertThat(t.km()).isEqualTo(55);
        assertThat(t.minutes()).isEqualTo(60);
        // "noexit" is 110 m away but 31.7 minutes by road; "unreachable" has no route; "far" is 111 km away
        assertThat(t.stops()).extracting(TripService.Stop::id).containsExactly("early", "late");
        assertThat(t.stops()).extracting(TripService.Stop::extraMinutes).containsExactly(5.0, 2.0);
        assertThat(t.stops().getFirst().alongKm()).isBetween(11.0, 11.1);
        assertThat(t.stops()).extracting(TripService.Stop::checkAccess).containsExactly(true, false);
        assertThat(asked).noneMatch(u -> u.contains("8.00000"));
        trips.trip(A, B, 10);
        assertThat(asked).hasSize(2); // the second time comes from memory
    }

    @Test
    void positionAlongTheRoute() {
        double[] p = TripService.position(List.of(new double[] {80, 7}, new double[] {80.5, 7}), 7.01, 80.25);
        assertThat(p[0]).isBetween(1.10, 1.12);
        assertThat(p[1]).isBetween(27.5, 27.7);
    }

    @Test
    void explainsWhenThereIsNoRoute() {
        code = 400;
        reply = u -> "{\"code\":\"NoRoute\"}";
        assertThatThrownBy(() -> trips.trip(A, B, 10)).isInstanceOf(TripService.BadTrip.class);
        assertThatThrownBy(() -> trips.trip(A, new TripService.Point(13.08, 80.27), 10)).hasMessageContaining("Sri Lanka");
        assertThat(asked).hasSize(1);
    }

    @Test
    void keepsTheGapBetweenCalls() {
        reply = u -> "{\"features\":[]}";
        long before = System.nanoTime();
        for (String q : List.of("aaa", "bbb", "ccc", " AAA ")) trips.places(q);
        assertThat(System.nanoTime() - before).isGreaterThan(235_000_000L);
        assertThat(asked).hasSize(3);
        assertThat(trips.places("ab")).isEmpty();
        assertThat(asked).hasSize(3);
    }

    @Test
    void nearbyPlacesAreGroupedAndSorted() {
        StationStore.Station s = new StationStore.Station("x", "", "x", 7.0, 80.0, "", "", List.of(), List.of(), List.of(), null, List.of());
        reply = u -> """
            {"elements":[
             {"lat":7.005,"lon":80.0,"tags":{"amenity":"cafe","name":"Far Cafe"}},
             {"lat":7.006,"lon":80.0,"tags":{"amenity":"cafe","name":"FAR cafe"}},
             {"center":{"lat":7.001,"lon":80.0},"tags":{"amenity":"restaurant","name":"Near","opening_hours":"24/7"}},
             {"lat":7.002,"lon":80.0,"tags":{"amenity":"toilets"}},
             {"lat":7.002,"lon":80.0,"tags":{"amenity":"cafe"}},
             {"lat":7.002,"lon":80.0,"tags":{"amenity":"school","name":"School"}}]}""";
        List<NearbyService.Nearby> found = new NearbyService(shared).around(s);
        assertThat(found).extracting(NearbyService.Nearby::name).containsExactly("Near", "", "Far Cafe");
        assertThat(found).extracting(NearbyService.Nearby::group).containsExactly("Food", "Toilets", "Food");
        assertThat(found.getFirst().metres()).isEqualTo(110);
        assertThat(found.getFirst().openingHours()).isEqualTo("24/7");
    }

    @Test
    void nearbyTimeoutIsNotShownAsNothingNearby() {
        StationStore.Station s = new StationStore.Station("x", "", "x", 7.0, 80.0, "", "", List.of(), List.of(), List.of(), null, List.of());
        reply = u -> "{\"elements\":[],\"remark\":\"runtime error: timed out\"}";
        assertThatThrownBy(() -> new NearbyService(shared).around(s)).isInstanceOf(SharedService.Unavailable.class);
        reply = u -> "{\"elements\":[]}";
        assertThat(new NearbyService(shared).around(s)).isEmpty(); // the failed answer was not remembered
    }

    @Test
    void pausesAfterFailure() {
        for (int c : new int[] {503, 403}) {
            asked.clear();
            code = c;
            reply = u -> "no";
            SharedService s = new SharedService("Test", "http://127.0.0.1:" + server.getAddress().getPort(), Duration.ZERO,
                    HttpClient.newHttpClient(), JsonMapper.builder().build(), Clock.systemUTC());
            assertThatThrownBy(() -> s.get("/x")).isInstanceOf(SharedService.Unavailable.class);
            assertThatThrownBy(() -> s.get("/x")).isInstanceOf(SharedService.Unavailable.class);
            assertThat(asked).hasSize(1);
        }
    }

    @Test
    void repeatedAndForeignPlacesAreDropped() {
        reply = u -> """
            {"features":[{"geometry":{"coordinates":[80.63,7.29]},"properties":{"name":"Kandy","countrycode":"LK","osm_value":"city","county":"Kandy District"}},
             {"geometry":{"coordinates":[80.64,7.29]},"properties":{"name":"Kandy","countrycode":"LK","osm_value":"city","county":"Kandy District"}},
             {"geometry":{"coordinates":[80.63,7.28]},"properties":{"name":"Kandy","countrycode":"LK","osm_value":"platform"}},
             {"geometry":{"coordinates":[79.5,9.9]},"properties":{"name":"Kandy","countrycode":"IN"}}]}""";
        assertThat(trips.places("kandy")).containsExactly(new TripService.Place("Kandy", "city, Kandy District", 7.29, 80.63));
    }
}
