package services;

import java.util.List;
import models.Data;
import models.Item;
import models.Review;
import models.User;

/**
 * Built-in demo traders, so Discover is never empty while the site is new.
 * They accept offers, confirm meetups and reply to messages automatically.
 * Remove them by setting "bot" users' listed flag to false, or delete this seeding call.
 */
final class Bots {
    private Bots() {}

    static final String[] REPLIES = {
        "Sounds good!",
        "I will bring the item and some photos of how it looks now.",
        "Could we meet a little earlier?",
        "Great, see you there."
    };

    static final String[] REVIEWS = {
        "Smooth swap, thank you!", "Friendly and on time.", "Great communication.", "Would trade again."
    };

    static void seed(Data d) {
        add(d, "maya_swaps", "🔥", "Camp stove", "A generator or power tool", "Outdoors", "📎 🖊️ 🚪 🔥",
            "Works great, used on two camping trips.", 1.2, "NE", "Riverside", 26, 48, 2, 4.9, true, "within an hour",
            r("tess", "Smooth swap, item exactly as described.", 5), r("omar_k", "Showed up on time and was friendly.", 5), r("lulu", "Great communication.", 5));
        add(d, "dev.trades", "🎧", "Used headphones", "A bike or skateboard", "Tech", "🖍️ 📚 🎧",
            "Over-ear, clear sound, small scuff on one side.", 3.8, "W", "Old Town", 14, 21, 1, 4.7, true, "within a few hours",
            r("maya_swaps", "Fair trade, no fuss.", 5), r("bilal", "Item was a bit more worn than the photos.", 4));
        add(d, "lulu", "🪴", "Big monstera plant", "A good lamp", "Home", "🌰 🪴",
            "About 1 metre tall, healthy, comes in its pot.", 0.7, "S", "Green Park", 9, 12, 0, 4.8, false, "within a day",
            r("imran", "Lovely plant, kind trader.", 5));
        add(d, "omar_k", "🎸", "Beginner guitar", "A keyboard or drum pad", "Fun", "📎 🧢 🎮 🎸",
            "Acoustic, comes with a strap and spare strings.", 7.5, "NW", "Market Road", 38, 73, 3, 4.8, true, "within an hour",
            r("zara.w", "Reliable and quick.", 5), r("sami", "Very honest about the condition.", 5), r("tess", "Would trade again.", 4));
        add(d, "tess", "⛺", "2-person tent", "A camera", "Outdoors", "📎 🧦 🔦 ⛺",
            "Light and easy to pitch, used once.", 12.4, "E", "Hillcrest", 6, 7, 1, 4.4, false, "within a few hours",
            r("ravi_r", "Good swap, a little late.", 4));
        add(d, "ravi_r", "🛴", "Kick scooter", "A tablet", "Tech", "📎 🛴",
            "Folds flat, wheels in good shape.", 2.1, "SE", "Station Road", 0, 1, 0, 5.0, false, "",
            r("tess", "First trade went well.", 5));
        add(d, "zara.w", "👟", "Sneakers, size 9", "A backpack", "Fashion", "📎 🧢 👟",
            "Worn twice, clean.", 5.6, "N", "Lakeview", 11, 15, 0, 4.6, true, "within an hour",
            r("hina", "Neat and on time.", 5));
        add(d, "imran", "📚", "Box of 20 novels", "A small bookshelf", "Books", "📎 📚",
            "Mixed thrillers and sci-fi, good condition.", 18.9, "SW", "University Town", 19, 29, 2, 4.5, true, "within a day",
            r("nadia_art", "Books exactly as described.", 5));
        add(d, "nadia_art", "🎨", "Watercolour set", "A sketchbook bundle", "Art & crafts", "🖍️ 🎨",
            "48 colours, barely used.", 9.3, "NE", "Garden Colony", 4, 6, 0, 4.9, false, "within a few hours",
            r("lulu", "Thoughtful and kind.", 5));
        add(d, "bilal", "🚲", "Kids bicycle", "A scooter or helmet set", "Vehicles", "📎 🛴 🚲",
            "Ages 6 to 9, new tyres.", 4.4, "S", "Canal Side", 3, 4, 1, 4.0, false, "within a day",
            r("dev.trades", "Took a while to confirm.", 3));
        add(d, "hina", "🧰", "Cordless drill set", "A sewing machine", "Tools", "📎 🔧 🧰",
            "Two batteries and a charger.", 26.2, "W", "Industrial Area", 8, 12, 5, 3.6, false, "within a day",
            r("sami", "Cancelled twice before we met.", 3), r("zara.w", "Item was fine in the end.", 4));
        add(d, "sami", "🏀", "Basketball", "A football", "Sports", "📎 🏀",
            "Fine for indoor and outdoor courts.", 1.9, "E", "Central Square", 22, 34, 1, 4.7, true, "within an hour",
            r("omar_k", "Great trader.", 5));
    }

    private static Review r(String u, String c, int s) {
        Review x = new Review(u, c, s);
        x.at = 0;
        return x;
    }

    private static void add(Data d, String name, String e, String item, String want, String cat, String chain,
                            String desc, double km, String dir, String area, int months, int trades, int cancelled,
                            double rating, boolean verified, String replyTime, Review... reviews) {
        if (d.users.containsKey(name)) return;
        User u = new User();
        u.name = name;
        u.e = e;
        u.bot = true;
        u.joined = System.currentTimeMillis();
        u.km = km;
        u.dir = dir;
        u.area = area;
        u.botMonths = months;
        u.baseTrades = trades;
        u.cancelled = cancelled;
        u.baseRating = rating;
        u.verified = verified;
        u.replyTime = replyTime;
        u.baseReviews.addAll(List.of(reviews));
        u.want = want;
        String[] steps = chain.split(" ");
        for (int i = 0; i < steps.length; i++) {
            Item it = new Item();
            it.e = steps[i];
            it.item = i == steps.length - 1 ? item : "Earlier item";
            it.cat = cat;
            if (i == steps.length - 1) it.desc = desc;
            u.chain.add(it);
        }
        d.users.put(name, u);
    }
}
