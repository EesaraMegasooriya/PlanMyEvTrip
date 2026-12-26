package com.planmyevtrip.report;

import com.planmyevtrip.account.SecurityConfig;
import com.planmyevtrip.station.StationStore;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class ReportController {
    public record NewReport(String kind, String note) {}

    private final Reports reports;
    private final StationStore store;

    public ReportController(Reports reports, StationStore store) {
        this.reports = reports;
        this.store = store;
    }

    @GetMapping("/reports")
    Map<String, Reports.Summary> all() {
        return reports.summaries();
    }

    @GetMapping("/stations/{station}/reports")
    List<Reports.Report> of(@PathVariable String station, @RequestHeader(name = "X-Device", required = false) String device) {
        return reports.of(known(station), device);
    }

    @PostMapping("/stations/{station}/reports")
    List<Reports.Report> add(@PathVariable String station, @RequestBody NewReport r,
                             @RequestHeader(name = "X-Device", required = false) String device, HttpServletRequest q) {
        reports.add(known(station), r.kind(), r.note(), device, SecurityConfig.address(q));
        return reports.of(station, device);
    }

    @DeleteMapping("/reports/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable long id, @RequestHeader(name = "X-Device", required = false) String device) {
        reports.remove(id, device);
    }

    @PostMapping("/reports/{id}/flag")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void flag(@PathVariable long id, HttpServletRequest q) {
        reports.flag(id, SecurityConfig.address(q));
    }

    /** For the owner, who holds the private link. */
    @GetMapping("/moderate")
    List<Reports.ToReview> review(@RequestHeader(name = "X-Moderator", required = false) String key, HttpServletRequest q) {
        reports.checkModerator(key, SecurityConfig.address(q));
        return reports.toReview();
    }

    @PostMapping("/moderate/{id}/{action:hide|show}")
    List<Reports.ToReview> decide(@PathVariable long id, @PathVariable String action,
                                  @RequestHeader(name = "X-Moderator", required = false) String key, HttpServletRequest q) {
        reports.checkModerator(key, SecurityConfig.address(q));
        reports.show(id, action.equals("show"));
        return reports.toReview();
    }

    private String known(String station) {
        if (store.stations().stations().stream().noneMatch(s -> s.id().equals(station))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        return station;
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
    Map<String, String> bad(Reports.BadReport e) {
        return Map.of("message", e.getMessage());
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.TOO_MANY_REQUESTS)
    Map<String, String> many(Reports.TooMany e) {
        return Map.of("message", e.getMessage());
    }
}
