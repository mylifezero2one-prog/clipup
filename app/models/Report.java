package models;

public class Report {
    public String id = "";
    public String by = "";
    public String u = "";
    public String item = "";
    public String chain = "";
    public String reason = "";
    public String note = "";
    public long at;
    /** open, dismissed, hidden (listing hidden), banned. Decided by the moderation agent. */
    public String status = "open";
    public String handledBy = "";
}
