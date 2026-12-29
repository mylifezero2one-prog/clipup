package models;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything ClipUp keeps in memory. It is loaded from and saved to the database. */
public class Data {
    public Map<String, User> users = new LinkedHashMap<>();
    public List<Offer> offers = new ArrayList<>();
    public List<Report> reports = new ArrayList<>();
    public Map<String, Token> tokens = new LinkedHashMap<>();
    /** Small site-wide values: weekly summary counters, last summary time. */
    public Map<String, Long> meta = new LinkedHashMap<>();
    /** Safepay's id for each plan we sell (see Safepay.planKey). */
    public Map<String, String> payPlans = new LinkedHashMap<>();
}
