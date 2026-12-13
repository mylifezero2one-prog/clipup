package models;

import java.util.ArrayList;
import java.util.List;

/** One thing in a trade-up chain. */
public class Item {
    public String item = "";
    public String who = "";
    public String link = "";
    public String cat = "Other";
    public String desc = "";
    /** Id of the item's photo, served at /photos/{id}. */
    public String photo = "";
    /** Ids of up to 4 more photos of the same item, shown after the main one. */
    public List<String> more = new ArrayList<>();
    public boolean restricted;

    public Item copy() {
        Item c = new Item();
        c.item = item; c.who = who; c.link = link; c.cat = cat;
        c.desc = desc; c.photo = photo; c.more = new ArrayList<>(more); c.restricted = restricted;
        return c;
    }

    /** Every photo id of this item, main photo first. */
    public List<String> photos() {
        List<String> all = new ArrayList<>();
        if (photo != null && !photo.isEmpty()) all.add(photo);
        if (more != null) for (String m : more) if (m != null && !m.isEmpty()) all.add(m);
        return all;
    }
}
