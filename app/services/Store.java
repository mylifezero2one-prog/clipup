package services;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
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
import models.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * All of ClipUp's data and rules. Data lives in memory and is written to a JSON file
 * after every change, so it survives restarts. Every public method is synchronized,
 * so two people acting at once can't corrupt anything.
 */
@Singleton
public class Store {
    private static final Logger log = LoggerFactory.getLogger(Store.class);

    public static final List<String> CATS = List.of("Tech", "Home", "Fun", "Outdoors", "Fashion", "Books", "Music",
        "Sports", "Toys & games", "Art & crafts", "Vehicles", "Tools", "Food & drink", "Experiences & services", "Other");
    private static final java.util.Map<String, String> CAT_ICON = java.util.Map.ofEntries(
        java.util.Map.entry("Tech", "📱"), java.util.Map.entry("Home", "🏠"), java.util.Map.entry("Fun", "🎉"),
        java.util.Map.entry("Outdoors", "⛺"), java.util.Map.entry("Fashion", "👕"), java.util.Map.entry("Books", "📚"),
        java.util.Map.entry("Music", "🎵"), java.util.Map.entry("Sports", "🏏"), java.util.Map.entry("Toys & games", "🧸"),
        java.util.Map.entry("Art & crafts", "🎨"), java.util.Map.entry("Vehicles", "🚲"), java.util.Map.entry("Tools", "🔧"),
        java.util.Map.entry("Food & drink", "🍱"), java.util.Map.entry("Experiences & services", "🎟️"),
        java.util.Map.entry("Other", "📦"));

