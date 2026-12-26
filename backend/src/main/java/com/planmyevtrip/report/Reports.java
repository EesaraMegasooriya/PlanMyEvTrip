package com.planmyevtrip.report;

import com.planmyevtrip.account.Limits;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What drivers say about a charger. Nobody signs in, so one report is only a hint and two different people are needed for a firm warning. */
@Service
public class Reports {
    /** mine: sent from the same browser, which may delete it. */
    public record Report(long id, String kind, String note, Instant at, boolean mine) {}

    /** The newest opinion, and how many different people in a row share it. */
    public record Summary(boolean problem, String kind, int people, Instant at) {}

    public record ToReview(long id, String stationId, String kind, String note, Instant at, int flags, String shown) {}

    public static class BadReport extends RuntimeException {
        public BadReport(String message) {
            super(message);
        }
    }

    public static class TooMany extends RuntimeException {
        public TooMany(String message) {
            super(message);
        }
    }

    static final int FLAGS_TO_HIDE = 3;
    private static final Set<String> KINDS = Set.of("WORKING", "BROKEN", "BLOCKED", "GONE", "TIP");
    private static final Duration COUNTS_FOR = Duration.ofDays(30);
    private static final Duration KEPT_FOR = Duration.ofDays(180);
    private static final int MAX_NOTE = 200;
    private static final int DAY = 86_400;
    // Sinhala and Tamil need the zero-width joiners, so only control and direction-changing characters are removed.
    private static final Pattern UNSEEN = Pattern.compile("[\\p{Cc}\\u202A-\\u202E\\u2066-\\u2069\\u2028\\u2029]+");
    private static final Pattern LINK = Pattern.compile("(?i)https?:|www\\.|@|\\b[a-z0-9-]{2,}\\.(com|lk|net|org|info|io|me|co|link|shop|xyz|ly|app|site|online)\\b");
    private static final Pattern DATE_OR_TIME = Pattern.compile("\\b20\\d\\d-[01]\\d-[0-3]\\d\\b|\\b[0-2]?\\d[:.][0-5]\\d\\b");
    private static final Pattern PHONE = Pattern.compile("(?:\\p{Nd}[\\s().+-]*){9,}");
    private static final String VISIBLE = " (r.shown = 'KEPT' or (r.shown = 'YES' and (select count(*) from report_flag f where f.report_id = r.id) < " + FLAGS_TO_HIDE + ")) ";
    private final JdbcClient db;
    private final Limits limits;
    private final Clock clock;
    private final byte[] secret;
    private final String moderatorKey;
    private Map<String, Summary> summary;
    private Instant summaryUntil = Instant.MIN;
    private Instant cleanAfter = Instant.MIN;

    public Reports(JdbcClient db, Limits limits, Clock clock, @Value("${app.state-dir}") String stateDir, @Value("${app.url}") String url) throws IOException {
        this.db = db;
        this.limits = limits;
        this.clock = clock;
        Path dir = Path.of(stateDir);
        this.secret = keep(dir.resolve("report-secret.txt"), "").getBytes(StandardCharsets.UTF_8);
        this.moderatorKey = keep(dir.resolve("moderator-link.txt"), url + "/#/moderate/");
    }

    /** Reads the random value at the end of the file, or creates it. Only the server's own user can read the file. */
    private static String keep(Path file, String before) throws IOException {
        if (!Files.exists(file)) {
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            Files.writeString(file, before + Base64.getUrlEncoder().withoutPadding().encodeToString(b) + "\n", StandardOpenOption.WRITE);
        }
        String text = Files.readString(file).strip();
        String key = text.substring(text.lastIndexOf('/') + 1);
        if (key.length() < 40) {
            throw new IllegalStateException(file.getFileName() + " is damaged. Delete it, and a new one is made at the next start.");
        }
        return key;
    }

    public synchronized Map<String, Summary> summaries() {
        Instant now = clock.instant();
        if (now.isAfter(cleanAfter)) {
            clean(now);
            cleanAfter = now.plus(Duration.ofHours(1));
        }
        if (summary == null || now.isAfter(summaryUntil)) {
            summary = count(now);
            summaryUntil = now.plusSeconds(15);
        }
        return summary;
    }

    private Map<String, Summary> count(Instant now) {
        record Vote(String station, String kind, String who, Instant at) {}
        List<Vote> votes = db.sql("select r.station_id, r.kind, r.who, r.created_at from report r where r.kind <> 'TIP' and r.created_at > ? and "
                        + VISIBLE + " order by r.created_at desc, r.id desc").param(time(now.minus(COUNTS_FOR)))
                .query((r, n) -> new Vote(r.getString(1), r.getString(2), r.getString(3), r.getObject(4, OffsetDateTime.class).toInstant())).list();
        Map<String, Summary> out = new HashMap<>();
        Set<String> closed = new HashSet<>(); // an older, opposite opinion was reached
        Set<String> seen = new HashSet<>();
        for (Vote v : votes) {
            if (closed.contains(v.station()) || !seen.add(v.station() + v.who())) {
                continue; // only each person's newest opinion counts
            }
            boolean problem = !v.kind().equals("WORKING");
            Summary s = out.get(v.station());
            if (s == null) {
                out.put(v.station(), new Summary(problem, v.kind(), 1, v.at()));
            } else if (s.problem() == problem) {
                out.put(v.station(), new Summary(problem, s.kind(), s.people() + 1, s.at()));
            } else {
                closed.add(v.station());
            }
        }
        return Map.copyOf(out);
    }

    private void clean(Instant now) {
        db.sql("delete from report where created_at < ?").param(time(now.minus(KEPT_FOR))).update();
        db.sql("update report set who = '' where who <> '' and created_at < ?").param(time(now.minus(COUNTS_FOR))).update();
    }

