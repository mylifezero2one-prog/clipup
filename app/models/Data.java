package models;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Everything ClipUp saves to disk. */
public class Data {
    public Map<String, User> users = new LinkedHashMap<>();
    public List<Offer> offers = new ArrayList<>();
    public List<Report> reports = new ArrayList<>();
}