    /** The icon used when the user doesn't pick one: a paper clip for paper clips, otherwise the category's icon. */
    static String autoIcon(String name, String cat) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.contains("paper clip") || n.contains("paperclip")) return "📎";
        return CAT_ICON.getOrDefault(cat, "📦");
    }

    private static final Pattern NAME = Pattern.compile("[a-z0-9._]{3,20}");
    private static final long MONTH_MS = 2_592_000_000L;

    /** Something a signed-in user does. "extra" can carry values back to the page. */
    public interface Action {
        void run(User me, JsonNode body, ObjectNode extra);
    }

    private final ObjectMapper om = new ObjectMapper()
        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
        .setSerializationInclusion(JsonInclude.Include.NON_NULL);
    private final Path file;
    private Data d;

    @Inject
    public Store(Config config) {
        String path = config.hasPath("clipup.dataFile") ? config.getString("clipup.dataFile") : "data/clipup.json";
        this.file = Paths.get(path).toAbsolutePath();
        load();
        Bots.seed(d);
        save();
        log.info("ClipUp data file: {}", file);
    }

    // ---------- saving ----------

    private void load() {
        try {
            if (Files.exists(file)) d = om.readValue(file.toFile(), Data.class);
        } catch (IOException e) {
            log.error("Could not read {}. Keeping a copy and starting fresh.", file, e);
            try {
                Files.copy(file, file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis()));
            } catch (IOException ignored) {
            }
        }
        if (d == null) d = new Data();
    }

    private void save() {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            om.writeValue(tmp.toFile(), d);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicNotSupported) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("Could not save ClipUp data", e);
        }
    }

    // ---------- accounts ----------

    public synchronized String signup(JsonNode b) {
        String name = str(b, "name", 40).toLowerCase();
        String pw = b.path("password").asText("");
        if (!NAME.matcher(name).matches()) {
            throw new ApiException("Pick a name of 3 to 20 letters, numbers, dots or underscores.");
        }
        if (pw.length() < 6) throw new ApiException("Use a password of at least 6 characters.");
        if (d.users.containsKey(name) || name.equals("you")) throw new ApiException("That name is taken. Try another.");
        User u = new User();
        u.name = name;
        u.salt = Passwords.newSalt();
        u.pwHash = Passwords.hash(pw, u.salt);
        u.joined = System.currentTimeMillis();
        d.users.put(name, u);
        save();
        return name;
    }

    public synchronized String login(JsonNode b) {
        String name = str(b, "name", 40).toLowerCase();
        String pw = b.path("password").asText("");
        User u = d.users.get(name);
        if (u == null || u.bot || !Passwords.matches(pw, u.salt, u.pwHash)) {
            throw new ApiException("That name and password don't match.");
        }
        return name;
    }

    /** True when the session's user still exists. */
    public synchronized boolean exists(String name) {
        User u = d.users.get(name);
        return u != null && !u.bot;
    }

    // ---------- the page's view of everything ----------

    public synchronized ObjectNode state(String name) {
        User me = real(name);
        if (botTick(me)) save();
        return view(me);
    }

    /** Runs an action for the signed-in user, saves, and returns the new view. */
    public synchronized ObjectNode act(String name, JsonNode body, Action a) {
        User me = real(name);
        ObjectNode extra = om.createObjectNode();
        a.run(me, body == null ? om.createObjectNode() : body, extra);
        botTick(me);
        save();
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
            case "verifySend": return this::verifySend;
            case "verifyCheck": return this::verifyCheck;
            default: throw new ApiException(404, "Unknown action");
        }
    }

    public Action offerAction(String id, String action) {
        return (me, b, x) -> offerStep(me, id, action, b);
    }

    private User real(String name) {
        User u = name == null ? null : d.users.get(name);
        if (u == null || u.bot) throw new ApiException(401, "Please sign in.");
        return u;
    }

    private User user(String name) {
        User u = d.users.get(name);
        if (u == null) throw new ApiException("That trader doesn't exist.");
        return u;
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
        Item it = readItem(b);
        if (it.item.isEmpty()) throw new ApiException("Add your starting item.");
        String goal = str(b, "goal", 60);
        it.restricted = ContentRules.check(it.item + " " + goal + " " + it.desc, b.path("restrictedOk").asBoolean(false));
        it.who = "";
        it.link = "";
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
        if (!me.seeded && me.seedAt == null) me.seedAt = System.currentTimeMillis() + 3500;
    }

    private void addItem(User me, JsonNode b, ObjectNode x) {
        Item it = readItem(b);
        if (it.item.isEmpty()) throw new ApiException("Add the item you got.");
        it.restricted = ContentRules.check(it.item + " " + it.desc, b.path("restrictedOk").asBoolean(false));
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
        cu.cat = cat(str(b, "cat", 40));
        if (cu.autoE) cu.e = autoIcon(cu.item, cu.cat);
        cu.desc = desc;
        if (b.has("photo")) cu.photo = photo(b);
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
        o.fromItem = mine.snapshot();
        o.toItem = theirs.snapshot();
        o.msg = msg.isEmpty() ? "Fair swap?" : msg;
        o.created = System.currentTimeMillis();
        d.offers.add(o);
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
        User them = user(o.other(me.name));
        switch (action) {
            case "accept":
                need(iAmTo && "pending".equals(o.status), "This offer can't be accepted any more.");
                need(me.canTrade() && me.cur().item.equals(o.toItem.item), "You no longer have that item.");
                o.status = "accepted";
                o.acceptedAt = System.currentTimeMillis();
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
                String t = str(b, "text", 200);
                need(!t.isEmpty(), "Write a message first.");
                o.chat.add(new ChatMsg(me.name, t));
                break;
            }
            case "complete":
                need("accepted".equals(o.status), "Only an accepted trade can be completed.");
                if (iAmTo) o.toDone = true; else o.fromDone = true;
                if (them.bot) {
                    if (iAmTo) o.fromDone = true; else o.toDone = true;
                }
                if (o.fromDone && o.toDone) finish(o);
                break;
            case "review": {
                need("done".equals(o.status), "You can rate a trade once it is done.");
                boolean reviewed = iAmTo ? o.toReviewed : o.fromReviewed;
                need(!reviewed, "You already rated this trade.");
                int s = Math.max(1, Math.min(5, b.path("stars").asInt(5)));
                them.reviews.add(0, new Review(me.name, str(b, "comment", 120), s));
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
        boolean aOk = a.bot || (ia != null && a.done == null && ia.item.equals(o.fromItem.item));
        boolean bOk = b.bot || (ib != null && b.done == null && ib.item.equals(o.toItem.item));
        if (!aOk || !bOk) {
            o.status = "closed";
            throw new ApiException("One of the items changed, so this trade was closed.");
        }
        Item forA = (ib != null ? ib : o.toItem).copy();
        Item forB = (ia != null ? ia : o.fromItem).copy();
        forA.who = b.name;
        forA.link = "";
        forB.who = a.name;
        forB.link = "";
        o.status = "done";
        o.doneAt = System.currentTimeMillis();
        if (!a.bot) closeOffersOf(a, "closed");
        if (!b.bot) closeOffersOf(b, "closed");
        if (!a.bot) moveUp(a, forA);
        if (!b.bot) moveUp(b, forB);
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

    // ---------- reports and verification ----------

    private void report(User me, JsonNode b, ObjectNode x) {
        Report r = new Report();
        r.by = me.name;
        r.u = str(b, "u", 40);
        r.item = str(b, "item", 60);
        r.reason = str(b, "reason", 60);
        r.note = str(b, "note", 300);
        r.at = System.currentTimeMillis();
        user(r.u);
        d.reports.add(r);
        me.hidden.add(r.u);
    }

    private void verifySend(User me, JsonNode b, ObjectNode x) {
        String digits = str(b, "phone", 20).replaceAll("\\D", "");
        if (digits.length() < 7) throw new ApiException("Enter a valid phone number.");
        me.verifyCode = Passwords.code6();
        // Demo: no SMS service is connected, so the code is shown on screen.
        // To send real texts, call an SMS provider here instead of returning the code.
        x.put("demoCode", me.verifyCode);
    }

    private void verifyCheck(User me, JsonNode b, ObjectNode x) {
        String code = str(b, "code", 10);
        if (me.verifyCode == null || !me.verifyCode.equals(code)) throw new ApiException("That code is not right. Try again.");
        me.verified = true;
        me.verifyCode = null;
    }

    // ---------- demo traders' automatic replies ----------

    private boolean botTick(User me) {
        long now = System.currentTimeMillis();
        boolean changed = false;
        if (me.seedAt != null && !me.seeded && now >= me.seedAt) {
            me.seeded = true;
            changed = true;
            if (me.canTrade()) {
                seedOffer(me, "lulu", "Love this, I would swap my plant for it.");
                seedOffer(me, "ravi_r", "Would you trade for my scooter?");
            }
        }
        for (Offer o : d.offers) {
            if (!o.involves(me.name)) continue;
            User them = d.users.get(o.other(me.name));
            if (them == null || !them.bot) continue;
            if ("pending".equals(o.status) && o.from.equals(me.name) && now - o.created > 5000) {
                o.status = "accepted";
                o.acceptedAt = now;
                changed = true;
            }
            if (o.meet != null && "proposed".equals(o.meet.status) && o.meet.by.equals(me.name)
                && "accepted".equals(o.status) && now - o.meet.at > 4000) {
                o.meet.status = "confirmed";
                o.chat.add(new ChatMsg(them.name, "Works for me. See you there."));
                changed = true;
            }
            if (!o.chat.isEmpty() && ("accepted".equals(o.status) || "done".equals(o.status))) {
                ChatMsg last = o.chat.get(o.chat.size() - 1);
                if (last.f.equals(me.name) && now - last.at > 2500) {
                    o.chat.add(new ChatMsg(them.name, Bots.REPLIES[o.chat.size() % Bots.REPLIES.length]));
                    changed = true;
                }
            }
            if ("done".equals(o.status) && now - o.doneAt > 3500) {
                boolean botIsTo = o.to.equals(them.name);
                boolean botReviewed = botIsTo ? o.toReviewed : o.fromReviewed;
                if (!botReviewed) {
                    me.reviews.add(0, new Review(them.name, Bots.REVIEWS[me.reviews.size() % Bots.REVIEWS.length], 5));
                    if (botIsTo) o.toReviewed = true; else o.fromReviewed = true;
                    changed = true;
                }
            }
        }
        return changed;
    }

    private void seedOffer(User me, String botName, String msg) {
        User bot = d.users.get(botName);
        if (bot == null || bot.cur() == null) return;
        Offer o = new Offer();
        o.id = UUID.randomUUID().toString().substring(0, 12);
        o.from = botName;
        o.to = me.name;
        o.fromItem = bot.cur().snapshot();
        o.toItem = me.cur().snapshot();
        o.msg = msg;
        o.created = System.currentTimeMillis();
        d.offers.add(o);
    }

    // ---------- building the page's view ----------

    private ObjectNode view(User me) {
        ObjectNode v = om.createObjectNode();
        v.put("signedIn", true);

        ObjectNode m = v.putObject("me");
        m.put("name", me.name);
        ObjectNode loc = m.putObject("loc");
        loc.put("label", me.locLabel);
        if (me.lat != null) loc.put("lat", me.lat);
        if (me.lng != null) loc.put("lng", me.lng);
        m.set("chain", om.valueToTree(me.chain));
        m.put("goal", me.goal);
        m.put("want", me.want);
        m.put("listed", me.listed);
        if (me.done != null) m.put("done", me.done); else m.putNull("done");
        m.put("curIdx", me.curIdx());
        m.put("verified", me.verified);

        Set<String> people = new LinkedHashSet<>();
        people.add(me.name);

        List<User> traders = new ArrayList<>();
        for (User u : d.users.values()) {
            if (u != me && u.canTrade() && !me.hidden.contains(u.name)) traders.add(u);
        }
        ArrayNode ts = v.putArray("traders");
        for (User u : traders) {
            Item c = u.cur();
            ObjectNode t = ts.addObject();
            t.put("u", u.name);
            t.put("av", u.bot ? u.e : "🙂");
            t.put("e", c.e);
            t.put("item", c.item);
            t.put("want", u.want.isEmpty() ? "Open to offers" : u.want);
            t.put("cat", c.cat);
            t.put("desc", c.desc);
            t.put("photo", c.photo);
            t.put("restricted", c.restricted);
            ArrayNode ch = t.putArray("chain");
            for (int i = 0; i <= u.curIdx(); i++) ch.add(u.chain.get(i).e);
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
            j.put("theirE", their.e);
            j.put("myItem", my.item);
            j.put("myE", my.e);
            j.put("myRestricted", my.restricted);
            j.put("msg", o.msg);
            j.put("status", o.status);
            j.put("myDone", out ? o.fromDone : o.toDone);
            j.put("theirDone", out ? o.toDone : o.fromDone);
            j.put("canReview", "done".equals(o.status) && !(out ? o.fromReviewed : o.toReviewed));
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

    private ObjectNode profile(User u, User viewer) {
        ObjectNode p = om.createObjectNode();
        p.put("n", u.name);
        p.put("av", u.bot ? u.e : "🙂");
        p.put("me", u == viewer);
        p.put("m", u.bot ? u.botMonths : (int) ((System.currentTimeMillis() - u.joined) / MONTH_MS));
        int trades;
        double rating;
        List<Review> all = new ArrayList<>(u.reviews);
        if (u.bot) {
            trades = u.baseTrades + u.reviews.size();
            double sum = u.baseRating * u.baseTrades;
            for (Review r : u.reviews) sum += r.s;
            rating = trades > 0 ? sum / trades : 0;
            all.addAll(u.baseReviews);
        } else {
            trades = u.past + Math.max(u.chain.size() - 1, 0);
            double sum = 0;
            for (Review r : u.reviews) sum += r.s;
            rating = u.reviews.isEmpty() ? 0 : sum / u.reviews.size();
        }
        p.put("t", trades);
        p.put("c", u.cancelled);
        p.put("r", Math.round(rating * 10) / 10.0);
        p.put("rc", all.size());
        p.put("v", u.verified);
        p.put("rt", u.replyTime);
        ArrayNode rv = p.putArray("rv");
        for (int i = 0; i < Math.min(5, all.size()); i++) {
            Review r = all.get(i);
            ArrayNode row = rv.addArray();
            row.add(r.u);
            row.add(r.c);
            row.add(r.s);
        }
        // Where they are, as seen by the viewer
        String vLabel = viewer.locLabel;
        if (u.bot) {
            String[] parts = vLabel.split(",");
            String city = vLabel.isEmpty() ? "" : ", " + parts[parts.length - 1].trim();
            p.put("place", u.area + city);
            if (!vLabel.isEmpty()) {
                p.put("km", u.km);
                p.put("dir", u.dir);
            }
        } else {
            p.put("place", u.locLabel);
            if (u != viewer && u.lat != null && viewer.lat != null) {
                p.put("km", Math.round(haversine(viewer.lat, viewer.lng, u.lat, u.lng) * 10) / 10.0);
                p.put("dir", bearing(viewer.lat, viewer.lng, u.lat, u.lng));
            }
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

    private static String photo(JsonNode b) {
        String p = b.path("photo").asText("");
        if (p.isEmpty()) return "";
        if (p.length() > 700_000) throw new ApiException("That photo is too big. Try a smaller one.");
        if (!p.matches("^data:image/(jpeg|png|webp);base64,[A-Za-z0-9+/=]+$")) throw new ApiException("That photo can't be used.");
        if (p.length() > 700_000) throw new ApiException("That photo is too big. Try a smaller one.");
        return p;
    }

    private static Item readItem(JsonNode b) {
        Item it = new Item();
        it.item = str(b, "item", 60);
        it.cat = cat(str(b, "cat", 40));
        String e = str(b, "e", 8);
        it.autoE = e.isEmpty();
        it.e = it.autoE ? autoIcon(it.item, it.cat) : e;
        it.desc = str(b, "desc", 300);
        it.photo = photo(b);
        it.who = str(b, "who", 40);
        String link = str(b, "link", 300);
        it.link = link.matches("(?i)^https?://\\S+$") ? link : "";
        return it;
    }
}
