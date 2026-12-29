package services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Payments through Safepay (Pakistan): plans (Pro, Max) and the one-time ID check.
 * Members pay on Safepay's page, and Safepay reports the result to /webhooks/safepay.
 * Turned on by the SAFEPAY_* settings. Test mode ("sandbox") unless SAFEPAY_ENV=production.
 */
@Singleton
public class Safepay {
    private static final Logger log = LoggerFactory.getLogger(Safepay.class);
    public static final String CURRENCY = "USD";
    /** What each product costs, in cents. Keep in step with PRICES in app.js and the Pricing page. */
    private static final Map<String, Integer> CENTS =
        Map.of("pro_month", 199, "pro_year", 1999, "max_month", 499, "max_year", 4999, "idcheck", 199);

    /** A started one-time payment. */
    public record Checkout(String tracker, String url) {}

    private final String apiKey;
    private final String secretKey;
    private final String webhookSecret;
    private final String env;
    private final String api;
    private final String pages;
    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    @Inject
    public Safepay(Config config) {
        apiKey = get(config, "clipup.safepay.apiKey");
        secretKey = get(config, "clipup.safepay.secretKey");
        webhookSecret = get(config, "clipup.safepay.webhookSecret");
        env = "production".equals(get(config, "clipup.safepay.env")) ? "production" : "sandbox";
        String host = get(config, "clipup.safepay.host"); // only for local tests
        api = !host.isEmpty() ? host : sandbox() ? "https://sandbox.api.getsafepay.com" : "https://api.getsafepay.com";
        pages = !host.isEmpty() ? host : sandbox() ? "https://sandbox.api.getsafepay.com" : "https://getsafepay.com";
        log.info("clipup payments: Safepay {}", !hasKeys() ? "off" : env + (webhookSecret.isEmpty() ? " (no webhook secret: clipup asks Safepay itself)" : ""));
    }

    private static String get(Config c, String key) {
        return c.hasPath(key) ? c.getString(key).trim() : "";
    }

    public boolean hasKeys() {
        return !apiKey.isEmpty() && !secretKey.isEmpty();
    }

    /** Ready to take payments. Real ones also need the webhook; in test mode asking Safepay (see find) is enough. */
    public boolean open() {
        return hasKeys() && (sandbox() || !webhookSecret.isEmpty());
    }

    public boolean sandbox() {
        return "sandbox".equals(env);
    }

    public static boolean isProduct(String product) {
        return CENTS.containsKey(product);
    }

    /** Where a plan's Safepay id is kept. Includes the price, so a price change makes a new plan. */
    public String planKey(String product) {
        return env + ":" + product + ":" + CURRENCY + ":" + CENTS.get(product);
    }

    // ---------- calls to Safepay (never call these while holding the Store's lock) ----------

    /** A token for Safepay's payment page. It works for an hour. */
    public String token() throws IOException {
        String t = call("POST", "/client/passport/v1/token", null).asText("");
        if (t.isEmpty()) throw new IOException("Safepay sent no token");
        return t;
    }

    /** Creates the plan members subscribe to and returns its id (plan_...). */
    public String createPlan(String product) throws IOException {
        ObjectNode p = om.createObjectNode();
        p.put("amount", String.valueOf(CENTS.get(product)));
        p.put("currency", CURRENCY);
        p.put("interval", product.endsWith("_year") ? "YEAR" : "MONTH");
        p.put("interval_count", 1);
        p.put("type", "RECURRING");
        p.put("product", "clipup " + (product.startsWith("max") ? "Max" : "Pro") + (product.endsWith("_year") ? " yearly" : " monthly"));
        p.put("active", true);
        // Safepay's guide also shows a "payload" wrapper and "billing_cycles", but its server refuses both.
        // With no number of billing cycles, a plan renews until it is cancelled.
        JsonNode data = call("POST", "/client/plans/v1/", p);
        String id = data.path("token").asText(data.path("plan_id").asText(""));
        if (!id.startsWith("plan_")) throw new IOException("Safepay sent no plan id: " + data);
        return id;
    }

    /** The page where a member subscribes to a plan. */
    public String planUrl(String planId, String reference, String baseUrl) throws IOException {
        return pages + "/checkout/subscribe?plan_id=" + enc(planId) + "&auth_token=" + enc(token()) + "&env=" + env
            + "&reference=" + enc(reference) + "&redirect_url=" + enc(baseUrl + "/?paid=1") + "&cancel_url=" + enc(baseUrl + "/?paid=0");
    }

    /** Starts a one-time payment. */
    public Checkout oneTime(String product, String reference, String baseUrl) throws IOException {
        ObjectNode b = om.createObjectNode();
        b.put("merchant_api_key", apiKey);
        b.put("intent", "CYBERSOURCE");
        b.put("mode", "payment");
        b.put("currency", CURRENCY);
        b.put("amount", CENTS.get(product));
        b.putObject("metadata").put("order_id", reference);
        String tracker = call("POST", "/order/payments/v3/", b).path("tracker").path("token").asText("");
        if (tracker.isEmpty()) throw new IOException("Safepay sent no tracker");
        return new Checkout(tracker, pages + "/embedded/?tbt=" + enc(token()) + "&tracker=" + enc(tracker) + "&environment=" + env
            + "&source=hosted&order_id=" + enc(reference) + "&redirect_url=" + enc(baseUrl + "/?paid=1") + "&cancel_url=" + enc(baseUrl + "/?paid=0"));
    }

