package models;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A trader: either a real account or a built-in demo trader ("bot"). */
public class User {
    public String name = "";
    public String e = "🙂";
    public String pwHash = "";
    public String salt = "";
    public boolean bot;
    public long joined;

    public boolean verified;
    public String verifyCode;

    // Location: only the label is shown to others; coordinates are used for distance.
    public String locLabel = "";
    public Double lat;
    public Double lng;

    // Demo traders only: fixed area and distance from the viewer.
    public String area = "";
    public Double km;
    public String dir = "";
    public int botMonths;
    public int baseTrades;
    public double baseRating;
    public String replyTime = "";
    public List<Review> baseReviews = new ArrayList<>();

    public List<Review> reviews = new ArrayList<>();
    public int cancelled;

    public List<Item> chain = new ArrayList<>();
    public String goal = "";
    public String want = "";
    public boolean listed = true;
    /** Index of the item kept when the chain is finished, or null while trading. */
    public Integer done;
    /** Trades from earlier, finished chains. */
    public int past;
    /** Users this person reported; their listings are hidden for them. */
    public Set<String> hidden = new HashSet<>();

    public Long seedAt;
    public boolean seeded;

    public int curIdx() {
        return done != null && done < chain.size() ? done : chain.size() - 1;
    }

    public Item cur() {
        return chain.isEmpty() ? null : chain.get(curIdx());
    }

    public boolean canTrade() {
        return !chain.isEmpty() && listed && done == null;
    }
}
