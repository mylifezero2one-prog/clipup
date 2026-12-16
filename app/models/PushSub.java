package models;

/** One phone or computer where a member turned on pop-up notifications. */
public class PushSub {
    public String endpoint = "";
    public String p256dh = "";
    public String auth = "";
    public long at;

    public PushSub() {}

    public PushSub(String endpoint, String p256dh, String auth) {
        this.endpoint = endpoint;
        this.p256dh = p256dh;
        this.auth = auth;
        this.at = System.currentTimeMillis();
    }
}