    /** Stops a subscription for good: Safepay won't charge it again. */
    public void cancel(String subscriptionId) throws IOException {
        call("POST", "/client/subscriptions/v1/" + enc(subscriptionId) + "/cancel", om.createObjectNode());
    }

    /** Whether a one-time payment went through. */
    public boolean paid(String tracker) throws IOException {
        JsonNode d = call("GET", "/reporter/api/v1/payments/" + enc(tracker), null);
        return "TRACKER_ENDED".equals(d.path("tracker").path("state").asText(d.path("state").asText("")));
    }

    /** The newest subscriptions at Safepay, whatever wrapping the list comes in. */
    public List<JsonNode> subscriptions() throws IOException {
        List<JsonNode> out = new ArrayList<>();
        JsonNode d = call("GET", "/client/subscriptions/v1/search?limit=100", null);
        if (!d.isArray()) {
            JsonNode list = null;
            for (JsonNode v : d) if (v.isArray()) list = v;
            d = list;
        }
        if (d != null) d.forEach(out::add);
        return out;
    }

    public JsonNode subscription(String id) throws IOException {
        JsonNode d = call("GET", "/client/subscriptions/v1/" + enc(id), null);
        return d.path("subscription").isObject() ? d.path("subscription") : d;
    }

    /** A subscription's own id (sub_...). */
    public static String idOf(JsonNode sub) {
        String t = sub.path("token").asText("");
        return t.startsWith("sub_") ? t : sub.path("id").asText("");
    }

    /** The id of the plan a subscription is for. */
    public static String planOf(JsonNode sub) {
        String p = sub.path("plan_id").asText("");
        return !p.isEmpty() ? p : sub.path("plan").path("token").asText(sub.path("plan").path("id").asText(sub.path("plan").asText("")));
    }

    /** When the time paid for ends (seconds), or 0. */
    public static long endOf(JsonNode sub) {
        JsonNode e = sub.path("current_period_end_date");
        if (e.path("seconds").asLong(0) > 0) return e.path("seconds").asLong();
        try {
            return java.time.Instant.parse(e.asText("")).getEpochSecond();
        } catch (Exception x) {
            return 0;
        }
    }

    private JsonNode call(String method, String path, JsonNode body) throws IOException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(api + path))
            .timeout(Duration.ofSeconds(25))
            .header("X-SFPY-MERCHANT-SECRET", secretKey)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
            .build();
        HttpResponse<String> res;
        try {
            res = http.send(req, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        }
        String text = res.body() == null ? "" : res.body();
        if (res.statusCode() >= 300) {
            throw new IOException(res.statusCode() + " " + (text.length() > 300 ? text.substring(0, 300) : text));
        }
        try {
            return om.readTree(text).path("data");
        } catch (IOException e) {
            throw new IOException("Safepay's answer to " + path + " wasn't JSON");
        }
    }

    /** Test mode only: logs what Safepay says when the plan checkout's own lookups are made. Never logs a key or token. */
    public void diagnose(String planId) {
        try {
            log.info("Safepay check, plan with our key: {}", call("GET", "/client/plans/v1/" + enc(planId), null));
        } catch (IOException e) {
            log.info("Safepay check, plan with our key failed: {}", e.getMessage());
        }
        try {
            String t = token();
            String[] parts = t.split("\\.");
            log.info("Safepay check, pass: {} parts, {} characters", parts.length, t.length());
            if (parts.length == 3) {
                JsonNode claims = om.readTree(java.util.Base64.getUrlDecoder().decode(parts[1]));
                java.util.List<String> names = new ArrayList<>();
                claims.fieldNames().forEachRemaining(names::add);
                log.info("Safepay check, pass holds: {}", names);
            }
            for (String path : List.of("/client/plans/v1/" + enc(planId), "/client/plans/v1/" + enc(planId) + "/", "/user/v2/", "/user/meta/v2/country")) {
                HttpRequest req = HttpRequest.newBuilder(URI.create(api + path)).timeout(Duration.ofSeconds(25))
                    .header("Authorization", "Bearer " + t).header("Accept", "application/json").GET().build();
                HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                String b = r.body().replace(t, "(pass)");
                log.info("Safepay check, {} with the pass: {} {}", path, r.statusCode(), b.length() > 300 ? b.substring(0, 300) : b);
            }
        } catch (Exception e) {
            log.info("Safepay check, pass failed: {}", e.getMessage());
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    // ---------- messages from Safepay ----------

    /**
     * Checks the X-SFPY-SIGNATURE header: HMAC-SHA512 of the message, in hex. Like Safepay's own library, this
     * accepts a signature over the message as sent, or over the same JSON without extra spaces.
     */
    public boolean verify(byte[] rawBody, String header) {
        if (webhookSecret.isEmpty() || header == null || header.isBlank()) return false;
        byte[] given = header.trim().toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8);
        try {
            if (MessageDigest.isEqual(sign(rawBody), given)) return true;
            return MessageDigest.isEqual(sign(om.writeValueAsBytes(om.readTree(rawBody))), given);
        } catch (Exception e) {
            return false;
        }
    }

    private byte[] sign(byte[] message) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        return HexFormat.of().formatHex(mac.doFinal(message)).getBytes(StandardCharsets.UTF_8);
    }
}
