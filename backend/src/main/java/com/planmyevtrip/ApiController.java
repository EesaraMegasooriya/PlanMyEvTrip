package com.planmyevtrip;

import com.planmyevtrip.live.LiveFeed;
import com.planmyevtrip.live.LiveService;
import com.planmyevtrip.station.StationStore;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class ApiController {
    public record SourceView(String name, String operator, String mode, String refresh, String note, long locations,
                             LiveFeed.Health live) {}

    private final StationStore store;
    private final LiveService live;

    public ApiController(StationStore store, LiveService live) {
        this.store = store;
        this.live = live;
    }

    @GetMapping("/stations")
    StationStore.StationFile stations() {
        return store.stations();
    }

    @GetMapping("/stations/{id}")
    StationStore.Station station(@PathVariable String id) {
        return store.stations().stations().stream().filter(s -> s.id().equals(id)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    @GetMapping("/live")
    Map<String, LiveService.StationLive> live() {
        return live.current();
    }

    @GetMapping("/admin/sources")
    List<SourceView> sources() {
        Map<String, LiveFeed.Health> health = live.health().stream().collect(Collectors.toMap(LiveFeed.Health::source, h -> h));
        List<StationStore.Station> all = store.stations().stations();
        return store.sources().stream().map(s -> new SourceView(s.name(), s.operator(), s.mode(), s.refresh(), s.note(),
                all.stream().filter(x -> x.sources().contains(s.name())).count(), health.get(s.name()))).toList();
    }
}
