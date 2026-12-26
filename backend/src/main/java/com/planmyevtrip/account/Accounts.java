package com.planmyevtrip.account;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

/** Accounts, invitations and per-person activity. Nobody can join without an invitation from the owner. */
@Service
public class Accounts implements UserDetailsService {
    public static class BadRequest extends RuntimeException {
        public BadRequest(String message) {
            super(message);
        }
    }

    public record Person(long id, String username, String role, boolean enabled, boolean joined, OffsetDateTime lastSeen) {}

    public record Activity(String username, LocalDate day, String kind, String item, int times) {}

    private static final Logger log = LoggerFactory.getLogger(Accounts.class);
    private static final Duration INVITE_LIFE = Duration.ofDays(7);
    private static final int KEEP_DAYS = 90;
    private static final ZoneId COLOMBO = ZoneId.of("Asia/Colombo");
    private final JdbcClient db;
    private final PasswordEncoder encoder;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final boolean loginOn;
    private final String owner;
    private final String url;
    private final Path ownerFile;

    public Accounts(JdbcClient db, PasswordEncoder encoder, FindByIndexNameSessionRepository<? extends Session> sessions, Clock clock,
                    @Value("${app.login}") String login, @Value("${app.owner}") String owner, @Value("${app.url}") String url,
                    @Value("${app.state-dir}") String stateDir) {
        this.db = db;
        this.encoder = encoder;
        this.sessions = sessions;
        this.clock = clock;
        this.loginOn = SecurityConfig.isOn(login);
        this.owner = name(owner);
        this.url = url;
        this.ownerFile = Path.of(stateDir, "owner-invite.txt");
    }

    /** Until the owner has a password, each start writes a new one-time link to a file on the server. The log never shows it. */
    @EventListener(ApplicationReadyEvent.class)
    void prepareOwner() throws IOException {
        db.sql("delete from activity where on_day < ?").param(today().minusDays(KEEP_DAYS)).update();
        if (!loginOn) {
            return;
        }
        Optional<Person> existing = people().stream().filter(p -> p.role().equals("OWNER")).findFirst();
        if (existing.isPresent() && existing.get().joined()) {
            Files.deleteIfExists(ownerFile);
            return;
        }
        if (existing.isEmpty()) {
            db.sql("insert into account (username, role) values (?, 'OWNER')").param(owner).update();
        }
        long id = people().stream().filter(p -> p.role().equals("OWNER")).findFirst().orElseThrow().id();
        Files.writeString(ownerFile, url + "/#/invite/" + newInvite(id) + "\n");
        log.info("The owner has no password yet. The one-time link is in {}", ownerFile.getFileName());
    }

    @Override
    public UserDetails loadUserByUsername(String username) {
        return db.sql("select username, password_hash, role, enabled from account where username = ? and password_hash is not null")
                .param(username).query((r, n) -> User.withUsername(r.getString(1)).password(r.getString(2)).roles(r.getString(3))
                        .disabled(!r.getBoolean(4)).build())
                .optional().orElseThrow(() -> new UsernameNotFoundException("not found"));
    }

    public static String name(String raw) {
        String n = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
        if (!n.matches("[a-z0-9][a-z0-9._@-]{2,39}")) {
            throw new BadRequest("Use 3 to 40 letters, numbers, dots or dashes for the username.");
        }
        return n;
    }

    public String invite(String username) {
        String n = name(username);
        try {
            db.sql("insert into account (username, role) values (?, 'USER')").param(n).update();
        } catch (DuplicateKeyException e) {
            throw new BadRequest("That username is already used.");
        }
        return newInvite(people().stream().filter(p -> p.username().equals(n)).findFirst().orElseThrow().id());
    }

    /** Also used to reset a password: the old one keeps working until the new one is set. */
    public String newInvite(long id) {
        byte[] b = new byte[32];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        int found = db.sql("update account set invite_hash = ?, invite_expires = ? where id = ?")
                .params(hash(token), now().plus(INVITE_LIFE), id).update();
        if (found == 0) {
            throw new BadRequest("That person no longer exists.");
        }
        return token;
    }

    public String invited(String token) {
        return db.sql("select username from account where invite_hash = ? and invite_expires > ? and enabled").params(hash(token), now())
                .query(String.class).optional().orElseThrow(() -> new BadRequest("This invitation has expired or was already used. Ask for a new one."));
    }

    public String accept(String token, String password) {
        String username = invited(token);
        if (password == null || password.length() < 10) {
            throw new BadRequest("Use at least 10 characters for the password.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadRequest("Use a shorter password, up to 72 characters.");
        }
        if (password.toLowerCase(Locale.ROOT).contains(username)) {
            throw new BadRequest("The password must not contain the username.");
        }
        // The token is checked again here, so two uses at the same moment cannot both succeed.
        int done = db.sql("update account set password_hash = ?, invite_hash = null, invite_expires = null where invite_hash = ?")
                .params(encoder.encode(password), hash(token)).update();
        if (done == 0) {
            throw new BadRequest("This invitation was already used. Ask for a new one.");
        }
        signOut(username);
        try {
            if (username.equals(owner)) {
                Files.deleteIfExists(ownerFile);
            }
        } catch (IOException e) {
            log.warn("Could not delete {}", ownerFile.getFileName());
        }
        return username;
    }

    public List<Person> people() {
        return db.sql("select id, username, role, enabled, password_hash is not null, last_seen from account order by role, username")
                .query((r, n) -> new Person(r.getLong(1), r.getString(2), r.getString(3), r.getBoolean(4), r.getBoolean(5),
                        r.getObject(6, OffsetDateTime.class))).list();
    }

    public void setEnabled(long id, boolean enabled) {
        db.sql("update account set enabled = ? where id = ?").params(enabled, notOwner(id).id()).update();
        if (!enabled) {
            signOut(username(id));
        }
    }

    public void remove(long id) {
        String username = notOwner(id).username();
        db.sql("delete from account where id = ?").param(id).update();
        signOut(username);
    }

    private String username(long id) {
        return notOwner(id).username();
    }

    private Person notOwner(long id) {
        return people().stream().filter(p -> p.id() == id && !p.role().equals("OWNER")).findFirst()
                .orElseThrow(() -> new BadRequest("That person cannot be changed."));
    }

    private void signOut(String username) {
        sessions.findByPrincipalName(username).keySet().forEach(sessions::deleteById);
    }

    public void record(String username, String kind, String item) {
        int found = db.sql("""
                merge into activity a using (select id, cast(? as date) d, cast(? as varchar) k, cast(? as varchar) i from account where username = ?) s
                on a.account_id = s.id and a.on_day = s.d and a.kind = s.k and a.item = s.i
                when matched then update set times = times + 1
                when not matched then insert (account_id, on_day, kind, item, times) values (s.id, s.d, s.k, s.i, 1)""")
                .params(today(), kind, item, username).update();
        if (found > 0) {
            db.sql("update account set last_seen = ? where username = ?").params(now(), username).update();
        }
    }

    public List<Activity> activity(int days) {
        return db.sql("""
                select a.username, x.on_day, x.kind, x.item, x.times from activity x join account a on a.id = x.account_id
                where x.on_day > ? order by x.on_day desc, a.username, x.kind, x.times desc""").param(today().minusDays(days))
                .query((r, n) -> new Activity(r.getString(1), r.getObject(2, LocalDate.class), r.getString(3), r.getString(4), r.getInt(5))).list();
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), COLOMBO);
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(String.valueOf(token).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
