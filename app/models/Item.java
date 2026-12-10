package models;

/** One thing in a trade-up chain. */
public class Item {
    public String item = "";
    public String e = "📎";
    public String who = "";
    public String link = "";
    public String cat = "Other";
    public String desc = "";
    public String photo = "";
    public boolean restricted;
    /** True when the icon was chosen automatically from the category. */
    public boolean autoE;

    public Item copy() {
        Item c = new Item();
        c.item = item; c.e = e; c.who = who; c.link = link; c.cat = cat;
        c.desc = desc; c.photo = photo; c.restricted = restricted; c.autoE = autoE;
        return c;
    }

    /** A light copy without the photo, kept inside offers. */
    public Item snapshot() {
        Item c = copy();
        c.photo = "";
        return c;
    }
}