    public List<Report> of(String station, String device) {
        String mine = device(device, false);
        return db.sql("select r.id, r.kind, r.note, r.created_at, r.device from report r where r.station_id = ? and " + VISIBLE
                        + " order by r.created_at desc, r.id desc limit 20").param(station)
                .query((r, n) -> new Report(r.getLong(1), r.getString(2), r.getString(3), r.getObject(4, OffsetDateTime.class).toInstant(),
                        r.getString(5).equals(mine))).list();
    }

    /** A new report replaces the same browser's earlier one about this charger. Tips are kept apart from opinions. */
    @Transactional
    public void add(String station, String kind, String text, String device, String address) {
        if (kind == null || !KINDS.contains(kind)) {
            throw new BadReport("Choose what you found at this charger.");
        }
        String note = clean(text);
        boolean tip = kind.equals("TIP");
        if (tip && note.length() < 3) {
            throw new BadReport("Write a short tip for other drivers.");
        }
        String from = device(device, true);
        String who = who(address);
        if (!limits.allow("report hour " + who, 8, 3600) || !limits.allow("report day " + who, 25, DAY)
                || !limits.allow("report place " + who + station, 5, DAY)) {
            throw new TooMany("You have sent several reports already. Please try again later.");
        }
        if (!limits.allow("report everyone", 2000, DAY)) {
            throw new TooMany("Reports are paused for today. Please try again tomorrow.");
        }
        db.sql("delete from report where station_id = ? and device = ? and " + (tip ? "kind = 'TIP'" : "kind <> 'TIP'")).params(station, from).update();
        db.sql("insert into report (station_id, kind, note, created_at, device, who) values (?, ?, ?, ?, ?, ?)")
                .params(station, kind, note, time(clock.instant()), from, who).update();
        changed();
    }

    public void remove(long id, String device) {
        if (db.sql("delete from report where id = ? and device = ?").params(id, device(device, true)).update() == 0) {
            throw new BadReport("This report was already removed.");
        }
        changed();
    }

    /** Someone says a note is rude or false. Enough different people hide it until the owner has looked. */
    public void flag(long id, String address) {
        String who = who(address);
        if (!limits.allow("flag " + who, 20, DAY)) {
            throw new TooMany("You have reported several notes already. Please try again later.");
        }
        db.sql("merge into report_flag f using (select id, cast(? as varchar) w from report where id = ?) s on f.report_id = s.id and f.who = s.w "
                + "when not matched then insert (report_id, who) values (s.id, s.w)").params(who, id).update();
        changed();
    }

    /** Wrong keys are counted per address, so the key cannot be guessed. */
    public void checkModerator(String key, String address) {
        String name = "moderator " + who(address);
        if (limits.reached(name, 10, 900)) {
            throw new TooMany("Too many tries. Wait 15 minutes and try again.");
        }
        if (key == null || !MessageDigest.isEqual(key.getBytes(StandardCharsets.UTF_8), moderatorKey.getBytes(StandardCharsets.UTF_8))) {
            limits.allow(name, 10, 900);
            throw new BadReport("This owner link is not correct.");
        }
    }

    public List<ToReview> toReview() {
        return db.sql("select r.id, r.station_id, r.kind, r.note, r.created_at, (select count(*) from report_flag f where f.report_id = r.id) as flags, r.shown "
                        + "from report r order by case when r.shown = 'YES' and (select count(*) from report_flag f where f.report_id = r.id) > 0 then 0 else 1 end, "
                        + "r.created_at desc, r.id desc limit 300")
                .query((r, n) -> new ToReview(r.getLong(1), r.getString(2), r.getString(3), r.getString(4),
                        r.getObject(5, OffsetDateTime.class).toInstant(), r.getInt(6), r.getString(7))).list();
    }

    public void show(long id, boolean show) {
        db.sql("update report set shown = ? where id = ?").params(show ? "KEPT" : "NO", id).update();
        changed();
    }

    private synchronized void changed() {
        summary = null;
    }

    static String clean(String text) {
        String note = text == null ? "" : UNSEEN.matcher(text).replaceAll(" ").strip().replaceAll("\\s+", " ");
        if (note.codePointCount(0, note.length()) > MAX_NOTE) {
            throw new BadReport("Keep the note under " + MAX_NOTE + " characters.");
        }
        if (LINK.matcher(note).find()) {
            throw new BadReport("Please leave out links and email addresses.");
        }
        if (PHONE.matcher(DATE_OR_TIME.matcher(note).replaceAll("x")).find()) {
            throw new BadReport("Please leave out phone numbers.");
        }
        return note;
    }

    private String device(String id, boolean needed) {
        if (id == null || !id.matches("[0-9a-f-]{30,40}")) {
            if (needed) {
                throw new BadReport("Reload the page and try again.");
            }
            return "none";
        }
        return scramble("device " + id);
    }

    /** One home or phone can change the last half of an IPv6 address freely, so only the first half counts. */
    private String who(String address) {
        String a = address == null ? "" : address;
        if (a.contains(":") && a.matches("[0-9a-fA-F:.]{2,45}")) {
            try {
                byte[] b = java.net.InetAddress.getByName(a).getAddress();
                a = b.length == 16 ? HexFormat.of().formatHex(b, 0, 8) : a;
            } catch (java.net.UnknownHostException e) {
                // not a real address: the text itself is used
            }
        }
        return scramble("address " + a);
    }

    private String scramble(String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(text.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static OffsetDateTime time(Instant i) {
        return i.atOffset(ZoneOffset.UTC);
    }
}
