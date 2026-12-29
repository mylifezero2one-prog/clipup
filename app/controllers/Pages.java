package controllers;

import com.typesafe.config.Config;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.inject.Inject;
import play.mvc.Controller;
import play.mvc.Http;
import play.mvc.Result;
import services.Store;

/**
 * The public pages anyone can read without signing in: Terms, Privacy, Refunds,
 * Contact and Pricing. The text lives in conf/legal/; the owner's name, address
 * and email come from settings (LEGAL_NAME, LEGAL_ADDRESS, CONTACT_EMAIL).
 */
public class Pages extends Controller {
    public static final Map<String, String> TITLES = Map.of(
            "terms", "Terms of Service", "privacy", "Privacy Policy", "refunds", "Refund Policy",
            "contact", "Contact us", "pricing", "Pricing");
    static final String UPDATED = "29 December 2026";
    private final Map<String, String> fill;
    private final Map<String, String> cache = new ConcurrentHashMap<>();
    private final Store store;
    /** Paid features open? Then the versions in conf/legal/paid/ are shown. */
    private final boolean paid;

    @Inject
    public Pages(Config config, Store store) {
        this.store = store;
        paid = config.hasPath("clipup.paid") && config.getBoolean("clipup.paid");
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

    /** A shareable page for one listed item, with a link preview (photo, name, what they want). */
    public Result item(Http.Request request, String user, String chain) {
        Store.PublicItem it = store.publicItem(user, chain);
        String invite = request.queryString("invite").orElse("").toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._]", "");
        if (invite.length() > 20) invite = invite.substring(0, 20);
        if (it == null) {
            return notFound(render2("Item not available · clipup", "", "",
                "<article class=\"card doc\"><h1>This item isn't available any more</h1><p>It may have been traded, paused or removed. "
                + "There are more things to trade on clipup.</p><p><a class=\"pill\" href=\"/\">See what's on clipup</a></p></article>")).as("text/html; charset=utf-8");
        }
        if (invite.isEmpty()) invite = it.owner();
        String origin = "https://" + request.host();
        String title = it.item() + " on clipup";
        String desc = it.owner() + " is trading this for: " + it.want() + (it.place().isEmpty() ? "" : " · " + it.place())
            + ". Make an offer on clipup, the free trade-up community.";
        String img = it.photos().isEmpty() ? origin + "/og-image.png" : origin + it.photos().get(0);
        String url = origin + "/item/" + it.owner() + "/" + chain;
        String head = "<meta property=\"og:type\" content=\"website\"><meta property=\"og:site_name\" content=\"clipup\">"
            + "<meta property=\"og:title\" content=\"" + esc(title) + "\"><meta property=\"og:description\" content=\"" + esc(desc) + "\">"
            + "<meta property=\"og:image\" content=\"" + esc(img) + "\"><meta property=\"og:url\" content=\"" + esc(url) + "\">"
            + "<meta name=\"twitter:card\" content=\"summary_large_image\"><meta name=\"twitter:image\" content=\"" + esc(img) + "\">"
            + "<meta name=\"description\" content=\"" + esc(desc) + "\"><link rel=\"canonical\" href=\"" + esc(url) + "\">";
        StringBuilder b = new StringBuilder("<article class=\"card itempage\">");
        b.append("<div class=\"hd\">");
        if (!it.ownerPhoto().isEmpty()) b.append("<img class=\"av\" src=\"").append(esc(it.ownerPhoto())).append("\" alt=\"\">");
        b.append("<div class=\"who\"><b class=\"name\">").append(esc(it.owner())).append("</b>")
         .append(it.verified() ? " <span class=\"vbadge\">Verified</span>" : "")
         .append("<div class=\"info\">").append(it.trades()).append(it.trades() == 1 ? " trade" : " trades")
         .append(it.place().isEmpty() ? "" : " · " + esc(it.place())).append("</div></div></div>");
        if (it.photos().size() == 1) b.append("<img class=\"ph\" src=\"").append(esc(it.photos().get(0))).append("\" alt=\"").append(esc(it.item())).append("\">");
        else if (!it.photos().isEmpty()) {
            b.append("<div class=\"gal\"><div class=\"galrow\">");
            for (String p : it.photos()) b.append("<img class=\"ph\" src=\"").append(esc(p)).append("\" alt=\"").append(esc(it.item())).append("\">");
            b.append("</div><span class=\"galn\">").append(it.photos().size()).append(" photos</span></div>");
        }
        b.append("<div class=\"have\"><div><span class=\"mut\">Has · ").append(esc(it.cat())).append("</span><b>").append(esc(it.item()))
         .append("</b><span class=\"mut\">Looking for: ").append(esc(it.want())).append("</span></div></div>");
        if (!it.desc().isEmpty()) b.append("<p class=\"dsc\">").append(esc(it.desc())).append("</p>");
        b.append("<div class=\"row\" style=\"margin-top:14px\"><a class=\"pill\" href=\"/?invite=").append(invite).append("#signup\">Make an offer</a>")
         .append("<a class=\"pill g\" href=\"/?invite=").append(invite).append("\">What is clipup?</a></div>");
        b.append("<p class=\"mut small\" style=\"margin-top:12px\">clipup is a free community where people trade a small item up to something bigger, one swap at a time.</p></article>");
        return ok(render2(title, head, invite, b.toString())).as("text/html; charset=utf-8");
    }

    private static String render2(String title, String head, String invite, String body) {
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
            + "<title>" + esc(title) + "</title>" + head
            + "<link rel=\"icon\" href=\"/favicon.ico\" sizes=\"48x48\"><link rel=\"icon\" type=\"image/png\" sizes=\"192x192\" href=\"/icon-192.png\">"
            + "<link rel=\"manifest\" href=\"/manifest.webmanifest\"><link rel=\"stylesheet\" href=\"/assets/style.css\"></head><body class=\"legal\">"
            + "<header><div class=\"top\"><a class=\"logo\" href=\"/\"><img src=\"/icon-192.png\" alt=\"\" class=\"logoicon\">clip<b>up</b></a></div></header>"
            + "<main>" + body + "</main></body></html>";
    }

    private String build(String name) {
        if (!TITLES.containsKey(name)) return "";
        String body = paid ? read("legal/paid/" + name + ".html") : "";
        if (body.isEmpty()) body = read("legal/" + name + ".html");
        if (body.isEmpty()) return "";
        return render(name, body, fill, paid);
    }

    /** Puts the page text into the site's frame and fills in {{name}}, {{email}} and so on. */
    public static String render(String name, String body, Map<String, String> fill, boolean paid) {
        for (Map.Entry<String, String> e : fill.entrySet()) body = body.replace("{{" + e.getKey() + "}}", esc(e.getValue()));
        StringBuilder nav = new StringBuilder();
        for (String k : paid ? new String[] {"pricing", "terms", "privacy", "refunds", "contact"} : new String[] {"terms", "privacy", "contact"})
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
