package services;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.inject.Inject;
import javax.inject.Singleton;
import models.ChatMsg;
import models.Data;
import models.Item;
import models.Meet;
import models.Offer;
import models.Report;
import models.Review;
import models.Token;
import models.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * All of ClipUp's rules. Data is kept in memory for speed and every change is saved to the
 * database straight away (see {@link #persist()}). Every public method is synchronized, so
 * two people acting at once can't corrupt anything.
 *
 * This design suits a site with up to a few thousand members. Beyond that, move the rules
 * to SQL queries instead of loading everything into memory.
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
    private static final int MIN_PASSWORD = 8;

    /** Something a signed-in user does. "extra" can carry values back to the page. */
    public interface Action {
        void run(User me, JsonNode body, ObjectNode extra);
    }

    /** Who a browser session belongs to. */
    public record Login(String name, int version) {}

    private final ObjectMapper om = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private final DocStore db;
    private final Mailer mailer;
    private final Set<String> configAdmins;
    private final Data d = new Data();
    /** What each record looked like when last saved, so only changed records are written. */
    private final Map<String, String> saved = new HashMap<>();
    /** Failed sign-ins per name, to slow down password guessing. */
    private final Map<String, long[]> failures = new HashMap<>();
    /** The site's address for links in emails, set for each request. */
    private String base = "";

    @Inject
    public Store(Config config, JdbcDocStore db, Mailer mailer) {
        this(config, (DocStore) db, mailer);
    }

    public Store(Config config, DocStore db, Mailer mailer) {
        this.db = db;
        this.mailer = mailer;
        String admins = config.hasPath("clipup.admins") ? config.getString("clipup.admins") : "";
        this.configAdmins = new HashSet<>();
        for (String a : admins.split(",")) if (!a.isBlank()) configAdmins.add(a.trim().toLowerCase(Locale.ROOT));
        load();
    }

    // ---------- loading and saving ----------

    private void load() {
        try {
            for (Map.Entry<String, String> e : db.loadAll("user").entrySet()) {
                d.users.put(e.getKey(), om.readValue(e.getValue(), User.class));
                saved.put("user/" + e.getKey(), e.getValue());
            }
            for (Map.Entry<String, String> e : db.loadAll("offer").entrySet()) {
                d.offers.add(om.readValue(e.getValue(), Offer.class));
                saved.put("offer/" + e.getKey(), e.getValue());
            }
            d.offers.sort(Comparator.comparingLong(o -> o.created));
            for (Map.Entry<String, String> e : db.loadAll("report").entrySet()) {
                d.reports.add(om.readValue(e.getValue(), Report.class));
                saved.put("report/" + e.getKey(), e.getValue());
            }
            d.reports.sort(Comparator.comparingLong(r -> r.at));
            for (Map.Entry<String, String> e : db.loadAll("token").entrySet()) {
                d.tokens.put(e.getKey(), om.readValue(e.getValue(), Token.class));
                saved.put("token/" + e.getKey(), e.getValue());
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("A saved record could not be read", e);
        }
        log.info("ClipUp loaded {} members and {} offers", d.users.size(), d.offers.size());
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

    // ---------- accounts ----------

    public synchronized Login signup(JsonNode b, String baseUrl) {
        base = mailer.baseUrl(baseUrl);
        String name = str(b, "name", 40).toLowerCase(Locale.ROOT);
        String email = str(b, "email", 120).toLowerCase(Locale.ROOT);
        String pw = b.path("password").asText("");
        if (!NAME.matcher(name).matches()) {
            throw new ApiException("Pick a username of 3 to 20 letters, numbers, dots or underscores.");
        }
        if (!EMAIL.matcher(email).matches()) throw new ApiException("Enter a valid email address.");
        if (pw.length() < MIN_PASSWORD) throw new ApiException("Use a password of at least " + MIN_PASSWORD + " characters.");
        if (d.users.containsKey(name) || name.equals("you")) throw new ApiException("That username is taken. Try another.");
        if (byEmail(email) != null) throw new ApiException("There is already an account with that email. Try signing in.");
        User u = new User();
        u.name = name;
        u.email = email;
        u.salt = Passwords.newSalt();
        u.pwHash = Passwords.hash(pw, u.salt);
        u.joined = System.currentTimeMillis();
        if (d.users.isEmpty()) u.role = "admin"; // the first member runs the site
        d.users.put(name, u);
        sendVerify(u);
        persist();
        return new Login(name, u.sessionVersion);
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
            throw new ApiException("That username and password don't match.");
        }
        failures.remove(key);
        if (u.banned) throw new ApiException(403, "This account has been suspended. Contact the site admin.");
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
        persist();
    }

    public synchronized void verifyEmail(JsonNode b) {
        Token t = useToken(str(b, "token", 100), "verify");
        User u = d.users.get(t.user);
        if (u == null || !u.email.equals(t.email)) throw new ApiException("That link is no longer valid.");
        u.emailVerified = true;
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
                + "\n\nA confirmed email shows a ✅ on your profile, so traders know you're real.\n\nclipup");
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

    private boolean isAdmin(User u) {
        return "admin".equals(u.role) || configAdmins.contains(u.name);
    }

    // ---------- the page's view of everything ----------

    public synchronized ObjectNode state(String name) {
        return view(real(name));
    }

    /** Runs an action for the signed-in user, saves, and returns the new view. */
    public synchronized ObjectNode act(String name, String baseUrl, JsonNode body, Action a) {
        base = mailer.baseUrl(baseUrl);
        User me = real(name);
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
            case "start": return this::startChain;
            case "add": return this::addItem;
            case "edit": return this::editItem;
            case "want": return this::setWant;
            case "pause": return (me, b, x) -> pause(me);
            case "resume": return (me, b, x) -> resume(me);
            case "keep": return this::keep;
            case "delete": return (me, b, x) -> deleteListing(me);
            case "offer": return this::newOffer;
            case "report": return this::report;
            case "resendVerify": return (me, b, x) -> resendVerify(me);
            case "email": return this::changeEmail;
            case "password": return this::changePassword;
            case "settings": return this::settings;
            case "deleteAccount": return this::deleteAccount;
            default: throw new ApiException(404, "Unknown action");
        }
    }

    public Action offerAction(String id, String action) {
        return (me, b, x) -> offerStep(me, id, action, b);
    }

    public Action adminAction(String action) {
        return (me, b, x) -> {
            if (!isAdmin(me)) throw new ApiException(403, "Only admins can do that.");
            admin(me, action, b, x);
        };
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
        checkPassword(me, b);
        String pw = b.path("newPassword").asText("");
        if (pw.length() < MIN_PASSWORD) throw new ApiException("Use a password of at least " + MIN_PASSWORD + " characters.");
        setPassword(me, pw);
        x.put("sessionVersion", me.sessionVersion);
    }

    private void settings(User me, JsonNode b, ObjectNode x) {
        if (b.has("emailOffers")) me.emailOffers = b.path("emailOffers").asBoolean(true);
    }

    private void deleteAccount(User me, JsonNode b, ObjectNode x) {
        checkPassword(me, b);
        if (isAdmin(me) && d.users.values().stream().filter(this::isAdmin).count() == 1 && d.users.size() > 1) {
            throw new ApiException("You're the only admin. Make someone else admin before deleting your account.");
        }
        closeOffersOf(me, null);
        d.tokens.values().removeIf(t -> t.user.equals(me.name));
        d.users.remove(me.name);
    }

    private void checkPassword(User me, JsonNode b) {
        if (!Passwords.matches(b.path("password").asText(""), me.salt, me.pwHash)) {
            throw new ApiException("Your current password isn't right.");
        }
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

    // ---------- my chain ----------

    private void startChain(User me, JsonNode b, ObjectNode x) {
        if (!me.chain.isEmpty()) throw new ApiException("You already have a chain.");
        String goal = str(b, "goal", 60);
        Item it = readItem(b, goal, true);
        me.chain.add(it);
        me.goal = goal;
        me.want = "";
        me.listed = true;
        me.done = null;
        String loc = str(b, "loc", 60);
        if (!loc.isEmpty() && !loc.equals(me.locLabel)) {
            me.locLabel = loc;
            me.lat = null;
            me.lng = null;
        }
    }

    private void addItem(User me, JsonNode b, ObjectNode x) {
        Item it = readItem(b, "", true);
        closeOffersOf(me, "closed");
        if (me.done != null || me.chain.isEmpty()) {
            me.past += Math.max(me.chain.size() - 1, 0);
            me.chain = new ArrayList<>();
            me.chain.add(it);
            me.goal = "";
            me.want = "";
        } else {
            me.chain.add(it);
        }
        me.done = null;
        me.listed = true;
    }

    private void editItem(User me, JsonNode b, ObjectNode x) {
        Item cu = me.cur();
        if (cu == null) throw new ApiException("Start your chain first.");
        String desc = str(b, "desc", 300);
        String want = b.has("want") ? str(b, "want", 60) : me.want;
        boolean restricted = ContentRules.check(cu.item + " " + desc + " " + want, b.path("restrictedOk").asBoolean(false));
        String newPhoto = b.path("photo").asText("");
        if (!newPhoto.isEmpty() && !newPhoto.startsWith("/photos/")) cu.photo = storePhoto(newPhoto);
        cu.cat = cat(str(b, "cat", 40));
        cu.desc = desc;
        cu.restricted = restricted;
        me.want = want;
    }

    private void setWant(User me, JsonNode b, ObjectNode x) {
        String v = str(b, "want", 60);
        String bad = ContentRules.banned(v);
        if (bad != null) throw new ApiException(bad);
        me.want = v;
    }

    private void pause(User me) {
        if (me.chain.isEmpty()) throw new ApiException("Start your chain first.");
        me.listed = false;
        closeOffersOf(me, null);
    }

    private void resume(User me) {
        if (me.done != null) throw new ApiException("Your chain is finished. Add a new item to trade again.");
        me.listed = true;
    }

    private void keep(User me, JsonNode b, ObjectNode x) {
        int k = b.path("index").asInt(-1);
        if (me.done != null || k != me.chain.size() - 1 || k < 0) {
            throw new ApiException("You can only keep the latest item in your chain.");
        }
        me.done = k;
        me.listed = false;
        closeOffersOf(me, null);
    }

    private void deleteListing(User me) {
        if (me.chain.isEmpty()) throw new ApiException("There is no listing to delete.");
        int k = me.curIdx();
        closeOffersOf(me, null);
        if (k > 0) {
            me.chain = new ArrayList<>(me.chain.subList(0, k));
        } else {
            me.chain = new ArrayList<>();
            me.goal = "";
            me.want = "";
        }
        me.done = null;
        me.listed = true;
    }

    /** Closes this user's open offers. status null means declined/withdrawn depending on side. */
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
        if (me.chain.isEmpty()) throw new ApiException("Start your chain first.");
        if (me.done != null) throw new ApiException("Your chain is finished. Add a new item to trade again.");
        if (!me.listed) throw new ApiException("Trading is paused. Tap Resume trading on My chain to make offers.");
        if (!them.canTrade()) throw new ApiException("That item is no longer available.");
        Item mine = me.cur(), theirs = them.cur();
        for (Offer o : d.offers) {
            if (o.active() && o.from.equals(me.name) && o.to.equals(to)
                && o.fromItem.item.equals(mine.item) && o.toItem.item.equals(theirs.item)) {
                throw new ApiException("You already sent " + to + " an offer for this.");
            }
        }
        String msg = str(b, "msg", 200);
        String bad = ContentRules.banned(msg);
        if (bad != null) throw new ApiException(bad);
        Offer o = new Offer();
        o.id = UUID.randomUUID().toString().substring(0, 12);
        o.from = me.name;
        o.to = to;
        o.fromItem = mine.copy();
        o.toItem = theirs.copy();
        o.msg = msg.isEmpty() ? "Fair swap?" : msg;
        o.created = System.currentTimeMillis();
        d.offers.add(o);
        notify(them, me.name + " offered you a trade on clipup",
            me.name + " would like to swap their " + mine.item + " for your " + theirs.item + ".\n\n"
                + "Their message: \"" + o.msg + "\"\n\nSee the offer: " + base + "/#offers");
    }

    private void notify(User to, String subject, String text) {
        if (to.emailVerified && to.emailOffers) {
            mailer.send(to.email, subject, "Hi " + to.name + ",\n\n" + text
                + "\n\nYou get these emails because offer alerts are on. Turn them off on your clipup profile.\n\nclipup");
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
            case "accept":
                need(iAmTo && "pending".equals(o.status), "This offer can't be accepted any more.");
                need(me.canTrade() && me.cur().item.equals(o.toItem.item), "You no longer have that item.");
                need(them.canTrade() && them.cur().item.equals(o.fromItem.item), "They no longer have that item.");
                o.status = "accepted";
                o.acceptedAt = System.currentTimeMillis();
                notify(them, me.name + " accepted your clipup offer",
                    me.name + " accepted your offer: your " + o.fromItem.item + " for their " + o.toItem.item + ".\n\n"
                        + "Agree on a meetup in a busy public place: " + base + "/#offers");
                break;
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
                break;
            }
            case "confirmMeet":
                need(o.meet != null && "proposed".equals(o.meet.status) && !o.meet.by.equals(me.name),
                    "There is no meetup to confirm.");
                o.meet.status = "confirmed";
                o.chat.add(new ChatMsg(me.name, "Works for me. See you there."));
                break;
            case "message": {
                need("accepted".equals(o.status) || "done".equals(o.status), "You can message once the trade is accepted.");
                String t = str(b, "text", 300);
                need(!t.isEmpty(), "Write a message first.");
                o.chat.add(new ChatMsg(me.name, t));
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
        Item ia = a.cur(), ib = b.cur();
        boolean aOk = ia != null && a.done == null && ia.item.equals(o.fromItem.item);
        boolean bOk = ib != null && b.done == null && ib.item.equals(o.toItem.item);
        if (!aOk || !bOk) {
            o.status = "closed";
            throw new ApiException("One of the items changed, so this trade was closed.");
        }
        Item forA = ib.copy();
        Item forB = ia.copy();
        forA.who = b.name;
        forA.link = "";
        forB.who = a.name;
        forB.link = "";
        o.status = "done";
        o.doneAt = System.currentTimeMillis();
        closeOffersOf(a, "closed");
        closeOffersOf(b, "closed");
        moveUp(a, forA);
        moveUp(b, forB);
    }

    private void moveUp(User u, Item got) {
        u.chain.add(got);
        u.want = "";
        u.done = null;
        u.listed = true;
    }

    private static void need(boolean ok, String message) {
        if (!ok) throw new ApiException(message);
    }

    // ---------- reports and admin ----------

    private void report(User me, JsonNode b, ObjectNode x) {
        Report r = new Report();
        r.id = UUID.randomUUID().toString().substring(0, 12);
        r.by = me.name;
        r.u = str(b, "u", 40);
        r.item = str(b, "item", 60);
        r.reason = str(b, "reason", 60);
        r.note = str(b, "note", 300);
        r.at = System.currentTimeMillis();
        user(r.u);
        if (r.u.equals(me.name)) throw new ApiException("You can't report yourself.");
        d.reports.add(r);
        me.hidden.add(r.u);
    }

    private void admin(User me, String action, JsonNode b, ObjectNode x) {
        String target = str(b, "u", 40);
        Report rep = null;
        String rid = str(b, "report", 20);
        for (Report r : d.reports) if (r.id.equals(rid)) rep = r;
        switch (action) {
            case "dismiss":
                need(rep != null, "That report doesn't exist.");
                rep.status = "dismissed";
                rep.handledBy = me.name;
                break;
            case "hideListing": {
                User u = user(target);
                u.listed = false;
                closeOffersOf(u, null);
                markReports(target, "hidden", me);
                break;
            }
            case "ban": {
                User u = user(target);
                need(u != me && !isAdmin(u), "You can't suspend an admin.");
                u.banned = true;
                u.listed = false;
                u.sessionVersion++;
                closeOffersOf(u, null);
                markReports(target, "banned", me);
                break;
            }
            case "unban":
                user(target).banned = false;
                break;
            case "makeAdmin": {
                User u = user(target);
                need(!u.banned, "Unsuspend this member first.");
                u.role = "admin";
                break;
            }
            case "resetPassword": {
                User u = user(target);
                need(u != me, "Use Change password on your own profile.");
                String temp = Passwords.tempPassword();
                setPassword(u, temp);
                x.put("tempPassword", temp);
                break;
            }
            default:
                throw new ApiException(404, "Unknown action");
        }
    }

    private void markReports(String target, String status, User admin) {
        for (Report r : d.reports) {
            if (r.u.equals(target) && r.status.equals("open")) {
                r.status = status;
                r.handledBy = admin.name;
            }
        }
    }

    // ---------- building the page's view ----------

    private ObjectNode view(User me) {
        ObjectNode v = om.createObjectNode();
        v.put("signedIn", true);

        ObjectNode m = v.putObject("me");
        m.put("name", me.name);
        m.put("email", me.email);
        m.put("emailVerified", me.emailVerified);
        m.put("emailOffers", me.emailOffers);
        m.put("admin", isAdmin(me));
        m.put("mailLive", mailer.live());
        ObjectNode loc = m.putObject("loc");
        loc.put("label", me.locLabel);
        if (me.lat != null) loc.put("lat", me.lat);
        if (me.lng != null) loc.put("lng", me.lng);
        ArrayNode chain = m.putArray("chain");
        for (Item it : me.chain) chain.add(item(it));
        m.put("goal", me.goal);
        m.put("want", me.want);
        m.put("listed", me.listed);
        if (me.done != null) m.put("done", me.done); else m.putNull("done");
        m.put("curIdx", me.curIdx());

        Set<String> people = new LinkedHashSet<>();
        people.add(me.name);

        ArrayNode ts = v.putArray("traders");
        for (User u : d.users.values()) {
            if (u == me || !u.canTrade() || me.hidden.contains(u.name)) continue;
            ObjectNode t = item(u.cur());
            ts.add(t);
            t.put("u", u.name);
            t.put("want", u.want.isEmpty() ? "Open to offers" : u.want);
            t.put("steps", u.curIdx());
            ArrayNode ph = t.putArray("chain");
            for (int i = 0; i <= u.curIdx(); i++) ph.add(photoUrl(u.chain.get(i).photo));
            people.add(u.name);
        }

        List<Offer> mine = new ArrayList<>();
        for (Offer o : d.offers) {
            if (o.involves(me.name) && !o.hiddenFor.contains(me.name)) mine.add(o);
        }
        mine.sort(Comparator.comparingLong((Offer o) -> o.created).reversed());
        ArrayNode os = v.putArray("offers");
        for (Offer o : mine) {
            boolean out = o.from.equals(me.name);
            Item my = out ? o.fromItem : o.toItem, their = out ? o.toItem : o.fromItem;
            ObjectNode j = os.addObject();
            j.put("id", o.id);
            j.put("dir", out ? "out" : "in");
            j.put("who", o.other(me.name));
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

        if (isAdmin(me)) v.set("admin", adminView());
        return v;
    }

    private ObjectNode adminView() {
        ObjectNode a = om.createObjectNode();
        ArrayNode reps = a.putArray("reports");
        List<Report> rs = new ArrayList<>(d.reports);
        rs.sort(Comparator.comparingLong((Report r) -> r.at).reversed());
        int shown = 0;
        for (Report r : rs) {
            if (!r.status.equals("open") && shown >= 20) continue;
            ObjectNode j = om.valueToTree(r);
            User u = d.users.get(r.u);
            j.put("count", (int) d.reports.stream().filter(z -> z.u.equals(r.u)).count());
            j.put("banned", u != null && u.banned);
            j.put("exists", u != null);
            if (u != null && u.cur() != null) j.put("photo", photoUrl(u.cur().photo));
            reps.add(j);
            if (!r.status.equals("open")) shown++;
        }
        ArrayNode us = a.putArray("users");
        List<User> all = new ArrayList<>(d.users.values());
        all.sort(Comparator.comparingLong((User u) -> u.joined).reversed());
        for (User u : all.subList(0, Math.min(300, all.size()))) {
            ObjectNode j = us.addObject();
            j.put("name", u.name);
            j.put("email", u.email);
            j.put("verified", u.emailVerified);
            j.put("joined", u.joined);
            j.put("trades", u.trades());
            j.put("listed", u.canTrade());
            j.put("banned", u.banned);
            j.put("admin", isAdmin(u));
            j.put("reports", (int) d.reports.stream().filter(z -> z.u.equals(u.name)).count());
        }
        a.put("members", d.users.size());
        a.put("listings", d.users.values().stream().filter(User::canTrade).count());
        a.put("doneTrades", d.offers.stream().filter(o -> "done".equals(o.status)).count());
        a.put("mailLive", mailer.live());
        if (!mailer.live()) {
            ArrayNode ob = a.putArray("outbox");
            for (Mailer.Mail mail : mailer.recent()) {
                ob.addObject().put("to", mail.to()).put("subject", mail.subject()).put("text", mail.text()).put("at", mail.at());
            }
        }
        return a;
    }

    private ObjectNode item(Item it) {
        ObjectNode j = om.createObjectNode();
        j.put("item", it.item);
        j.put("who", it.who);
        j.put("link", it.link);
        j.put("cat", it.cat);
        j.put("desc", it.desc);
        j.put("photo", photoUrl(it.photo));
        j.put("restricted", it.restricted);
        return j;
    }

    private static String photoUrl(String id) {
        return id == null || id.isEmpty() ? "" : "/photos/" + id;
    }

    private ObjectNode profile(User u, User viewer) {
        ObjectNode p = om.createObjectNode();
        p.put("n", u.name);
        p.put("me", u == viewer);
        p.put("m", (int) ((System.currentTimeMillis() - u.joined) / MONTH_MS));
        double sum = 0;
        for (Review r : u.reviews) sum += r.s;
        double rating = u.reviews.isEmpty() ? 0 : sum / u.reviews.size();
        p.put("t", u.trades());
        p.put("c", u.cancelled);
        p.put("r", Math.round(rating * 10) / 10.0);
        p.put("rc", u.reviews.size());
        p.put("v", u.emailVerified);
        ArrayNode rv = p.putArray("rv");
        for (int i = 0; i < Math.min(5, u.reviews.size()); i++) {
            Review r = u.reviews.get(i);
            ArrayNode row = rv.addArray();
            row.add(r.u);
            row.add(r.c);
            row.add(r.s);
        }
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
        String photo = b.path("photo").asText("");
        if (photo.isEmpty() && needPhoto) throw new ApiException("Add a photo of your item. Traders want to see what they'd get.");
        if (!photo.isEmpty()) it.photo = storePhoto(photo);
        return it;
    }

    /** For tests: names of all members. */
    synchronized List<String> memberNames() {
        return new ArrayList<>(Arrays.asList(d.users.keySet().toArray(new String[0])));
    }
}
