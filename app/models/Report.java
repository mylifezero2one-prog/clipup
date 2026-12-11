package models;

public class Report {
    public String id = "";
    public String by = "";
    public String u = "";
    public String item = "";
    public String reason = "";
    public String note = "";
    public long at;
    /** open, dismissed, hidden (listing hidden), banned */
    public String status = "open";
    public String handledBy = "";
}
