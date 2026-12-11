package models;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A ClipUp member. */
public class User {
    public String name = "";
    public String email = "";
    public boolean emailVerified;
    public boolean emailOffers = true;
    public String pwHash = "";
    public String salt = "";
    /** Goes up when the password changes or the account is suspended, which signs out old sessions. */
    public int sessionVersion;
    public long joined;
    /** "member" or "admin" */
    public String role = "member";
    public boolean banned;

    // Location: only the label is shown to others; coordinates are used for distance.
    public String locLabel = "";
    public Double lat;
    public Double lng;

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

    public int curIdx() {
        return done != null && done < chain.size() ? done : chain.size() - 1;
    }

    public Item cur() {
        return chain.isEmpty() ? null : chain.get(curIdx());
    }

    public boolean canTrade() {
        return !banned && !chain.isEmpty() && listed && done == null;
    }

    public int trades() {
        return past + Math.max(chain.size() - 1, 0);
    }
}
