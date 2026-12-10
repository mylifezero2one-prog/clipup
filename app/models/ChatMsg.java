package models;

public class ChatMsg {
    public String f = "";
    public String x = "";
    public long at;

    public ChatMsg() {}

    public ChatMsg(String f, String x) {
        this.f = f; this.x = x; this.at = System.currentTimeMillis();
    }
}
