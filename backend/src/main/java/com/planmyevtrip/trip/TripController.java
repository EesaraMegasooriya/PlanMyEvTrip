package com.planmyevtrip.trip;

import com.planmyevtrip.station.StationStore;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class TripController {
    public record TripRequest(TripService.Point from, TripService.Point to, int maxExtraMinutes) {}

    private final TripService trips;
    private final NearbyService nearby;
    private final StationStore store;

    public TripController(TripService trips, NearbyService nearby, StationStore store) {
        this.trips = trips;
        this.nearby = nearby;
        this.store = store;
    }

    @GetMapping("/stations/{id}/nearby")
    List<NearbyService.Nearby> nearby(@PathVariable String id) {
        return nearby.around(store.stations().stations().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }

    @GetMapping("/places")
    List<TripService.Place> places(@RequestParam String q) {
        return trips.places(q);
    }

    @PostMapping("/trip")
    TripService.Trip trip(@RequestBody TripRequest r) {
        if (r.from() == null || r.to() == null || r.maxExtraMinutes() < 1 || r.maxExtraMinutes() > 30) {
            throw new TripService.BadTrip("Choose a start, a destination and 1 to 30 extra minutes.");
        }
        return trips.trip(r.from(), r.to(), r.maxExtraMinutes());
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
    Map<String, String> bad(TripService.BadTrip e) {
        return Map.of("message", e.getMessage());
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    Map<String, String> down(SharedService.Unavailable e) {
        return Map.of("message", e.getMessage());
    }
}
