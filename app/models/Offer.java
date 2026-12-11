package models;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A trade offer from one user to another. */
public class Offer {
    public String id = "";
    public String from = "";
    public String to = "";
    /** The chains the two items belong to. */
    public String fromChain = "";
    public String toChain = "";
    public Item fromItem;
    public Item toItem;
    public String msg = "";
    /** pending, accepted, declined, withdrawn, cancelled, closed, done */
    public String status = "pending";
    public long created;
    public long acceptedAt;
    public long doneAt;
    public Meet meet;
    public List<ChatMsg> chat = new ArrayList<>();
    public Set<String> hiddenFor = new HashSet<>();
    public boolean fromDone;
    public boolean toDone;
    public boolean fromReviewed;
    public boolean toReviewed;

    public boolean involves(String name) {
        return from.equals(name) || to.equals(name);
    }

    public String other(String name) {
        return from.equals(name) ? to : from;
    }

    public boolean active() {
        return "pending".equals(status) || "accepted".equals(status);
    }
}
