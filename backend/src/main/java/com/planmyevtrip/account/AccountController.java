package com.planmyevtrip.account;

import com.planmyevtrip.station.StationStore;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AccountController {
    public record Login(String username, String password) {}

    public record Accept(String token, String password) {}

    public record Event(String kind, String id) {}

    public record Me(String username, boolean owner, boolean login) {}

    private static final int QUARTER_HOUR = 900;
    private static final Set<String> KINDS = Set.of("visit", "search", "near-me", "open", "directions", "share", "nearby", "trip");
    private final Accounts accounts;
    private final AuthenticationManager manager;
    private final SecurityContextRepository contexts;
    private final Limits limits;
    private final StationStore store;
    private final boolean on;

    public AccountController(Accounts accounts, AuthenticationManager manager, SecurityContextRepository contexts, Limits limits,
                             StationStore store, @Value("${app.login}") String login) {
        this.accounts = accounts;
        this.manager = manager;
        this.contexts = contexts;
        this.limits = limits;
        this.store = store;
        this.on = SecurityConfig.isOn(login);
    }

    @GetMapping("/auth/me")
    ResponseEntity<Me> me(Authentication a) {
        if (!on) {
            return ResponseEntity.ok(new Me("", false, false));
        }
        return a == null ? ResponseEntity.status(401).build() : ResponseEntity.ok(describe(a));
    }

    @PostMapping("/auth/login")
    ResponseEntity<?> login(@RequestBody Login l, HttpServletRequest q, HttpServletResponse r) {
        String username = l.username() == null ? "" : l.username().strip().toLowerCase();
        String address = SecurityConfig.address(q);
        String pair = "login " + address + " " + (username.length() > 40 ? "long" : username);
        if (limits.reached(pair, 6, QUARTER_HOUR) || limits.reached("login " + address, 30, QUARTER_HOUR)) {
            return ResponseEntity.status(429).body(Map.of("message", "Too many wrong tries. Wait 15 minutes and try again."));
        }
        try {
            Authentication a = manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, l.password() == null ? "" : l.password()));
            limits.clear(pair);
            start(a, q, r);
            return ResponseEntity.ok(describe(a));
        } catch (AuthenticationException e) {
            limits.allow(pair, 6, QUARTER_HOUR);
            limits.allow("login " + address, 30, QUARTER_HOUR);
            return ResponseEntity.status(401).body(Map.of("message", "The username or password is not correct."));
        }
    }

    @PostMapping("/auth/invite")
    Map<String, String> invite(@RequestBody Accept a, HttpServletRequest q) {
        slowDown(q);
        return Map.of("username", accounts.invited(a.token()));
    }

    @PostMapping("/auth/accept")
    Me accept(@RequestBody Accept a, HttpServletRequest q, HttpServletResponse r) {
        slowDown(q);
        String username = accounts.accept(a.token(), a.password());
        Authentication done = manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(username, a.password()));
        start(done, q, r);
        return describe(done);
    }

    private void slowDown(HttpServletRequest q) {
        if (!limits.allow("invite " + SecurityConfig.address(q), 30, QUARTER_HOUR)) {
            throw new Accounts.BadRequest("Too many tries. Wait 15 minutes and try again.");
        }
    }

    private void start(Authentication a, HttpServletRequest q, HttpServletResponse r) {
        if (q.getSession(false) != null) {
            q.getSession(false).invalidate(); // a session from before the login is never reused
        }
        SecurityContext c = SecurityContextHolder.createEmptyContext();
        c.setAuthentication(a);
        SecurityContextHolder.setContext(c);
        contexts.saveContext(c, q, r);
    }

    private static Me describe(Authentication a) {
        return new Me(a.getName(), a.getAuthorities().stream().anyMatch(x -> "ROLE_OWNER".equals(x.getAuthority())), true);
    }

    /** Counts what a person uses. Only charger ids are stored: no typed text, no trip addresses and no location. */
    @PostMapping("/events")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void event(@RequestBody Event e, Principal p) {
        if (p == null || e.kind() == null || !KINDS.contains(e.kind())) {
            return;
        }
        boolean known = e.id() != null && store.stations().stations().stream().anyMatch(s -> s.id().equals(e.id()));
        accounts.record(p.getName(), e.kind(), known ? e.id() : "");
    }

    @GetMapping("/admin/people")
    List<Accounts.Person> people() {
        return accounts.people();
    }

    @GetMapping("/admin/activity")
    List<Accounts.Activity> activity() {
        return accounts.activity(30);
    }

    @PostMapping("/admin/people")
    Map<String, String> add(@RequestBody Login l) {
        return Map.of("token", accounts.invite(l.username()));
    }

    @PostMapping("/admin/people/{id}/invite")
    Map<String, String> again(@PathVariable long id) {
        return Map.of("token", accounts.newInvite(id));
    }

    @PostMapping("/admin/people/{id}/{state:block|allow}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void state(@PathVariable long id, @PathVariable String state) {
        accounts.setEnabled(id, state.equals("allow"));
    }

    @DeleteMapping("/admin/people/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable long id) {
        accounts.remove(id);
    }

    @ExceptionHandler
    @ResponseStatus(HttpStatus.UNPROCESSABLE_CONTENT)
    Map<String, String> bad(Accounts.BadRequest e) {
        return Map.of("message", e.getMessage());
    }
}
