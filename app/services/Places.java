package services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns a phone's position into an area name such as "Gulberg, Lahore", using
 * OpenStreetMap's free Nominatim service. Its rules: name the app, at most one
 * request a second, and keep answers. Positions are rounded to about 1 km first,
 * so the exact spot never leaves the server.
 */
@Singleton
public class Places {
    private static final Logger log = LoggerFactory.getLogger(Places.class);
    private static final String UA = "clipup/3 (+https://github.com/mylifezero2one-prog/clipup)";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private final ObjectMapper om = new ObjectMapper();
    private final Map<String, String> cache = new LinkedHashMap<>(256, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 2000; }
    };
    private long last;

    /** The area name for a position, or "" if it can't be found. */
    public String name(double lat, double lng) {
        if (Math.abs(lat) > 90 || Math.abs(lng) > 180) return "";
        String key = String.format(Locale.ROOT, "%.2f,%.2f", lat, lng);
        synchronized (cache) {
            String hit = cache.get(key);
            if (hit != null) return hit;
        }
        String found = "";
        try {
            synchronized (this) {
                long wait = last + 1100 - System.currentTimeMillis();
                if (wait > 0) Thread.sleep(wait);
                last = System.currentTimeMillis();
            }
            String[] ll = key.split(",");
            HttpRequest r = HttpRequest.newBuilder(URI.create("https://nominatim.openstreetmap.org/reverse?format=jsonv2&zoom=14&accept-language=en&lat="
                            + ll[0] + "&lon=" + ll[1]))
                    .header("User-Agent", UA).timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> res = http.send(r, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() == 200) found = label(om.readTree(res.body()));
            else log.warn("Place lookup answered {}", res.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Place lookup failed: {}", e.toString());
        }
        if (!found.isEmpty()) synchronized (cache) { cache.put(key, found); }
        return found;
    }

    /** "Area, City" from a Nominatim answer. */
    static String label(JsonNode j) {
        JsonNode a = j.path("address");
        String area = first(a, "suburb", "neighbourhood", "quarter", "city_district", "village", "hamlet");
        String city = first(a, "city", "town", "municipality", "county", "state_district", "state");
        String out;
        if (area.isEmpty()) out = city;
        else if (city.isEmpty() || city.equalsIgnoreCase(area)) out = area;
        else out = area + ", " + city;
        if (out.isEmpty()) out = first(a, "country");
        return out.length() > 60 ? out.substring(0, 60).trim() : out;
    }

    private static String first(JsonNode a, String... keys) {
        for (String k : keys) {
            String v = a.path(k).asText("").trim();
            if (!v.isEmpty()) return v;
        }
        return "";
    }
}
