package models;

/** A one-time link sent by email: "verify" (email address) or "reset" (password). Only a hash is kept. */
public class Token {
    public String hash = "";
    public String kind = "";
    public String user = "";
    public String email = "";
    public long expires;
}
