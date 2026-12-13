package controllers;

import com.typesafe.config.Config;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Inject;
import play.mvc.Controller;
import play.mvc.Result;

/**
 * The public pages anyone can read without signing in: Terms, Privacy, Refunds,
 * Contact and Pricing. The text lives in conf/legal/; the owner's name, address
 * and email come from settings (LEGAL_NAME, LEGAL_ADDRESS, CONTACT_EMAIL).
 */
public class Pages extends Controller {
    public static final Map<String, String> TITLES = Map.of(
            "terms", "Terms of Service", "privacy", "Privacy Policy", "refunds", "Refund Policy",
            "contact", "Contact us", "pricing", "Pricing");
    static final String UPDATED = "11 December 2026";
    private final Map<String, String> fill;
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    @Inject
    public Pages(Config config) {
        String email = get(config, "clipup.legal.email");
        if (email.isEmpty()) email = get(config, "clipup.ownerEmail");
        fill = Map.of(
                "name", or(get(config, "clipup.legal.name"), "the owner of clipup (name not set yet: LEGAL_NAME)"),
                "address", or(get(config, "clipup.legal.address"), "address not set yet (LEGAL_ADDRESS)"),
                "email", or(email, "email-not-set@clipup"),
                "updated", UPDATED);
    }

    public Result show(String name) {
        String html = cache.computeIfAbsent(name, this::build);
        if (html.isEmpty()) return notFound("Page not found");
        return ok(html).as("text/html; charset=utf-8");
    }

    private String build(String name) {
        if (!TITLES.containsKey(name)) return "";
        String body = read("legal/" + name + ".html");
        if (body.isEmpty()) return "";
        return render(name, body, fill);
    }

    /** Puts the page text into the site's frame and fills in {{name}}, {{email}} and so on. */
    public static String render(String name, String body, Map<String, String> fill) {
        for (Map.Entry<String, String> e : fill.entrySet()) body = body.replace("{{" + e.getKey() + "}}", esc(e.getValue()));
        StringBuilder nav = new StringBuilder();
        for (String k : new String[] {"pricing", "terms", "privacy", "refunds", "contact"})
            nav.append("<a href=\"/").append(k).append("\"").append(k.equals(name) ? " class=\"on\"" : "").append(">")
               .append(TITLES.get(k).replace(" of Service", "").replace(" Policy", "").replace(" us", "")).append("</a>");
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + TITLES.get(name) + " · clipup</title>"
                + "<link rel=\"icon\" href=\"/favicon.ico\" sizes=\"48x48\"><link rel=\"icon\" type=\"image/png\" sizes=\"192x192\" href=\"/icon-192.png\">"
                + "<link rel=\"stylesheet\" href=\"/assets/style.css\"></head><body class=\"legal\">"
                + "<header><div class=\"top\"><a class=\"logo\" href=\"/\"><img src=\"/icon-192.png\" alt=\"\" class=\"logoicon\">clip<b>up</b></a></div></header>"
                + "<main><div class=\"legalnav\">" + nav + "</div><article class=\"card doc\">" + body + "</article>"
                + "<p class=\"mut small\"><a href=\"/\">← Back to clipup</a></p></main></body></html>";
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private static String read(String path) {
        try (InputStream in = Pages.class.getClassLoader().getResourceAsStream(path)) {
            return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private static String get(Config c, String path) {
        return c.hasPath(path) ? c.getString(path).trim() : "";
    }

    private static String or(String v, String fallback) {
        return v.isEmpty() ? fallback : v;
    }
}
