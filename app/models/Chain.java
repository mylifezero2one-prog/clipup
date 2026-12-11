package models;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** One trade-up chain: the item a member is trading now, and the items before it. */
public class Chain {
    public String id = "";
    public long created;
    public List<Item> items = new ArrayList<>();
    public String goal = "";
    public String want = "";
    /** Shown on Discover (false = paused by the member). */
    public boolean listed = true;
    /** Index of the item kept when the chain is finished, or null while trading. */
    public Integer done;

    // Moderation
    /** Hidden by moderation (not by the member). */
    public boolean hidden;
    public String hiddenReason = "";
    public boolean appealed;
    /** The appeal has been decided. */
    public boolean appealDecided;
    /** True once the AI agent has looked at the current item. */
    public boolean checked;

    // Stats (shown to Pro and Max members)
    public Set<String> viewers = new LinkedHashSet<>();
    public int offersReceived;

    // Boost: shown first on Discover until this time
    public long boostUntil;

    public int curIdx() {
        return done != null && done < items.size() ? done : items.size() - 1;
    }

    public Item cur() {
        return items.isEmpty() ? null : items.get(curIdx());
    }

    /** Still being traded (not finished). Counts toward the plan's item limit. */
    public boolean active() {
        return done == null && !items.isEmpty();
    }

    /** Visible on Discover right now. */
    public boolean live() {
        return active() && listed && !hidden;
    }

    public int trades() {
        return Math.max(items.size() - 1, 0);
    }
}
