package services;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import models.Chain;
import models.ChatMsg;
import models.Data;
import models.Item;
import models.Meet;
import models.Offer;
import models.Report;
import models.Review;
import models.Token;
import models.PushSub;
import models.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * All of clipup's rules. Data is kept in memory for speed and every change is saved to the
 * database straight away (see {@link #persist()}). Every public method is synchronized, so
 * two people acting at once can't corrupt anything.
 *
 * Moderation runs on its own background thread: listings, profile photos, reports and appeals
 * are judged by the {@link Judge} (the AI agent) and the result is applied here.
 */
@Singleton
public class Store {
    private static final Logger log = LoggerFactory.getLogger(Store.class);

    public static final List<String> CATS = List.of("Tech", "Home", "Fun", "Outdoors", "Fashion", "Books", "Music",
        "Sports", "Toys & games", "Art & crafts", "Vehicles", "Tools", "Food & drink", "Experiences & services", "Other");
    private static final Pattern NAME = Pattern.compile("[a-z0-9._]{3,20}");
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");
    private static final long MONTH_MS = 2_592_000_000L;
    private static final long HOUR_MS = 3_600_000L;
    private static final long DAY_MS = 24 * HOUR_MS;
    private static final int MIN_PASSWORD = 8;
    private static final int REPORTS_TO_HIDE = 3;
    private static final int STRIKES_TO_SUSPEND = 3;
    static final String REPORT_HOLD = "Hidden after several reports while it is reviewed.";

    /** Something a signed-in user does. "extra" can carry values back to the page. */
    public interface Action {
        void run(User me, JsonNode body, ObjectNode extra);
    }

    /** Who a browser session belongs to. */
    public record Login(String name, int version) {}

    /** The site-wide services the page needs to know about. */
    public record Services(String googleClientId, boolean ids, ObjectNode paddle, String adsClient, String adsSlot, boolean didit) {}

    private final ObjectMapper om = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private final DocStore db;
    private final Mailer mailer;
    private final Judge judge;
    private final Paddle paddle;
    private final Services services;
    private Pusher pusher = Pusher.OFF;
    /** Null when this Store was made without Safepay. */
    private Safepay safepay;
    private final Data d = new Data();
    /** What each record looked like when last saved, so only changed records are written. */
    private final Map<String, String> saved = new HashMap<>();
    /** Failed sign-ins per name, to slow down password guessing. */
    private final Map<String, long[]> failures = new HashMap<>();
    private final ExecutorService moderation = Executors.newSingleThreadExecutor(r -> daemon(r, "clipup-moderation"));
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "clipup-timer"));
    /** The site's address for links in emails, set for each request. */
    private String base = "";
    /** Off: clipup is free and nothing paid is shown (PAID_FEATURES). */
    private final boolean paid;

    @Inject
    public Store(Config config, JdbcDocStore db, Mailer mailer, AiJudge judge, Paddle paddle, GoogleAuth google, Didit didit, Pusher pusher, Safepay safepay) {
        this(config, (DocStore) db, mailer, judge, paddle,
            new Services(google.live() ? google.clientId() : "", didit.live() && paddle.checkoutOpen(),
                paddle.checkoutOpen() ? paddle.pageConfig() : null, get(config, "clipup.ads.client"), get(config, "clipup.ads.slot"), didit.live()));
        this.pusher = pusher;
        this.safepay = safepay;
        if (safepay.hasKeys()) {
            timer.schedule(this::prepareSafepay, 5, TimeUnit.SECONDS);
            timer.scheduleAtFixedRate(this::askSafepayAboutAll, 10, 60, TimeUnit.MINUTES);
        }
        timer.scheduleAtFixedRate(this::weeklySummary, 1, 60, TimeUnit.MINUTES);
        timer.scheduleAtFixedRate(this::sweep, 5, 60, TimeUnit.MINUTES);
    }

    public Store(Config config, DocStore db, Mailer mailer, Judge judge, Paddle paddle, Services services) {
        this.db = db;
        this.mailer = mailer;
        this.judge = judge;
        this.paddle = paddle;
        this.services = services;
        this.paid = config.hasPath("clipup.paid") && config.getBoolean("clipup.paid");
        load();
    }

    private static String get(Config c, String key) {
        return c.hasPath(key) ? c.getString(key).trim() : "";
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    // ---------- loading and saving ----------

    private void load() {
        try {
            for (Map.Entry<String, String> e : db.loadAll("user").entrySet()) {
                User u = om.readValue(e.getValue(), User.class);
                migrate(u);
                d.users.put(e.getKey(), u);
                saved.put("user/" + e.getKey(), e.getValue());
            }
            for (Map.Entry<String, String> e : db.loadAll("offer").entrySet()) {
                d.offers.add(om.readValue(e.getValue(), Offer.class));
                saved.put("offer/" + e.getKey(), e.getValue());
            }
            d.offers.sort(Comparator.comparingLong(o -> o.created));
            for (Offer o : d.offers) migrate(o);
            for (Map.Entry<String, String> e : db.loadAll("report").entrySet()) {
                d.reports.add(om.readValue(e.getValue(), Report.class));
                saved.put("report/" + e.getKey(), e.getValue());
            }
            d.reports.sort(Comparator.comparingLong(r -> r.at));
            for (Map.Entry<String, String> e : db.loadAll("token").entrySet()) {
                d.tokens.put(e.getKey(), om.readValue(e.getValue(), Token.class));
                saved.put("token/" + e.getKey(), e.getValue());
            }
            String meta = db.loadAll("meta").get("site");
            if (meta != null) {
                d.meta.putAll(om.readValue(meta, new TypeReference<Map<String, Long>>() { }));
                saved.put("meta/site", meta);
            }
            String plans = db.loadAll("pay").get("plans");
            if (plans != null) {
                d.payPlans.putAll(om.readValue(plans, new TypeReference<Map<String, String>>() { }));
                saved.put("pay/plans", plans);
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A saved record could not be read", e);
        }
        persist(); // saves any records changed by migration
        log.info("clipup loaded {} members and {} offers", d.users.size(), d.offers.size());
    }

    /** Version 2 had one chain per member; version 3 keeps a list of chains. */
    private void migrate(User u) {
        if (u.chain != null) {
            if (!u.chain.isEmpty()) {
                Chain c = newChain();
                c.items.addAll(u.chain);
                c.goal = u.goal == null ? "" : u.goal;
                c.want = u.want == null ? "" : u.want;
                c.listed = u.listed == null || u.listed;
                c.done = u.done;
                c.checked = true;
                u.chains.add(c);
            }
            u.onboarded = true;
        }
        u.chain = null;
        u.goal = null;
        u.want = null;
        u.listed = null;
        u.done = null;
        u.role = null;
    }

    private void migrate(Offer o) {
        if (o.fromChain.isEmpty()) {
            User a = d.users.get(o.from);
            if (a != null && !a.chains.isEmpty()) o.fromChain = a.chains.get(0).id;
        }
        if (o.toChain.isEmpty()) {
            User b = d.users.get(o.to);
            if (b != null && !b.chains.isEmpty()) o.toChain = b.chains.get(0).id;
        }
    }

    /** Writes every record that changed since the last save, in one transaction. */
    private void persist() {
        long now = System.currentTimeMillis();
        d.tokens.values().removeIf(t -> t.expires < now);
        Map<String, String> current = new HashMap<>();
        try {
            for (User u : d.users.values()) current.put("user/" + u.name, om.writeValueAsString(u));
            for (Offer o : d.offers) current.put("offer/" + o.id, om.writeValueAsString(o));
            for (Report r : d.reports) current.put("report/" + r.id, om.writeValueAsString(r));
            for (Map.Entry<String, Token> e : d.tokens.entrySet()) current.put("token/" + e.getKey(), om.writeValueAsString(e.getValue()));
            current.put("meta/site", om.writeValueAsString(d.meta));
            current.put("pay/plans", om.writeValueAsString(d.payPlans));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        List<DocStore.Change> changes = new ArrayList<>();
        for (Map.Entry<String, String> e : current.entrySet()) {
            if (!e.getValue().equals(saved.get(e.getKey()))) changes.add(change(e.getKey(), e.getValue()));
        }
        for (String k : saved.keySet()) {
            if (!current.containsKey(k)) changes.add(change(k, null));
        }
        if (changes.isEmpty()) return;
        try {
            db.apply(changes);
            saved.clear();
            saved.putAll(current);
        } catch (RuntimeException e) {
            log.error("Saving to the database failed", e);
            throw new ApiException(500, "Something went wrong while saving. Please try again.");
        }
    }

    private static DocStore.Change change(String key, String json) {
        int slash = key.indexOf('/');
        return new DocStore.Change(key.substring(0, slash), key.substring(slash + 1), json);
    }

    private void count(String key) {
        d.meta.merge(key, 1L, Long::sum);
    }

    // ---------- accounts ----------

    public synchronized Login signup(JsonNode b, String baseUrl) {
        base = mailer.baseUrl(baseUrl);
        String name = str(b, "name", 40).toLowerCase(Locale.ROOT);
        String email = str(b, "email", 120).toLowerCase(Locale.ROOT);
        String pw = b.path("password").asText("");
        checkName(name);
        if (!EMAIL.matcher(email).matches()) throw new ApiException("Enter a valid email address.");
        if (pw.length() < MIN_PASSWORD) throw new ApiException("Use a password of at least " + MIN_PASSWORD + " characters.");
        if (byEmail(email) != null) throw new ApiException("There is already an account with that email. Try signing in.");
        User u = new User();
        u.name = name;
        u.email = email;
        u.salt = Passwords.newSalt();
        u.pwHash = Passwords.hash(pw, u.salt);
        u.joined = System.currentTimeMillis();
        d.users.put(name, u);
        sendVerify(u);
        persist();
        return new Login(name, u.sessionVersion);
    }

    private void checkName(String name) {
        if (!NAME.matcher(name).matches()) {
            throw new ApiException("Pick a username of 3 to 20 letters, numbers, dots or underscores.");
        }
        if (d.users.containsKey(name) || name.equals("you") || name.equals("clipup") || reserved(name, null)) {
            throw new ApiException("That username is taken. Try another.");
        }
    }

    /** True when someone other than {@code me} gave up this name less than 30 days ago. */
    private boolean reserved(String name, User me) {
        long now = System.currentTimeMillis();
        for (User u : d.users.values()) if (u != me && name.equals(u.prevName) && u.prevNameUntil > now) return true;
        return false;
    }

    /** Signs in (or signs up) with a checked Google account. */
    public synchronized Login google(GoogleAuth.Person p) {
        User u = null;
        for (User x : d.users.values()) if (p.sub().equals(x.googleSub)) u = x;
        if (u == null && p.emailVerified() && !p.email().isEmpty()) {
            u = byEmail(p.email());
            if (u != null) u.googleSub = p.sub(); // link Google to the existing account with that email
        }
        if (u == null) {
            u = new User();
            u.name = freeName(p.email().contains("@") ? p.email().substring(0, p.email().indexOf('@')) : p.name());
            u.email = p.email().toLowerCase(Locale.ROOT);
            u.googleSub = p.sub();
            u.joined = System.currentTimeMillis();
            d.users.put(u.name, u);
        }
        if (u.banned) throw new ApiException(403, "This account has been suspended. " + u.bannedReason);
        if (p.emailVerified() && u.email.equalsIgnoreCase(p.email())) u.emailVerified = true;
        creditInvite(u);
        persist();
        return new Login(u.name, u.sessionVersion);
    }

    /** A free username made from a Google email or name, e.g. "mharis" or "mharis2". */
    private String freeName(String seed) {
        String s = seed.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._]", "");
        if (s.length() > 16) s = s.substring(0, 16);
        while (s.length() < 3) s += "x";
        String n = s;
        for (int i = 2; d.users.containsKey(n) || n.equals("you") || n.equals("clipup") || reserved(n, null); i++) n = s + i;
        return n;
    }

    public synchronized Login login(JsonNode b) {
        String who = str(b, "name", 120).toLowerCase(Locale.ROOT);
        String pw = b.path("password").asText("");
        User u = who.contains("@") ? byEmail(who) : d.users.get(who);
        String key = u != null ? u.name : who;
        long now = System.currentTimeMillis();
        long[] f = failures.get(key);
        if (f != null && f[0] >= 8 && now - f[1] < 15 * 60_000L) {
            throw new ApiException(429, "Too many wrong tries. Wait 15 minutes, or use Forgot password.");
        }
        if (u == null || !Passwords.matches(pw, u.salt, u.pwHash)) {
            long[] g = (f == null || now - f[1] > 15 * 60_000L) ? new long[] {0, now} : f;
            g[0]++;
            g[1] = now;
            failures.put(key, g);
            if (u != null && u.pwHash.isEmpty() && !u.googleSub.isEmpty()) {
                throw new ApiException("This account signs in with Google. Use Continue with Google.");
            }
            throw new ApiException("That username and password don't match.");
        }
        failures.remove(key);
        if (u.banned) throw new ApiException(403, "This account has been suspended. " + u.bannedReason);
        return new Login(u.name, u.sessionVersion);
    }

    /** True when the session still belongs to an active account. */
    public synchronized boolean valid(String name, int version) {
        User u = d.users.get(name);
        return u != null && !u.banned && u.sessionVersion == version;
    }

    public synchronized void forgot(JsonNode b, String baseUrl) {
        base = mailer.baseUrl(baseUrl);
        String who = str(b, "who", 120).toLowerCase(Locale.ROOT);
        User u = who.contains("@") ? byEmail(who) : d.users.get(who);
        // Always answer the same way, so nobody can find out which accounts exist.
        if (u == null || u.banned || u.email.isEmpty()) return;
        d.tokens.values().removeIf(t -> t.user.equals(u.name) && t.kind.equals("reset"));
        String token = newToken("reset", u, HOUR_MS);
        mailer.send(u.email, "Reset your clipup password",
            "Hi " + u.name + ",\n\nSomeone asked to reset your clipup password. If it was you, open this link "
                + "within 1 hour to choose a new one:\n\n" + base + "/#reset=" + token
                + "\n\nIf it wasn't you, ignore this email. Your password stays the same.\n\nclipup");
        persist();
    }

    public synchronized void reset(JsonNode b) {
        Token t = useToken(str(b, "token", 100), "reset");
        String pw = b.path("password").asText("");
        if (pw.length() < MIN_PASSWORD) throw new ApiException("Use a password of at least " + MIN_PASSWORD + " characters.");
        User u = d.users.get(t.user);
        if (u == null) throw new ApiException("That link is no longer valid.");
        setPassword(u, pw);
        u.emailVerified = true; // they proved they read this inbox
        creditInvite(u);
        persist();
    }

    public synchronized void verifyEmail(JsonNode b) {
        Token t = useToken(str(b, "token", 100), "verify");
        User u = d.users.get(t.user);
        if (u == null || !u.email.equals(t.email)) throw new ApiException("That link is no longer valid.");
        u.emailVerified = true;
        creditInvite(u);
        persist();
    }

    private Token useToken(String token, String kind) {
        Token t = token.isEmpty() ? null : d.tokens.remove(Passwords.sha256(token));
        if (t == null || !t.kind.equals(kind) || t.expires < System.currentTimeMillis()) {
            throw new ApiException("That link has expired or was already used. Ask for a new one.");
        }
        return t;
    }

    private String newToken(String kind, User u, long validMs) {
        String token = Passwords.newToken();
        Token t = new Token();
        t.hash = Passwords.sha256(token);
        t.kind = kind;
        t.user = u.name;
        t.email = u.email;
        t.expires = System.currentTimeMillis() + validMs;
        d.tokens.put(t.hash, t);
        return token;
    }

    private void sendVerify(User u) {
        d.tokens.values().removeIf(t -> t.user.equals(u.name) && t.kind.equals("verify"));
        String token = newToken("verify", u, 48 * HOUR_MS);
        mailer.send(u.email, "Confirm your email for clipup",
            "Hi " + u.name + ",\n\nWelcome to clipup! Confirm your email by opening this link:\n\n" + base + "/#verify=" + token
                + "\n\nOnce it's confirmed, clipup can email you about offers and help you reset your password.\n\nclipup");
    }

    private void setPassword(User u, String pw) {
        u.salt = Passwords.newSalt();
        u.pwHash = Passwords.hash(pw, u.salt);
        u.sessionVersion++;
        d.tokens.values().removeIf(t -> t.user.equals(u.name) && t.kind.equals("reset"));
        failures.remove(u.name); // a fresh password lifts any lock from wrong tries
    }

    private User byEmail(String email) {
        for (User u : d.users.values()) if (u.email.equalsIgnoreCase(email)) return u;
        return null;
    }

    // ---------- the page's view of everything ----------

    public synchronized ObjectNode state(String name) {
        User me = real(name);
        if (refreshPlan(me)) persist();
        return view(me);
    }

    /** Runs an action for the signed-in user, saves, and returns the new view. */
    public synchronized ObjectNode act(String name, String baseUrl, JsonNode body, Action a) {
        base = mailer.baseUrl(baseUrl);
        User me = real(name);
        refreshPlan(me);
        ObjectNode extra = om.createObjectNode();
        a.run(me, body == null ? om.createObjectNode() : body, extra);
        persist();
        if (!d.users.containsKey(me.name) || me.banned) {
            ObjectNode out = om.createObjectNode();
            out.put("signedIn", false);
            return out;
        }
        ObjectNode v = view(me);
        v.set("extra", extra);
        return v;
    }

    public Action action(String action) {
        switch (action) {
            case "location": return this::setLocation;
            case "start": return this::newChainAction;
            case "outside": return this::outsideSwap;
            case "edit": return this::editItem;
            case "want": return this::setWant;
            case "pause": return (me, b, x) -> pause(me, chainOf(me, b));
            case "resume": return (me, b, x) -> resume(me, chainOf(me, b));
            case "keep": return this::keep;
            case "delete": return (me, b, x) -> deleteListing(me, chainOf(me, b));
            case "boost": return (me, b, x) -> boost(me, chainOf(me, b));
            case "appeal": return (me, b, x) -> appeal(me, chainOf(me, b));
            case "seen": return this::seen;
            case "offer": return this::newOffer;
            case "report": return this::report;
            case "avatar": return this::avatar;
            case "onboarded": return (me, b, x) -> me.onboarded = true;
            case "username": return this::rename;
            case "socials": return this::socials;
            case "invited": return this::invited;
            case "resendVerify": return (me, b, x) -> resendVerify(me);
            case "email": return this::changeEmail;
            case "password": return this::changePassword;
            case "settings": return this::settings;
            case "pushOn": return this::pushOn;
            case "pushOff": return this::pushOff;
            case "deleteAccount": return this::deleteAccount;
            default: throw new ApiException(404, "Unknown action");
        }
    }

    public Action offerAction(String id, String action) {
        return (me, b, x) -> offerStep(me, id, action, b);
    }

    /** What a public item page shows. Only for items that are listed on Discover right now. */
    public record PublicItem(String owner, String ownerPhoto, String item, String cat, String desc, String want,
                             String place, List<String> photos, boolean verified, int trades) {}

    public synchronized PublicItem publicItem(String name, String chainId) {
        User u = d.users.get(name == null ? "" : name.toLowerCase(Locale.ROOT));
        if (u == null || u.banned) return null;
        Chain c = u.chain(chainId);
        if (c == null || !c.live()) return null;
        Item it = c.cur();
        List<String> ph = new ArrayList<>();
        for (String id : it.photos()) ph.add(photoUrl(id));
        return new PublicItem(u.name, photoUrl(u.photo), it.item, it.cat, it.desc,
            c.want.isEmpty() ? "Open to offers" : c.want, u.locLabel, ph, u.idVerified, u.trades());
    }

    public DocStore.Photo photo(String id) {
        return Photos.validId(id) ? db.getPhoto(id) : null;
    }

    private User real(String name) {
        User u = name == null ? null : d.users.get(name);
        if (u == null || u.banned) throw new ApiException(401, "Please sign in.");
        return u;
    }

    private User user(String name) {
        User u = d.users.get(name);
        if (u == null) throw new ApiException("That member no longer exists.");
        return u;
    }

    private Chain chainOf(User me, JsonNode b) {
        Chain c = me.chain(str(b, "chain", 20));
        if (c == null) throw new ApiException("That item no longer exists.");
        return c;
    }

    private static Chain newChain() {
        Chain c = new Chain();
        c.id = UUID.randomUUID().toString().substring(0, 10);
        c.created = System.currentTimeMillis();
        return c;
    }

    // ---------- account settings ----------

    private void resendVerify(User me) {
        if (me.emailVerified) throw new ApiException("Your email is already confirmed.");
        sendVerify(me);
    }

    private void changeEmail(User me, JsonNode b, ObjectNode x) {
        checkPassword(me, b);
        String email = str(b, "email", 120).toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) throw new ApiException("Enter a valid email address.");
        User other = byEmail(email);
        if (other != null && other != me) throw new ApiException("Another account already uses that email.");
        if (email.equals(me.email)) return;
        me.email = email;
        me.emailVerified = false;
        sendVerify(me);
    }

    private void changePassword(User me, JsonNode b, ObjectNode x) {
        if (!me.pwHash.isEmpty()) checkPassword(me, b);
        String pw = b.path("newPassword").asText("");
        if (pw.length() < MIN_PASSWORD) throw new ApiException("Use a password of at least " + MIN_PASSWORD + " characters.");
        setPassword(me, pw);
        x.put("sessionVersion", me.sessionVersion);
    }

    /** Remembers a phone or computer where the member turned on pop-up notifications. */
    private void pushOn(User me, JsonNode b, ObjectNode x) {
        String ep = b.path("endpoint").asText("").trim();
        String p256dh = b.path("p256dh").asText("").trim(), auth = b.path("auth").asText("").trim();
        need(ep.startsWith("https://") && ep.length() <= 1000 && !p256dh.isEmpty() && p256dh.length() <= 200
            && !auth.isEmpty() && auth.length() <= 100, "That device can't get notifications.");
        // One device belongs to whoever turned it on last (people can share a phone).
        for (User u : d.users.values()) u.pushSubs.removeIf(s -> s.endpoint.equals(ep));
        me.pushSubs.add(new PushSub(ep, p256dh, auth));
        while (me.pushSubs.size() > 10) me.pushSubs.remove(0);
    }

    private void pushOff(User me, JsonNode b, ObjectNode x) {
        String ep = b.path("endpoint").asText("");
        me.pushSubs.removeIf(s -> s.endpoint.equals(ep));
    }

    /** Sends a pop-up notification to every device where this member turned them on. */
    private void push(User to, String title, String body, String tag) {
        if (to == null || to.pushSubs.isEmpty()) return;
        String name = to.name;
        pusher.send(to.pushSubs, title, body, base + "/#offers", tag, gone -> {
            synchronized (this) {
                User u = d.users.get(name);
                if (u != null && u.pushSubs.removeIf(s -> s.endpoint.equals(gone.endpoint))) persist();
            }
        });
    }

    private static String clip(String t, int n) {
        return t.length() <= n ? t : t.substring(0, n - 1) + "…";
    }

    private void settings(User me, JsonNode b, ObjectNode x) {
        if (b.has("emailOffers")) me.emailOffers = b.path("emailOffers").asBoolean(true);
    }

    /** The social sites a profile can link to, and what a handle on each may look like. */
    static final Map<String, Pattern> SOCIALS = new LinkedHashMap<>();
    static {
        SOCIALS.put("instagram", Pattern.compile("[A-Za-z0-9._]{1,30}"));
        SOCIALS.put("tiktok", Pattern.compile("[A-Za-z0-9._]{2,24}"));
        SOCIALS.put("facebook", Pattern.compile("[A-Za-z0-9.]{5,50}"));
        SOCIALS.put("youtube", Pattern.compile("[A-Za-z0-9._-]{3,30}"));
        SOCIALS.put("x", Pattern.compile("[A-Za-z0-9_]{1,15}"));
    }
    private static final Map<String, String> SOCIAL_NAMES = Map.of("instagram", "Instagram", "tiktok", "TikTok",
        "facebook", "Facebook", "youtube", "YouTube", "x", "X");

    /** Turns "@name", "name" or a full profile link into just the handle; null if it isn't one. */
    static String socialHandle(String site, String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return "";
        s = s.replaceFirst("(?i)^https?://", "").replaceFirst("(?i)^(www\\.|m\\.|mobile\\.)", "");
        String host = switch (site) {
            case "instagram" -> "instagram\\.com/";
            case "tiktok" -> "tiktok\\.com/";
            case "facebook" -> "(facebook|fb)\\.com/";
            case "youtube" -> "youtube\\.com/";
            default -> "(x|twitter)\\.com/";
        };
        s = s.replaceFirst("(?i)^" + host, "");
        if (s.contains("/") && !s.endsWith("/")) return null; // a post or page link, not a profile
        s = s.replaceAll("[/?#].*$", "").replaceFirst("^@", "");
        return SOCIALS.get(site).matcher(s).matches() ? s : null;
    }

    private void socials(User me, JsonNode b, ObjectNode x) {
        Map<String, String> next = new LinkedHashMap<>();
        for (String site : SOCIALS.keySet()) {
            String h = socialHandle(site, str(b, site, 200));
            if (h == null) throw new ApiException("That doesn't look like a valid " + SOCIAL_NAMES.get(site) + " username. Enter it like @yourname.");
            if (!h.isEmpty()) next.put(site, h);
        }
        me.socials = next;
    }

    // ---------- invites ----------

    static final int INVITE_FIRST = 3, INVITE_FIRST_BOOSTS = 1, INVITE_SECOND = 10, INVITE_SECOND_BOOSTS = 3;

    /** A new member says who invited them (from the invite link they used). Only within 2 days of joining. */
    private void invited(User me, JsonNode b, ObjectNode x) {
        String by = str(b, "by", 40).toLowerCase(Locale.ROOT);
        if (!me.invitedBy.isEmpty() || by.isEmpty() || by.equals(me.name)) return;
        if (System.currentTimeMillis() - me.joined > 2 * DAY_MS) return;
        User inviter = d.users.get(by);
        if (inviter == null || inviter.banned || inviter.email.equalsIgnoreCase(me.email)) return;
        me.invitedBy = inviter.name;
        creditInvite(me);
    }

    /** Counts a friend for their inviter once they've confirmed their email and have a checked, visible listing. */
    private void creditInvite(User u) {
        if (u == null || u.inviteCounted || u.invitedBy.isEmpty() || !u.emailVerified || u.banned) return;
        boolean listed = false;
        for (Chain c : u.chains) if (c.checked && !c.hidden && !c.items.isEmpty()) listed = true;
        if (!listed) return;
        User inviter = d.users.get(u.invitedBy);
        if (inviter == null) return;
        u.inviteCounted = true;
        inviter.invites++;
        count("invites");
        if (inviter.invites == INVITE_FIRST) {
            inviter.bonusBoosts += INVITE_FIRST_BOOSTS;
            notify(inviter, "You earned a free boost on clipup", INVITE_FIRST
                + " friends you invited have joined clipup and listed an item, so you've earned a free boost. "
                + "Use it on My chain to show your item first on Discover for 24 hours.\n\nInvite " + (INVITE_SECOND - INVITE_FIRST)
                + " more and you'll get " + INVITE_SECOND_BOOSTS + " more boosts.");
        } else if (inviter.invites == INVITE_SECOND) {
            inviter.bonusBoosts += INVITE_SECOND_BOOSTS;
            notify(inviter, "You earned " + INVITE_SECOND_BOOSTS + " free boosts on clipup", INVITE_SECOND + " friends you invited have joined clipup. Thank you! You've earned " + INVITE_SECOND_BOOSTS
                + " more free boosts. Use them on My chain.");
        }
    }

    private void deleteAccount(User me, JsonNode b, ObjectNode x) {
        // Otherwise the plan would keep charging someone who can no longer sign in to stop it.
        if (!me.safepaySubscription.isEmpty()) throw new ApiException("Your plan is still renewing. Cancel it first in Settings, under Plan. Then you can delete your account.");
        if (!me.pwHash.isEmpty()) checkPassword(me, b);
        else if (!"DELETE".equals(str(b, "confirm", 10))) throw new ApiException("Type DELETE to confirm.");
        closeOffersOf(me, null);
        d.tokens.values().removeIf(t -> t.user.equals(me.name));
        d.users.remove(me.name);
    }

    private void checkPassword(User me, JsonNode b) {
        if (!Passwords.matches(b.path("password").asText(""), me.salt, me.pwHash)) {
            throw new ApiException("Your current password isn't right.");
        }
    }

    static final long RENAME_EVERY_MS = 30 * DAY_MS;

    /** When this member may change their username next (0 = now). Free during sign-up, then once every 30 days. */
    private long renameAfter(User me) {
        if (!me.onboarded && me.chains.isEmpty()) return 0;
        long next = me.renamedAt + RENAME_EVERY_MS;
        return next > System.currentTimeMillis() ? next : 0;
    }

    /** Changes the username everywhere: offers, chats, reviews, reports, invites. The old name stays reserved for 30 days. */
    private void rename(User me, JsonNode b, ObjectNode x) {
        String name = str(b, "name", 40).toLowerCase(Locale.ROOT);
        if (name.equals(me.name)) return;
        long after = renameAfter(me);
        if (after > 0) {
            throw new ApiException("You can change your username once every 30 days. Next change: "
                + java.time.Instant.ofEpochMilli(after).atZone(ZoneOffset.UTC).toLocalDate() + ".");
        }
        boolean signup = !me.onboarded && me.chains.isEmpty();
        boolean ownOld = name.equals(me.prevName) && me.prevNameUntil > System.currentTimeMillis();
        if (!ownOld) checkName(name);
        else if (d.users.containsKey(name)) throw new ApiException("That username is taken. Try another.");
        String old = me.name;
        for (Token t : d.tokens.values()) if (t.user.equals(old)) t.user = name;
        for (Offer o : d.offers) {
            if (o.from.equals(old)) o.from = name;
            if (o.to.equals(old)) o.to = name;
            if (o.meet != null && o.meet.by.equals(old)) o.meet.by = name;
            for (ChatMsg m : o.chat) if (m.f.equals(old)) m.f = name;
            if (o.hiddenFor.remove(old)) o.hiddenFor.add(name);
            if (o.fromItem != null && o.fromItem.who.equals(old)) o.fromItem.who = name;
            if (o.toItem != null && o.toItem.who.equals(old)) o.toItem.who = name;
        }
        for (Report r : d.reports) {
            if (r.by.equals(old)) r.by = name;
            if (r.u.equals(old)) r.u = name;
        }
        for (User u : d.users.values()) {
            for (Review r : u.reviews) if (r.u.equals(old)) r.u = name;
            if (u.hidden.remove(old)) u.hidden.add(name);
            if (u.invitedBy.equals(old)) u.invitedBy = name;
            for (Chain c : u.chains) {
                if (c.viewers.remove(old)) c.viewers.add(name);
                for (Item it : c.items) if (it.who.equals(old)) it.who = name;
            }
        }
        d.users.remove(old);
        me.name = name;
        d.users.put(name, me);
        if (!signup) {
            me.renamedAt = System.currentTimeMillis();
            me.prevName = old;
            me.prevNameUntil = me.renamedAt + RENAME_EVERY_MS;
        }
        x.put("renamed", name);
    }

    private void avatar(User me, JsonNode b, ObjectNode x) {
        String p = b.path("photo").asText("");
        if (p.isEmpty()) {
            me.photo = "";
            return;
        }
        me.photo = storePhoto(p);
        String name = me.name, photo = me.photo;
        later(() -> checkAvatar(name, photo));
    }

    // ---------- location ----------

    private void setLocation(User me, JsonNode b, ObjectNode x) {
        String label = str(b, "label", 60);
        if (label.isEmpty()) {
            me.locLabel = "";
            me.lat = null;
            me.lng = null;
            return;
        }
        me.locLabel = label;
        Double lat = num(b, "lat"), lng = num(b, "lng");
        if (lat != null && lng != null && Math.abs(lat) <= 90 && Math.abs(lng) <= 180) {
            me.lat = lat;
            me.lng = lng;
        } else if (b.has("lat")) {
            me.lat = null;
            me.lng = null;
        }
    }

    // ---------- plans ----------

    /** Grants Max's monthly boost and pauses extra items after a plan ends. True if anything changed. */
    private boolean refreshPlan(User me) {
        boolean changed = false;
        String plan = me.activePlan(System.currentTimeMillis());
        if ("max".equals(plan)) {
            String month = YearMonth.now(ZoneOffset.UTC).toString();
            if (!month.equals(me.boostMonth)) {
                me.boostMonth = month;
                me.boostCredits = 1;
                changed = true;
            }
        }
        int limit = User.limitFor(plan);
        List<Chain> live = new ArrayList<>();
        for (Chain c : me.chains) if (c.active() && c.listed) live.add(c);
        // keep the oldest ones live; the member can choose others with Pause / Resume
        for (int i = limit; i < live.size(); i++) {
            live.get(i).listed = false;
            closeOffersOfChain(me, live.get(i), null);
            changed = true;
        }
        return changed;
    }

    private int limit(User me) {
        return User.limitFor(me.activePlan(System.currentTimeMillis()));
    }

    private void boost(User me, Chain c) {
        boolean max = "max".equals(me.activePlan(System.currentTimeMillis()));
        if (!c.live()) throw new ApiException("Only a listed item can be boosted.");
        if (max && me.boostCredits > 0) me.boostCredits--;
        else if (me.bonusBoosts > 0) me.bonusBoosts--;
        else if (max) throw new ApiException("You've used this month's boost. A new one arrives next month.");
        else throw new ApiException("You don't have a boost. Invite friends or get Max to earn one.");
        c.boostUntil = System.currentTimeMillis() + DAY_MS;
    }

    // ---------- my chains ----------

    private void newChainAction(User me, JsonNode b, ObjectNode x) {
        int limit = limit(me);
        if (me.activeChains() >= limit) {
            throw new ApiException(limit == 1
                ? "You can trade 1 item at a time. Keep or delete your item to add another." + (paid ? " Or upgrade to Pro for 3." : "")
                : "You've reached your plan's limit of " + limit + " items. Keep or delete one to add another.");
        }
        long live = me.chains.stream().filter(c -> c.active() && c.listed).count();
        String goal = str(b, "goal", 60);
        Item it = readItem(b, goal, true);
        Chain c = newChain();
        c.items.add(it);
        c.goal = goal;
        c.listed = live < limit;
        me.chains.add(c);
        String loc = str(b, "loc", 60);
        if (!loc.isEmpty() && !loc.equals(me.locLabel)) {
            me.locLabel = loc;
            me.lat = null;
            me.lng = null;
        }
        x.put("chain", c.id);
        queueListing(me, c);
    }

    /** Records a swap done outside clipup: the chain moves up to the new item. */
    private void outsideSwap(User me, JsonNode b, ObjectNode x) {
        Chain c = chainOf(me, b);
        if (!c.active()) throw new ApiException("That chain is finished. Add a new item instead.");
        Item it = readItem(b, "", true);
        closeOffersOfChain(me, c, "closed");
        c.items.add(it);
        c.want = "";
        c.checked = false;
        queueListing(me, c);
    }

    private void editItem(User me, JsonNode b, ObjectNode x) {
        Chain c = chainOf(me, b);
        Item cu = c.cur();
        String desc = str(b, "desc", 300);
        String want = b.has("want") ? str(b, "want", 60) : c.want;
        boolean restricted = ContentRules.check(cu.item + " " + desc + " " + want, b.path("restrictedOk").asBoolean(false));
        boolean fresh = false;
        if (b.has("photos")) {
            List<String> sent = photoList(b);
            if (sent.isEmpty()) throw new ApiException("Keep at least one photo of your item.");
            if (sent.size() > MAX_PHOTOS) throw new ApiException("You can add up to " + MAX_PHOTOS + " photos.");
            List<String> had = cu.photos();
            List<String> ids = new ArrayList<>();
            for (String s : sent) {
                if (s.startsWith("/photos/")) {
                    String id = s.substring("/photos/".length());
                    if (had.contains(id) && !ids.contains(id)) ids.add(id);
                } else {
                    ids.add(storePhoto(s));
                    fresh = true;
                }
            }
            if (ids.isEmpty()) throw new ApiException("Keep at least one photo of your item.");
            cu.photo = ids.get(0);
            cu.more = new ArrayList<>(ids.subList(1, ids.size()));
        } else {
            String newPhoto = b.path("photo").asText("");
            if (!newPhoto.isEmpty() && !newPhoto.startsWith("/photos/")) {
                cu.photo = storePhoto(newPhoto);
                fresh = true;
            }
        }
        boolean changed = fresh || !desc.equals(cu.desc);
        cu.cat = cat(str(b, "cat", 40));
        cu.desc = desc;
        cu.restricted = restricted;
        c.want = want;
        if (changed) {
            c.checked = false;
            queueListing(me, c);
        }
    }

    private void setWant(User me, JsonNode b, ObjectNode x) {
        Chain c = chainOf(me, b);
        String v = str(b, "want", 60);
        String bad = ContentRules.banned(v);
        if (bad != null) throw new ApiException(bad);
        c.want = v;
    }

    private void pause(User me, Chain c) {
        c.listed = false;
        closeOffersOfChain(me, c, null);
    }

    private void resume(User me, Chain c) {
        if (!c.active()) throw new ApiException("This chain is finished. Add a new item to trade again.");
        if (c.listed) return;
        long live = me.chains.stream().filter(z -> z.active() && z.listed).count();
        if (live >= limit(me)) {
            throw new ApiException("You can list " + limit(me) + " at a time. Pause another item first" + (paid ? ", or upgrade." : "."));
        }
        c.listed = true;
    }

    private void keep(User me, JsonNode b, ObjectNode x) {
        Chain c = chainOf(me, b);
        int k = b.path("index").asInt(-1);
        if (c.done != null || k != c.items.size() - 1 || k < 0) {
            throw new ApiException("You can only keep the latest item in a chain.");
        }
        c.done = k;
        c.listed = false;
        closeOffersOfChain(me, c, null);
    }

    private void deleteListing(User me, Chain c) {
        if (!c.active()) throw new ApiException("That chain is already finished.");
        closeOffersOfChain(me, c, null);
        if (c.items.size() > 1) {
            c.items.remove(c.items.size() - 1);
            c.checked = true;
        } else {
            me.chains.remove(c);
        }
    }

    /** Remembers who has seen which listing, for Pro and Max stats. */
    private void seen(User me, JsonNode b, ObjectNode x) {
        int n = 0;
        for (JsonNode id : b.path("ids")) {
            if (++n > 100) break;
            String[] parts = id.asText("").split("/", 2);
            if (parts.length != 2 || parts[0].equals(me.name)) continue;
            User u = d.users.get(parts[0]);
            Chain c = u == null ? null : u.chain(parts[1]);
            if (c != null && c.viewers.size() < 5000) c.viewers.add(me.name);
        }
    }

    /** Closes open offers on one chain. status null means declined/withdrawn depending on side. */
    private void closeOffersOfChain(User u, Chain c, String status) {
        for (Offer o : d.offers) {
            if (!o.active()) continue;
            boolean mine = (o.from.equals(u.name) && o.fromChain.equals(c.id)) || (o.to.equals(u.name) && o.toChain.equals(c.id));
            if (!mine) continue;
            o.status = status != null ? status : (o.to.equals(u.name) ? "declined" : "withdrawn");
        }
    }

    private void closeOffersOf(User u, String status) {
        for (Offer o : d.offers) {
            if (!o.involves(u.name) || !o.active()) continue;
            o.status = status != null ? status : (o.to.equals(u.name) ? "declined" : "withdrawn");
        }
    }

    // ---------- offers ----------

    private void newOffer(User me, JsonNode b, ObjectNode x) {
        String to = str(b, "to", 40);
        User them = user(to);
        if (them == me) throw new ApiException("You can't trade with yourself.");
        Chain theirs = them.chain(str(b, "toChain", 20));
        if (theirs == null || !theirs.live() || them.banned) throw new ApiException("That item is no longer available.");
        Chain mine = me.chain(str(b, "fromChain", 20));
        if (mine == null) {
            List<Chain> live = me.chains.stream().filter(Chain::live).toList();
            if (live.size() == 1) mine = live.get(0);
        }
        if (mine == null) throw new ApiException(me.chains.isEmpty() ? "Add an item first." : "Pick which of your items to offer.");
        if (!mine.live()) throw new ApiException("That item of yours isn't listed. Resume trading on My chain first.");
        Item mi = mine.cur(), ti = theirs.cur();
        for (Offer o : d.offers) {
            if (o.active() && o.from.equals(me.name) && o.fromChain.equals(mine.id) && o.toChain.equals(theirs.id)) {
                throw new ApiException("You already offered " + to + " a trade for this.");
            }
        }
        String msg = str(b, "msg", 200);
        String bad = ContentRules.banned(msg);
        if (bad != null) throw new ApiException(bad);
        Offer o = new Offer();
        o.id = UUID.randomUUID().toString().substring(0, 12);
        o.from = me.name;
        o.to = to;
        o.fromChain = mine.id;
        o.toChain = theirs.id;
        o.fromItem = mi.copy();
        o.toItem = ti.copy();
        o.msg = msg.isEmpty() ? "Fair swap?" : msg;
        o.created = System.currentTimeMillis();
        d.offers.add(o);
        theirs.offersReceived++;
        notify(them, me.name + " offered you a trade on clipup",
            me.name + " would like to swap their " + mi.item + " for your " + ti.item + ".\n\n"
                + "Their message: \"" + o.msg + "\"\n\nSee the offer: " + base + "/#offers");
        push(them, "New offer from " + me.name, me.name + " offers their " + mi.item + " for your " + ti.item + ".", "offer-" + o.id);
    }

    private void notify(User to, String subject, String text) {
        if (to.emailVerified && to.emailOffers) {
            mailer.send(to.email, subject, "Hi " + to.name + ",\n\n" + text
                + "\n\nYou get these emails because offer alerts are on. Turn them off in clipup Settings.\n\nclipup");
        }
    }

    private Offer offer(User me, String id) {
        for (Offer o : d.offers) {
            if (o.id.equals(id) && o.involves(me.name)) return o;
        }
        throw new ApiException(404, "That offer no longer exists.");
    }

    private void offerStep(User me, String id, String action, JsonNode b) {
        Offer o = offer(me, id);
        boolean iAmTo = o.to.equals(me.name);
        User them = d.users.get(o.other(me.name));
        boolean needsThem = !action.equals("remove") && !action.equals("withdraw") && !action.equals("decline");
        if (them == null && needsThem) throw new ApiException("That member has left clipup.");
        switch (action) {
            case "accept": {
                need(iAmTo && "pending".equals(o.status), "This offer can't be accepted any more.");
                Chain myC = me.chain(o.toChain), theirC = them.chain(o.fromChain);
                need(myC != null && myC.live() && myC.cur().item.equals(o.toItem.item), "You no longer have that item.");
                need(theirC != null && theirC.live() && theirC.cur().item.equals(o.fromItem.item), "They no longer have that item.");
                o.status = "accepted";
                o.acceptedAt = System.currentTimeMillis();
                notify(them, me.name + " accepted your clipup offer",
                    me.name + " accepted your offer: your " + o.fromItem.item + " for their " + o.toItem.item + ".\n\n"
                        + "Agree on a meetup in a busy public place: " + base + "/#offers");
                push(them, me.name + " accepted your offer", "Your " + o.fromItem.item + " for their " + o.toItem.item + ". Now agree on a meetup.", "offer-" + o.id);
                break;
            }
            case "decline":
                need(iAmTo && "pending".equals(o.status), "This offer is no longer open.");
                o.status = "declined";
                break;
            case "withdraw":
                need(!iAmTo && "pending".equals(o.status), "This offer is no longer open.");
                o.status = "withdrawn";
                break;
            case "cancel":
                need("accepted".equals(o.status), "Only an accepted trade can be cancelled.");
                o.status = "cancelled";
                me.cancelled++;
                break;
            case "remove":
                if ("pending".equals(o.status)) o.status = iAmTo ? "declined" : "withdrawn";
                else if ("accepted".equals(o.status)) {
                    o.status = "cancelled";
                    me.cancelled++;
                }
                o.hiddenFor.add(me.name);
                break;
            case "meet": {
                need("accepted".equals(o.status), "Accept the trade before arranging a meetup.");
                String place = str(b, "place", 100), when = str(b, "when", 60);
                need(!place.isEmpty() && !when.isEmpty(), "Add the place and the time.");
                Meet m = new Meet();
                m.place = place;
                m.when = when;
                m.by = me.name;
                m.at = System.currentTimeMillis();
                o.meet = m;
                o.chat.add(new ChatMsg(me.name, "I propose we meet at " + place + ", " + when + "."));
                push(them, me.name + " suggested a meetup", place + ", " + when, "offer-" + o.id);
                break;
            }
            case "confirmMeet":
                need(o.meet != null && "proposed".equals(o.meet.status) && !o.meet.by.equals(me.name),
                    "There is no meetup to confirm.");
                o.meet.status = "confirmed";
                o.chat.add(new ChatMsg(me.name, "Works for me. See you there."));
                push(them, me.name + " confirmed the meetup", o.meet.place + ", " + o.meet.when, "offer-" + o.id);
                break;
            case "message": {
                need("accepted".equals(o.status) || "done".equals(o.status), "You can message once the trade is accepted.");
                String t = str(b, "text", 300);
                need(!t.isEmpty(), "Write a message first.");
                o.chat.add(new ChatMsg(me.name, t));
                push(them, me.name, clip(t, 120), "chat-" + o.id);
                break;
            }
            case "complete":
                need("accepted".equals(o.status), "Only an accepted trade can be completed.");
                if (iAmTo) o.toDone = true; else o.fromDone = true;
                if (o.fromDone && o.toDone) finish(o);
                break;
            case "review": {
                need("done".equals(o.status), "You can rate a trade once it is done.");
                boolean reviewed = iAmTo ? o.toReviewed : o.fromReviewed;
                need(!reviewed, "You already rated this trade.");
                int s = Math.max(1, Math.min(5, b.path("stars").asInt(5)));
                them.reviews.add(0, new Review(me.name, str(b, "comment", 160), s));
                if (iAmTo) o.toReviewed = true; else o.fromReviewed = true;
                break;
            }
            default:
                throw new ApiException(404, "Unknown action");
        }
    }

    /** Both sides confirmed: each person's chain moves up to the other's item. */
    private void finish(Offer o) {
        User a = user(o.from), b = user(o.to);
        Chain ca = a.chain(o.fromChain), cb = b.chain(o.toChain);
        boolean aOk = ca != null && ca.active() && ca.cur().item.equals(o.fromItem.item);
        boolean bOk = cb != null && cb.active() && cb.cur().item.equals(o.toItem.item);
        if (!aOk || !bOk) {
            o.status = "closed";
            throw new ApiException("One of the items changed, so this trade was closed.");
        }
        Item forA = cb.cur().copy();
        Item forB = ca.cur().copy();
        forA.who = b.name;
        forA.link = "";
        forB.who = a.name;
        forB.link = "";
        o.status = "done";
        o.doneAt = System.currentTimeMillis();
        closeOffersOfChain(a, ca, "closed");
        closeOffersOfChain(b, cb, "closed");
        moveUp(ca, forA);
        moveUp(cb, forB);
    }

    private void moveUp(Chain c, Item got) {
        c.items.add(got);
        c.want = "";
        c.done = null;
        c.listed = true;
        c.checked = true; // the item was already checked as the other member's listing
    }

    private static void need(boolean ok, String message) {
        if (!ok) throw new ApiException(message);
    }

    // ---------- reports and moderation ----------

    private void report(User me, JsonNode b, ObjectNode x) {
        Report r = new Report();
        r.id = UUID.randomUUID().toString().substring(0, 12);
        r.by = me.name;
        r.u = str(b, "u", 40);
        r.chain = str(b, "chain", 20);
        r.item = str(b, "item", 60);
        r.reason = str(b, "reason", 60);
        r.note = str(b, "note", 300);
        r.at = System.currentTimeMillis();
        User target = user(r.u);
        if (target == me) throw new ApiException("You can't report yourself.");
        for (Report z : d.reports) {
            if (z.by.equals(me.name) && z.u.equals(r.u) && z.chain.equals(r.chain) && z.status.equals("open")) {
                me.hidden.add(r.u);
                return; // already reported
            }
        }
        d.reports.add(r);
        me.hidden.add(r.u);
        count("reports");
        Chain c = target.chain(r.chain);
        Set<String> reporters = new LinkedHashSet<>();
        for (Report z : d.reports) {
            if (z.u.equals(r.u) && z.chain.equals(r.chain) && z.status.equals("open")) reporters.add(z.by);
        }
        if (c != null && reporters.size() >= REPORTS_TO_HIDE && !c.hidden) {
            c.hidden = true;
            c.hiddenReason = REPORT_HOLD;
            closeOffersOfChain(target, c, null);
        }
        String name = r.u, chain = r.chain;
        later(() -> reviewReports(name, chain));
    }

    private void appeal(User me, Chain c) {
        if (!c.hidden) throw new ApiException("This listing isn't hidden.");
        if (c.appealed) throw new ApiException("You've already appealed. The decision is final.");
        c.appealed = true;
        count("appeals");
        String name = me.name, id = c.id;
        later(() -> reviewAppeal(name, id));
    }

    private void queueListing(User me, Chain c) {
        String name = me.name, id = c.id;
        later(() -> checkListing(name, id));
    }

    /** Runs a moderation job on the background thread. */
    private void later(Runnable job) {
        moderation.submit(() -> {
            try {
                job.run();
            } catch (Exception e) {
                log.warn("Moderation job failed", e);
            }
        });
    }

    /**
     * Catches up on moderation that couldn't run earlier (the AI service was off or didn't answer):
     * unchecked listings, open reports and undecided appeals. Runs every hour.
     */
    synchronized void sweep() {
        if (!judge.live()) return;
        Set<String> reported = new LinkedHashSet<>();
        for (Report r : d.reports) if (r.status.equals("open")) reported.add(r.u + "/" + r.chain);
        for (String k : reported) {
            String[] p = k.split("/", 2);
            later(() -> reviewReports(p[0], p[1]));
        }
        for (User u : d.users.values()) {
            if (u.banned) continue;
            for (Chain c : u.chains) {
                String name = u.name, id = c.id;
                if (c.active() && !c.checked) later(() -> checkListing(name, id));
                if (c.hidden && c.appealed && !c.appealDecided) later(() -> reviewAppeal(name, id));
            }
        }
    }

    /** For tests: waits until queued moderation jobs are done. */
    void drainModeration() throws Exception {
        moderation.submit(() -> { }).get(30, TimeUnit.SECONDS);
    }

    private Judge.Photo photoFor(String id) {
        if (id == null || id.isEmpty()) return null;
        DocStore.Photo p = db.getPhoto(id);
        return p == null ? null : new Judge.Photo(p.mime(), p.data());
    }

    private static String listingText(Chain c) {
        Item it = c.cur();
        return "Item: " + it.item + "\nCategory: " + it.cat + "\nDescription: " + it.desc
            + "\nLooking for: " + c.want + "\nGoal: " + c.goal + (it.restricted ? "\n(Member confirmed it is a display/collectible blade.)" : "");
    }

    private String history(User u) {
        return "Member for " + ((System.currentTimeMillis() - u.joined) / DAY_MS) + " days, " + u.trades()
            + " completed trades, " + u.reviews.size() + " reviews, " + u.cancelled + " cancelled trades, "
            + u.strikes + " earlier moderation strikes, ID verified: " + (u.idVerified ? "yes" : "no") + ".";
    }

    private void checkListing(String name, String chainId) {
        String text, photo;
        List<String> ids;
        synchronized (this) {
            User u = d.users.get(name);
            Chain c = u == null ? null : u.chain(chainId);
            if (c == null || c.checked || c.cur() == null) return;
            text = listingText(c);
            ids = c.cur().photos();
            photo = String.join(",", ids);
        }
        if (!judge.live()) {
            markChecked(name, chainId, photo);
            return;
        }
        List<Judge.Photo> pics = new ArrayList<>();
        for (String id : ids) {
            Judge.Photo p = photoFor(id);
            if (p != null) pics.add(p);
        }
        Judge.Verdict v = judge.listing(text, pics);
        if (v == null) return; // the AI service didn't answer; checked again on the next change
        synchronized (this) {
            User u = d.users.get(name);
            Chain c = u == null ? null : u.chain(chainId);
            if (c == null || c.cur() == null || !photo.equals(String.join(",", c.cur().photos()))) return;
            c.checked = true;
            count("checked");
            apply(u, c, v);
            creditInvite(u);
            persistQuietly();
        }
    }

    private synchronized void markChecked(String name, String chainId, String photo) {
        User u = d.users.get(name);
        Chain c = u == null ? null : u.chain(chainId);
        if (c != null && c.cur() != null && photo.equals(String.join(",", c.cur().photos()))) {
            c.checked = true;
            creditInvite(u);
            persistQuietly();
        }
    }

    private void checkAvatar(String name, String photoId) {
        if (!judge.live()) return;
        Judge.Verdict v = judge.profilePhoto(photoFor(photoId));
        if (v == null || v.action().equals("allow")) return;
        synchronized (this) {
            User u = d.users.get(name);
            if (u == null || !photoId.equals(u.photo)) return;
            u.photo = "";
            strike(u, "Your profile photo was removed: " + v.reason());
            persistQuietly();
        }
    }

    private void reviewReports(String name, String chainId) {
        String text, photo, reports, hist;
        synchronized (this) {
            User u = d.users.get(name);
            Chain c = u == null ? null : u.chain(chainId);
            StringBuilder sb = new StringBuilder();
            for (Report r : d.reports) {
                if (r.u.equals(name) && r.chain.equals(chainId) && r.status.equals("open")) {
                    sb.append("- by ").append(r.by).append(": ").append(r.reason)
                        .append(r.note.isEmpty() ? "" : " (\"" + r.note + "\")").append('\n');
                }
            }
            if (u == null || sb.length() == 0) return;
            text = c == null || c.cur() == null ? "(listing no longer exists)" : listingText(c);
            photo = c == null || c.cur() == null ? null : c.cur().photo;
            reports = sb.toString();
            hist = history(u);
        }
        if (!judge.live()) return; // without the AI agent, only the 3-report rule applies
        Judge.Verdict v = judge.reports(text, photoFor(photo), reports, hist);
        if (v == null) return;
        synchronized (this) {
            User u = d.users.get(name);
            if (u == null) return;
            Chain c = u.chain(chainId);
            String status = v.action().equals("allow") ? "dismissed" : v.action().equals("hide") ? "hidden" : "banned";
            for (Report r : d.reports) {
                if (r.u.equals(name) && r.chain.equals(chainId) && r.status.equals("open")) {
                    r.status = status;
                    r.handledBy = "agent";
                }
            }
            if (v.action().equals("allow")) {
                if (c != null && c.hidden && REPORT_HOLD.equals(c.hiddenReason)) {
                    c.hidden = false;
                    c.hiddenReason = "";
                    count("restored");
                }
            } else if (c != null) {
                apply(u, c, v);
            } else if (v.action().equals("suspend")) {
                suspend(u, v.reason());
            }
            persistQuietly();
        }
    }

    private void reviewAppeal(String name, String chainId) {
        String text, photo, reason, hist;
        synchronized (this) {
            User u = d.users.get(name);
            Chain c = u == null ? null : u.chain(chainId);
            if (c == null || !c.hidden || c.cur() == null) return;
            text = listingText(c);
            photo = c.cur().photo;
            reason = c.hiddenReason;
            hist = history(u);
        }
        if (!judge.live()) return; // stays hidden until the AI agent is connected
        Judge.Verdict v = judge.appeal(text, photoFor(photo), reason, hist);
        if (v == null) return;
        synchronized (this) {
            User u = d.users.get(name);
            Chain c = u == null ? null : u.chain(chainId);
            if (c == null) return;
            c.appealDecided = true;
            if (v.action().equals("allow")) {
                c.hidden = false;
                c.hiddenReason = "";
                if (u.strikes > 0) u.strikes--;
                count("restored");
                notifyAlways(u, "Your clipup listing is back", "Good news: after your appeal, your listing \""
                    + c.cur().item + "\" is visible again.");
            } else {
                c.hiddenReason = (v.reason().isEmpty() ? c.hiddenReason : v.reason()) + " The appeal was reviewed; this decision is final.";
            }
            persistQuietly();
        }
    }

    /** Applies a hide/suspend verdict to a listing. */
    private void apply(User u, Chain c, Judge.Verdict v) {
        if (v.action().equals("allow")) return;
        String reason = v.reason().isEmpty() ? "It breaks clipup's trading rules." : v.reason();
        c.hidden = true;
        c.hiddenReason = reason;
        c.appealed = false;
        c.appealDecided = false;
        closeOffersOfChain(u, c, null);
        count("hidden");
        if (v.action().equals("suspend")) suspend(u, reason);
        else strike(u, "Your listing \"" + c.cur().item + "\" was hidden: " + reason
            + "\n\nIf you think this is a mistake, open My chain on clipup and tap Appeal.");
    }

    private void strike(User u, String message) {
        u.strikes++;
        if (u.strikes >= STRIKES_TO_SUSPEND) {
            suspend(u, "Several of your listings broke clipup's rules.");
        } else {
            notifyAlways(u, "A note about your clipup account", message);
        }
    }

    private void suspend(User u, String reason) {
        if (u.banned) return;
        u.banned = true;
        u.bannedReason = reason;
        u.sessionVersion++;
        closeOffersOf(u, null);
        for (Chain c : u.chains) c.listed = false;
        count("suspended");
        notifyAlways(u, "Your clipup account was suspended", "Your account was suspended: " + reason);
    }

    private void notifyAlways(User u, String subject, String text) {
        if (!u.email.isEmpty()) mailer.send(u.email, subject, "Hi " + u.name + ",\n\n" + text + "\n\nclipup");
    }

    private void persistQuietly() {
        try {
            persist();
        } catch (RuntimeException e) {
            log.warn("Saving after moderation failed; will retry with the next change", e);
        }
    }

    /** Once a week, emails the owner a short report. Nothing for them to do. */
    synchronized void weeklySummary() {
        try {
            long now = System.currentTimeMillis();
            long last = d.meta.getOrDefault("lastSummary", 0L);
            if (last == 0) {
                d.meta.put("lastSummary", now);
                persistQuietly();
                return;
            }
            if (now - last < 7 * DAY_MS) return;
            if (!mailer.ownerEmail().isEmpty()) {
                long members = d.users.size();
                long live = d.users.values().stream().mapToLong(u -> u.chains.stream().filter(Chain::live).count()).sum();
                long paid = d.users.values().stream().filter(u -> !"free".equals(u.activePlan(now))).count();
                long verified = d.users.values().stream().filter(u -> u.idVerified).count();
                mailer.send(mailer.ownerEmail(), "clipup weekly summary",
                    "Hi,\n\nHere's clipup's week. No action is needed.\n\n"
                        + "Members: " + members + "\nLive listings: " + live + "\nPaid members (Pro/Max): " + paid
                        + "\nID-verified members: " + verified + "\n\nModeration this week:\n"
                        + "- Listings checked: " + d.meta.getOrDefault("checked", 0L) + "\n"
                        + "- Reports received: " + d.meta.getOrDefault("reports", 0L) + "\n"
                        + "- Listings hidden: " + d.meta.getOrDefault("hidden", 0L) + "\n"
                        + "- Appeals: " + d.meta.getOrDefault("appeals", 0L) + "\n"
                        + "- Listings restored: " + d.meta.getOrDefault("restored", 0L) + "\n"
                        + "- Accounts suspended: " + d.meta.getOrDefault("suspended", 0L) + "\n"
                        + (judge.live() ? "" : "\nNote: the AI moderation agent isn't connected, so only the fixed rules ran.\n")
                        + "\nclipup");
            }
            for (String k : List.of("checked", "reports", "hidden", "appeals", "restored", "suspended")) d.meta.remove(k);
            d.meta.put("lastSummary", now);
            persistQuietly();
        } catch (Exception e) {
            log.warn("Weekly summary failed", e);
        }
    }

    // ---------- payments (Paddle) ----------

    /** Who to send to Paddle's portal: [customer id, subscription id]. */
    public synchronized String[] paddleIds(String name) {
        User u = real(name);
        return new String[] {u.paddleCustomer, u.paddleSubscription};
    }

    /** Applies a verified Paddle webhook event. */
    public synchronized void paddleEvent(JsonNode e) {
        String type = e.path("event_type").asText("");
        JsonNode data = e.path("data");
        String userName = data.path("custom_data").path("user").asText("");
        User u = d.users.get(userName);
        if (u == null) {
            log.warn("Paddle event {} for unknown member '{}'", type, userName);
            return;
        }
        String eventKey = "paddle:" + e.path("event_id").asText(data.path("id").asText("") + ":" + type);
        if (d.meta.containsKey(eventKey)) return; // already handled
        if (type.equals("transaction.completed")) {
            for (JsonNode it : data.path("items")) {
                if ("idcheck".equals(paddle.productFor(it.path("price").path("id").asText("")))) {
                    u.idCredits += 2; // one check and one free retry
                    count("idPurchases");
                }
            }
            if (!data.path("customer_id").asText("").isEmpty()) u.paddleCustomer = data.path("customer_id").asText();
        } else if (type.startsWith("subscription.")) {
            String product = null;
            for (JsonNode it : data.path("items")) {
                String p = paddle.productFor(it.path("price").path("id").asText(""));
                if (p != null && !p.equals("idcheck")) product = p;
            }
            String status = data.path("status").asText("");
            u.paddleCustomer = data.path("customer_id").asText(u.paddleCustomer);
            u.paddleSubscription = data.path("id").asText(u.paddleSubscription);
            if (product != null && (status.equals("active") || status.equals("trialing") || status.equals("past_due"))) {
                String[] pi = product.split("_");
                u.plan = pi[0];
                u.planInterval = pi[1];
                long ends = time(data.path("current_billing_period").path("ends_at").asText(""));
                u.planUntil = ends > 0 ? ends + DAY_MS : System.currentTimeMillis() + 32 * DAY_MS;
                u.planCancelling = "cancel".equals(data.path("scheduled_change").path("action").asText(""));
            } else if (status.equals("canceled") || status.equals("paused")) {
                u.planUntil = Math.min(u.planUntil, System.currentTimeMillis());
                u.planCancelling = false;
            }
            refreshPlan(u);
        }
        d.meta.put(eventKey, System.currentTimeMillis());
        long cutoff = System.currentTimeMillis() - 60 * DAY_MS;
        d.meta.entrySet().removeIf(en -> en.getKey().startsWith("paddle:") && en.getValue() < cutoff);
        persist();
    }

    // ---------- payments (Safepay) ----------

    /** Whether this member can pay through Safepay. In test mode only the owner can, so nobody gets a plan with a test card. */
    private boolean safepayFor(User u) {
        if (safepay == null || !safepay.open()) return false;
        return !safepay.sandbox() || (u.emailVerified && !u.email.isEmpty() && u.email.equalsIgnoreCase(mailer.ownerEmail()));
    }

    /** Checks the keys after a start, and creates the four plans at Safepay the first time. Not synchronized: it waits for Safepay. */
    private void prepareSafepay() {
        try {
            safepay.token();
            log.info("Safepay: the keys work");
            for (String p : List.of("pro_month", "pro_year", "max_month", "max_year")) safepayPlan(p);
            log.info("Safepay: all plans are ready");
            log.info("Safepay: can look up subscriptions ({} found)", safepay.subscriptions().size());
            if (safepay.sandbox()) log.info("Safepay test plans: {}", safepay.plansText());
        } catch (Exception e) {
            log.warn("Safepay isn't ready: {}", e.getMessage());
        }
    }

    /** Safepay's id for a plan, creating the plan if needed. */
    private String safepayPlan(String product) throws java.io.IOException {
        String key = safepay.planKey(product);
        synchronized (this) {
            String id = d.payPlans.get(key);
            if (id != null) return id;
        }
        String id = safepay.createPlan(product);
        synchronized (this) {
            d.payPlans.put(key, id);
            persist();
        }
        log.info("Safepay: created plan {}", key);
        return id;
    }

    /** Starts a payment and returns Safepay's page to send the member to. Not synchronized: it waits for Safepay. */
    public String startPayment(String name, String product, String baseUrl) {
        boolean idcheck = "idcheck".equals(product);
        synchronized (this) {
            User u = real(name);
            if (!safepayFor(u)) throw new ApiException("Payments are coming soon.");
            if (!Safepay.isProduct(product)) throw new ApiException("Pick a plan first.");
            if (idcheck && !services.didit()) throw new ApiException("ID checks aren't available yet.");
            if (idcheck && (u.idVerified || u.idCredits > 0)) throw new ApiException("You already have an ID check.");
            if (!idcheck && !u.paddleSubscription.isEmpty()) throw new ApiException("Cancel your current plan first.");
        }
        String ref = "cu_" + System.currentTimeMillis() + "_" + UUID.randomUUID();
        String site = mailer.baseUrl(baseUrl);
        String url;
        String pending = product;
        try {
            if (idcheck) {
                Safepay.Checkout c = safepay.oneTime(product, ref, site);
                pending = product + "|" + c.tracker();
                url = c.url();
            } else {
                url = safepay.planUrl(safepayPlan(product), ref, site);
            }
        } catch (java.io.IOException e) {
            log.warn("Safepay checkout failed: {}", e.getMessage());
            throw new ApiException(502, "The payment page couldn't open. You weren't charged. Please try again in a minute.");
        }
        synchronized (this) {
            User u = real(name);
            u.payRefs.put(ref, pending);
            while (u.payRefs.size() > 20) u.payRefs.remove(u.payRefs.keySet().iterator().next());
            persist();
        }
        return url;
    }

    /**
     * The backup for Safepay's messages: asks Safepay whether this member's started payments went through and whether
     * their plan renewed. Harmless to run twice. Not synchronized: it waits for Safepay.
     */
    public void askSafepay(String name) {
        if (safepay == null || !safepay.hasKeys()) return;
        Map<String, String> pending;
        String sub;
        boolean due;
        synchronized (this) {
            User u = real(name);
            pending = new LinkedHashMap<>(u.payRefs);
            sub = u.safepaySubscription;
            due = !sub.isEmpty() && u.planUntil - 2 * DAY_MS < System.currentTimeMillis();
        }
        try {
            List<JsonNode> subs = null;
            for (Map.Entry<String, String> p : pending.entrySet()) {
                if (p.getValue().contains("|")) {
                    String tracker = p.getValue().substring(p.getValue().indexOf('|') + 1);
                    if (!safepay.paid(tracker)) continue;
                    ObjectNode e = asked("payment.succeeded", tracker);
                    e.putObject("data").put("tracker", tracker).put("state", "TRACKER_ENDED");
                    safepayEvent(e);
                } else {
                    if (subs == null) subs = safepay.subscriptions();
                    for (JsonNode s : subs) if (p.getKey().equals(s.path("reference").asText(""))) subscriptionNow(s);
                }
            }
            if (due) subscriptionNow(safepay.subscription(sub));
        } catch (java.io.IOException e) {
            log.warn("Safepay couldn't be asked about a payment: {}", e.getMessage());
        }
        // Checkouts nobody finished: stop asking after 3 days.
        synchronized (this) {
            long old = System.currentTimeMillis() - 3 * DAY_MS;
            boolean removed = false;
            for (User u : d.users.values()) removed |= u.payRefs.keySet().removeIf(r -> startedAt(r) < old);
            if (removed) persist();
        }
    }

    /** Passes on what Safepay says about a subscription, as if Safepay had sent it. */
    private void subscriptionNow(JsonNode s) {
        String id = Safepay.idOf(s), status = s.path("status").asText("").toUpperCase(Locale.ROOT);
        long end = Safepay.endOf(s);
        if (status.equals("ACTIVE")) {
            ObjectNode e = asked("subscription.payment.succeeded", id + ":" + end);
            ObjectNode x = e.putObject("data");
            x.put("id", id).put("plan_id", Safepay.planOf(s)).put("reference", s.path("reference").asText(""));
            x.putObject("current_period_end_date").put("seconds", end);
            safepayEvent(e);
        } else if (status.equals("CANCELED") || status.equals("CANCELLED") || status.equals("ENDED")) {
            ObjectNode e = asked("subscription.canceled", id);
            e.putObject("data").put("id", id);
            safepayEvent(e);
        }
    }

    private ObjectNode asked(String type, String what) {
        return om.createObjectNode().put("token", "asked:" + type + ":" + what).put("type", type);
    }

    private static long startedAt(String ref) {
        try {
            return Long.parseLong(ref.split("_")[1]);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** Every hour: catches payments and renewals that Safepay's messages missed. */
    private void askSafepayAboutAll() {
        List<String> names = new ArrayList<>();
        synchronized (this) {
            for (User u : d.users.values()) if (!u.payRefs.isEmpty() || !u.safepaySubscription.isEmpty()) names.add(u.name);
        }
        for (String n : names) {
            try {
                askSafepay(n);
            } catch (Exception e) {
                log.warn("Safepay check failed for a member", e); // e.g. they deleted their account meanwhile
            }
        }
    }

    /** Stops the member's plan renewing. They keep it until the end of the time they paid for. */
    public void cancelPlan(String name) {
        String sub;
        synchronized (this) {
            sub = real(name).safepaySubscription;
        }
        if (sub.isEmpty()) throw new ApiException("You don't have a plan that renews.");
        try {
            safepay.cancel(sub);
        } catch (java.io.IOException e) {
            log.warn("Safepay cancel failed: {}", e.getMessage());
            throw new ApiException(502, "Your plan couldn't be cancelled right now. Please try again in a minute, or email us.");
        }
        synchronized (this) {
            stopped(real(name), sub);
            persist();
        }
    }

    private void stopped(User u, String sub) {
        if (!u.safepaySubscription.equals(sub)) return;
        u.safepaySubscription = "";
        u.planCancelling = true;
    }

    /** Applies a verified Safepay message. If a new plan replaced an old one, the old one is then cancelled. */
    public void safepayEvent(JsonNode e) {
        String old = applySafepay(e);
        if (old.isEmpty()) return;
        try {
            safepay.cancel(old);
        } catch (java.io.IOException x) {
            log.error("Safepay: couldn't cancel the replaced subscription {}. Cancel it in Safepay's dashboard. {}", old, x.getMessage());
            if (!mailer.ownerEmail().isEmpty()) {
                mailer.send(mailer.ownerEmail(), "clipup: cancel a subscription in Safepay",
                    "Hi,\n\nA member switched plans, but their old Safepay subscription couldn't be cancelled automatically:\n\n" + old
                        + "\n\nPlease cancel it in Safepay's dashboard so they aren't charged twice.\n\nclipup");
            }
        }
    }

    /** Returns a subscription that must be cancelled because a new one replaced it, or "". */
    private synchronized String applySafepay(JsonNode e) {
        String type = e.path("type").asText("");
        JsonNode data = e.path("data");
        String eventKey = "safepay:" + e.path("token").asText(type + ":" + data.path("id").asText("") + data.path("transaction_id").asText(data.path("tracker").asText("")));
        if (d.meta.containsKey(eventKey)) return ""; // already handled
        String replaced = "";
        if (type.equals("payment.succeeded")) {
            // Also sent for every plan payment; only our one-time payments have a tracker we saved.
            String tracker = data.path("tracker").asText("");
            User u = null;
            String ref = "";
            for (User x : d.users.values()) {
                for (Map.Entry<String, String> r : x.payRefs.entrySet()) {
                    if (!tracker.isEmpty() && r.getValue().equals("idcheck|" + tracker)) {
                        u = x;
                        ref = r.getKey();
                    }
                }
            }
            if (u == null || !"TRACKER_ENDED".equals(data.path("state").asText(""))) return "";
            u.payRefs.remove(ref);
            u.idCredits += 2; // one check and one free retry
            count("idPurchases");
        } else if (type.equals("subscription.payment.succeeded")) {
            String id = data.path("id").asText("");
            String ref = data.path("reference").asText("");
            if (id.isEmpty() || !"COMPLETE".equals(data.path("transaction_status").asText("COMPLETE"))) return "";
            User u = null;
            boolean first = false;
            for (User x : d.users.values()) {
                if (x.safepaySubscription.equals(id)) {
                    u = x;
                    first = false;
                    break;
                }
                if (!ref.isEmpty() && x.payRefs.containsKey(ref)) {
                    u = x;
                    first = true;
                }
            }
            String product = safepayProduct(data.path("plan_id").asText(""));
            if (u == null || product == null) {
                log.warn("Safepay payment for an unknown {}: subscription {}, plan {}", u == null ? "member" : "plan", id, data.path("plan_id").asText(""));
                return "";
            }
            if (first && !u.safepaySubscription.equals(id)) {
                replaced = u.safepaySubscription;
                u.safepaySubscription = id;
            }
            u.payRefs.remove(ref);
            String[] pi = product.split("_");
            long now = System.currentTimeMillis();
            long ends = data.path("current_period_end_date").path("seconds").asLong(0) * 1000;
            if (ends <= now) ends = now + (pi[1].equals("year") ? 365 : 31) * DAY_MS;
            u.plan = pi[0];
            u.planInterval = pi[1];
            u.planUntil = ends + DAY_MS; // a day's grace for the renewal to arrive
            u.planCancelling = false;
            refreshPlan(u);
        } else if (type.equals("subscription.canceled") || type.equals("subscription.ended")) {
            String id = data.path("id").asText("");
            for (User x : d.users.values()) if (!id.isEmpty()) stopped(x, id);
        } else {
            return "";
        }
        d.meta.put(eventKey, System.currentTimeMillis());
        long cutoff = System.currentTimeMillis() - 60 * DAY_MS;
        d.meta.entrySet().removeIf(en -> en.getKey().startsWith("safepay:") && en.getValue() < cutoff);
        persist();
        return replaced;
    }

    /** "pro_month" etc. for a Safepay plan id, or null. */
    private String safepayProduct(String planId) {
        for (Map.Entry<String, String> p : d.payPlans.entrySet()) {
            if (p.getValue().equals(planId)) return p.getKey().split(":")[1];
        }
        return null;
    }

    private static long time(String iso) {
        try {
            return Instant.parse(iso).toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    // ---------- ID checks (Didit) ----------

    /** Uses one paid attempt; returns the vendor reference to give Didit. */
    public synchronized String reserveIdCheck(String name) {
        User u = real(name);
        if (u.idVerified) throw new ApiException("You're already verified.");
        if (u.idCredits < 1) throw new ApiException("Buy an ID check first ($1.99).");
        u.idCredits--;
        u.idStatus = "Starting";
        persist();
        return u.name;
    }

    /** Gives the attempt back when Didit couldn't start a session. */
    public synchronized void refundIdCheck(String name) {
        User u = d.users.get(name);
        if (u == null) return;
        u.idCredits++;
        u.idStatus = "";
        persist();
    }

    public synchronized void idSessionStarted(String name, String sessionId) {
        User u = d.users.get(name);
        if (u == null) return;
        u.idSession = sessionId;
        u.idStatus = "In Progress";
        persist();
    }

    public synchronized String idSession(String name) {
        return real(name).idSession;
    }

    /** Applies a result from Didit (webhook or status check). */
    public synchronized void idResult(String name, String sessionId, String status) {
        User u = d.users.get(name);
        if (u == null || status == null || !sessionId.equals(u.idSession)) return;
        u.idStatus = status;
        if (status.equals("Approved") && !u.idVerified) {
            u.idVerified = true;
            u.idVerifiedAt = System.currentTimeMillis();
            notifyAlways(u, "You're verified on clipup", "Your ID check passed. The ✅ Verified badge now shows on your profile.");
        }
        persist();
    }

    // ---------- building the page's view ----------

    private ObjectNode view(User me) {
        long now = System.currentTimeMillis();
        ObjectNode v = om.createObjectNode();
        v.put("signedIn", true);
        String plan = me.activePlan(now);
        boolean stats = !plan.equals("free");

        ObjectNode m = v.putObject("me");
        m.put("name", me.name);
        m.put("photo", photoUrl(me.photo));
        m.put("email", me.email);
        m.put("emailVerified", me.emailVerified);
        m.put("emailOffers", me.emailOffers);
        m.put("pushKey", pusher.publicKey());
        m.put("google", !me.googleSub.isEmpty());
        m.put("hasPassword", !me.pwHash.isEmpty());
        m.put("onboarded", me.onboarded);
        m.put("canRename", !me.onboarded && me.chains.isEmpty());
        m.put("renameAfter", renameAfter(me));
        ObjectNode so = m.putObject("socials");
        me.socials.forEach(so::put);
        ObjectNode inv = m.putObject("invite");
        inv.put("count", me.invites);
        inv.put("first", INVITE_FIRST);
        inv.put("second", INVITE_SECOND);
        inv.put("canClaim", me.invitedBy.isEmpty() && System.currentTimeMillis() - me.joined < 2 * DAY_MS);
        m.put("mailLive", mailer.live());
        ObjectNode loc = m.putObject("loc");
        loc.put("label", me.locLabel);
        if (me.lat != null) loc.put("lat", me.lat);
        if (me.lng != null) loc.put("lng", me.lng);
        ObjectNode pl = m.putObject("plan");
        pl.put("name", plan);
        pl.put("interval", plan.equals("free") ? "" : me.planInterval);
        pl.put("until", plan.equals("free") ? 0 : me.planUntil);
        pl.put("cancelling", me.planCancelling);
        pl.put("limit", User.limitFor(plan));
        pl.put("active", me.activeChains());
        pl.put("boosts", (plan.equals("max") ? me.boostCredits : 0) + me.bonusBoosts);
        pl.put("bonus", me.bonusBoosts);
        pl.put("manage", !me.paddleSubscription.isEmpty());
        pl.put("cancel", !me.safepaySubscription.isEmpty());
        pl.put("waiting", !me.payRefs.isEmpty());
        ObjectNode id = m.putObject("id");
        id.put("verified", me.idVerified);
        id.put("credits", me.idCredits);
        id.put("status", me.idStatus);
        ArrayNode chains = m.putArray("chains");
        List<Chain> mine = new ArrayList<>(me.chains);
        mine.sort(Comparator.comparing((Chain c) -> !c.active()).thenComparingLong(c -> c.created));
        for (Chain c : mine) {
            ObjectNode j = chains.addObject();
            j.put("id", c.id);
            ArrayNode items = j.putArray("items");
            for (Item it : c.items) items.add(item(it));
            j.put("goal", c.goal);
            j.put("want", c.want);
            j.put("listed", c.listed);
            if (c.done != null) j.put("done", c.done); else j.putNull("done");
            j.put("curIdx", c.curIdx());
            j.put("active", c.active());
            j.put("hidden", c.hidden);
            j.put("hiddenReason", c.hiddenReason);
            j.put("appealed", c.appealed);
            j.put("appealDecided", c.appealDecided);
            j.put("boosted", c.boostUntil > now);
            if (stats) {
                j.put("views", c.viewers.size());
                j.put("offers", c.offersReceived);
            }
        }

        ObjectNode sv = v.putObject("services");
        sv.put("google", services.googleClientId());
        sv.put("paid", paid);
        boolean sp = safepayFor(me);
        sv.put("ids", services.ids() || (sp && services.didit()));
        if (sp) sv.putObject("safepay").put("test", safepay.sandbox());
        if (services.paddle() != null) sv.set("paddle", services.paddle());
        if (!plan.equals("max") && !services.adsClient().isEmpty()) {
            sv.putObject("ads").put("client", services.adsClient()).put("slot", services.adsSlot());
        }

        Set<String> people = new LinkedHashSet<>();
        people.add(me.name);

        record Live(User u, Chain c) {}
        List<Live> live = new ArrayList<>();
        for (User u : d.users.values()) {
            if (u == me || u.banned || me.hidden.contains(u.name)) continue;
            for (Chain c : u.chains) if (c.live()) live.add(new Live(u, c));
        }
        live.sort(Comparator.comparing((Live l) -> l.c().boostUntil <= now).thenComparing(l -> -l.c().created));
        ArrayNode ts = v.putArray("traders");
        for (Live l : live) {
            ObjectNode t = item(l.c().cur());
            ts.add(t);
            t.put("u", l.u().name);
            t.put("chain", l.c().id);
            t.put("want", l.c().want.isEmpty() ? "Open to offers" : l.c().want);
            t.put("steps", l.c().curIdx());
            t.put("boosted", l.c().boostUntil > now);
            t.put("created", l.c().created);
            ArrayNode ph = t.putArray("history");
            for (int i = 0; i <= l.c().curIdx(); i++) ph.add(photoUrl(l.c().items.get(i).photo));
            people.add(l.u().name);
        }

        List<Offer> offers = new ArrayList<>();
        for (Offer o : d.offers) {
            if (o.involves(me.name) && !o.hiddenFor.contains(me.name)) offers.add(o);
        }
        offers.sort(Comparator.comparingLong((Offer o) -> o.created).reversed());
        ArrayNode os = v.putArray("offers");
        for (Offer o : offers) {
            boolean out = o.from.equals(me.name);
            Item my = out ? o.fromItem : o.toItem, their = out ? o.toItem : o.fromItem;
            ObjectNode j = os.addObject();
            j.put("id", o.id);
            j.put("dir", out ? "out" : "in");
            j.put("who", o.other(me.name));
            j.put("myChain", out ? o.fromChain : o.toChain);
            j.put("theirChain", out ? o.toChain : o.fromChain);
            j.put("theirItem", their.item);
            j.put("theirPhoto", photoUrl(their.photo));
            j.put("myItem", my.item);
            j.put("myPhoto", photoUrl(my.photo));
            j.put("myRestricted", my.restricted);
            j.put("msg", o.msg);
            j.put("status", o.status);
            j.put("myDone", out ? o.fromDone : o.toDone);
            j.put("theirDone", out ? o.toDone : o.fromDone);
            j.put("canReview", "done".equals(o.status) && !(out ? o.fromReviewed : o.toReviewed)
                && d.users.containsKey(o.other(me.name)));
            if (o.meet != null) {
                ObjectNode mt = j.putObject("meet");
                mt.put("place", o.meet.place);
                mt.put("when", o.meet.when);
                mt.put("status", o.meet.status);
                mt.put("mine", o.meet.by.equals(me.name));
            }
            ArrayNode chat = j.putArray("chat");
            for (ChatMsg c : o.chat) {
                ObjectNode cm = chat.addObject();
                cm.put("f", c.f.equals(me.name) ? "me" : "them");
                cm.put("x", c.x);
            }
            people.add(o.other(me.name));
        }

        ObjectNode ps = v.putObject("profiles");
        for (String n : people) {
            User u = d.users.get(n);
            if (u != null) ps.set(n, profile(u, me));
        }
        return v;
    }

    private ObjectNode item(Item it) {
        ObjectNode j = om.createObjectNode();
        j.put("item", it.item);
        j.put("who", it.who);
        j.put("link", it.link);
        j.put("cat", it.cat);
        j.put("desc", it.desc);
        j.put("photo", photoUrl(it.photo));
        ArrayNode ps = j.putArray("photos");
        for (String id : it.photos()) ps.add(photoUrl(id));
        j.put("restricted", it.restricted);
        return j;
    }

    private static String photoUrl(String id) {
        return id == null || id.isEmpty() ? "" : "/photos/" + id;
    }

    private ObjectNode profile(User u, User viewer) {
        long now = System.currentTimeMillis();
        ObjectNode p = om.createObjectNode();
        p.put("n", u.name);
        p.put("photo", photoUrl(u.photo));
        p.put("me", u == viewer);
        p.put("m", (int) ((now - u.joined) / MONTH_MS));
        p.put("days", (int) ((now - u.joined) / DAY_MS));
        double sum = 0;
        for (Review r : u.reviews) sum += r.s;
        p.put("t", u.trades());
        p.put("c", u.cancelled);
        p.put("r", u.reviews.isEmpty() ? 0 : Math.round(sum / u.reviews.size() * 10) / 10.0);
        p.put("rc", u.reviews.size());
        p.put("v", u.idVerified);
        String plan = u.activePlan(now);
        if (!plan.equals("free")) p.put("plan", plan);
        ArrayNode rv = p.putArray("rv");
        for (int i = 0; i < Math.min(10, u.reviews.size()); i++) {
            Review r = u.reviews.get(i);
            ArrayNode row = rv.addArray();
            row.add(r.u);
            row.add(r.c);
            row.add(r.s);
        }
        ArrayNode items = p.putArray("items");
        for (Chain c : u.chains) {
            if (c.live() || (u == viewer && c.active())) items.addObject().put("item", c.cur().item).put("photo", photoUrl(c.cur().photo));
        }
        ObjectNode so = p.putObject("socials");
        u.socials.forEach(so::put);
        p.put("place", u.locLabel);
        if (u != viewer && u.lat != null && viewer.lat != null) {
            p.put("km", Math.round(haversine(viewer.lat, viewer.lng, u.lat, u.lng) * 10) / 10.0);
            p.put("dir", bearing(viewer.lat, viewer.lng, u.lat, u.lng));
        }
        return p;
    }

    private static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371, dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static String bearing(double lat1, double lon1, double lat2, double lon2) {
        double y = Math.sin(Math.toRadians(lon2 - lon1)) * Math.cos(Math.toRadians(lat2));
        double x = Math.cos(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2))
            - Math.sin(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.cos(Math.toRadians(lon2 - lon1));
        double deg = (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return dirs[(int) Math.round(deg / 45) % 8];
    }

    // ---------- reading input safely ----------

    private static String str(JsonNode b, String key, int max) {
        String s = b == null ? "" : b.path(key).asText("").trim();
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static Double num(JsonNode b, String key) {
        JsonNode n = b.path(key);
        return n.isNumber() ? n.asDouble() : null;
    }

    private static String cat(String c) {
        return CATS.contains(c) ? c : "Other";
    }

    private String storePhoto(String dataUrl) {
        Photos.Decoded p = Photos.decode(dataUrl);
        String id = Photos.newId();
        try {
            db.putPhoto(id, p.mime(), p.data());
        } catch (RuntimeException e) {
            log.error("Saving a photo failed", e);
            throw new ApiException(500, "The photo couldn't be saved. Please try again.");
        }
        return id;
    }

    /** Reads a new item from the page. Every item needs a name and a photo. */
    private Item readItem(JsonNode b, String extraText, boolean needPhoto) {
        Item it = new Item();
        it.item = str(b, "item", 60);
        if (it.item.isEmpty()) throw new ApiException("Give your item a name.");
        it.cat = cat(str(b, "cat", 40));
        it.desc = str(b, "desc", 300);
        it.who = str(b, "who", 40);
        String link = str(b, "link", 300);
        it.link = link.matches("(?i)^https?://\\S+$") ? link : "";
        it.restricted = ContentRules.check(it.item + " " + extraText + " " + it.desc, b.path("restrictedOk").asBoolean(false));
        List<String> sent = photoList(b);
        if (sent.isEmpty() && needPhoto) throw new ApiException("Add a photo of your item. Traders want to see what they'd get.");
        if (sent.size() > MAX_PHOTOS) throw new ApiException("You can add up to " + MAX_PHOTOS + " photos.");
        for (int i = 0; i < sent.size(); i++) {
            String id = storePhoto(sent.get(i));
            if (i == 0) it.photo = id; else it.more.add(id);
        }
        return it;
    }

    /** Most photos one item can have. */
    static final int MAX_PHOTOS = 5;

    /** The photos the page sent: a "photos" list, or the older single "photo". Empty entries are skipped. */
    private static List<String> photoList(JsonNode b) {
        List<String> out = new ArrayList<>();
        if (b.has("photos") && b.get("photos").isArray()) {
            for (JsonNode n : b.get("photos")) {
                String s = n.asText("");
                if (!s.isEmpty()) out.add(s);
            }
        } else {
            String s = b.path("photo").asText("");
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    /** For tests: the stored data. */
    Data data() {
        return d;
    }

    /** For tests: a member's chain ids. */
    synchronized List<String> chainIds(String name) {
        List<String> out = new ArrayList<>();
        for (Chain c : user(name).chains) out.add(c.id);
        return out;
    }

    /** For tests and the summary: site-wide counters. */
    synchronized Map<String, Long> meta() {
        return new LinkedHashMap<>(d.meta);
    }
}
