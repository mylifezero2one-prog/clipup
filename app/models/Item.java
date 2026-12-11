package models;

/** One thing in a trade-up chain. */
public class Item {
    public String item = "";
    public String who = "";
    public String link = "";
    public String cat = "Other";
    public String desc = "";
    /** Id of the item's photo, served at /photos/{id}. */
    public String photo = "";
    public boolean restricted;

    public Item copy() {
        Item c = new Item();
        c.item = item; c.who = who; c.link = link; c.cat = cat;
        c.desc = desc; c.photo = photo; c.restricted = restricted;
        return c;
    }
}
