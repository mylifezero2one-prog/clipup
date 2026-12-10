package models;

public class Review {
    public String u = "";
    public String c = "";
    public int s = 5;
    public long at;

    public Review() {}

    public Review(String u, String c, int s) {
        this.u = u; this.c = c; this.s = s; this.at = System.currentTimeMillis();
    }
}
