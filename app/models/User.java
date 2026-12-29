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
    /** Phones and computers where pop-up notifications are on. */
    public List<PushSub> pushSubs = new ArrayList<>();
    public String pwHash = "";
    public String salt = "";
    /** Google account id when the member signs in with Google. */
    public String googleSub = "";
    /** Goes up when the password changes or the account is suspended, which signs out old sessions. */
    public int sessionVersion;
    public long joined;
    /** Finished or skipped the sign-up steps. */
    public boolean onboarded;
    /** Profile photo id, or empty for the coloured letter. */
    public String photo = "";

    // Location: only the label is shown to others; coordinates are used for distance.
    public String locLabel = "";
    public Double lat;
    public Double lng;

    // Verification by paid ID check
    public boolean idVerified;
    public long idVerifiedAt;
    /** Paid ID-check attempts left (a purchase gives 2: one check and one free retry). */
    public int idCredits;
    public String idSession = "";
    public String idStatus = "";

    // Plan
    /** free, pro or max */
    public String plan = "free";
    /** month or year */
    public String planInterval = "";
    /** When the paid period ends (ms). */
    public long planUntil;
    public boolean planCancelling;
    public String paddleCustomer = "";
    public String paddleSubscription = "";
    /** The Safepay subscription that is being charged now, or empty. */
    public String safepaySubscription = "";
    /** Safepay payments started but not confirmed yet: our reference -> product (for one-time payments "product|tracker"). */
    public java.util.Map<String, String> payRefs = new java.util.LinkedHashMap<>();
    public int boostCredits;
    public String boostMonth = "";
    /** Boosts earned by inviting friends; usable on any plan, never expire. */
    public int bonusBoosts;

    // Invites
    /** Who invited this member (their username), or empty. */
    public String invitedBy = "";
    /** True once this member counted toward their inviter's reward. */
    public boolean inviteCounted;
    /** How many invited friends have joined, confirmed their email and listed an item. */
    public int invites;

    // Profile extras
    /** Social accounts shown on the profile: instagram, tiktok, facebook, youtube, x -> handle. */
    public java.util.Map<String, String> socials = new java.util.LinkedHashMap<>();
    /** When the username was last changed (ms), 0 if never. */
    public long renamedAt;
    /** The previous username, kept reserved for 30 days after a change. */
    public String prevName = "";
    public long prevNameUntil;

    // Trust and moderation
    public List<Review> reviews = new ArrayList<>();
    public int cancelled;
    public boolean banned;
    public String bannedReason = "";
    public int strikes;
    public boolean appealUsed;

    public List<Chain> chains = new ArrayList<>();
    /** Trades from chains that were deleted. */
    public int past;
    /** Users this person reported; their listings are hidden for them. */
    public Set<String> hidden = new HashSet<>();

    // ---- fields from version 2, read once and moved into chains ----
    public List<Item> chain;
    public String goal;
    public String want;
    public Boolean listed;
    public Integer done;
    /** v2 field, no longer used. */
    public String role;

    public Chain chain(String id) {
        for (Chain c : chains) if (c.id.equals(id)) return c;
        return null;
    }

    public long activeChains() {
        return chains.stream().filter(Chain::active).count();
    }

    public int trades() {
        int t = past;
        for (Chain c : chains) t += c.trades();
        return t;
    }

    /** The plan that applies right now (a lapsed paid plan counts as free). */
    public String activePlan(long now) {
        if (!"free".equals(plan) && planUntil > now) return plan;
        return "free";
    }

    public static int limitFor(String plan) {
        switch (plan) {
            case "max": return 5;
            case "pro": return 3;
            default: return 1;
        }
    }
}
