package services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Payments through Paddle: plans (Pro, Max) and the $1.99 ID check.
 * Paddle pays the owner out monthly to Payoneer. Turned on by the PADDLE_* settings.
 */
@Singleton
public class Paddle {
    private static final Logger log = LoggerFactory.getLogger(Paddle.class);

    private final String clientToken;
    private final String apiKey;
    private final String webhookSecret;
    private final boolean testCheckout;
    /** pro_month, pro_year, max_month, max_year, idcheck -> Paddle price id */
    private final Map<String, String> prices = new LinkedHashMap<>();
    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    @Inject
    public Paddle(Config config) {
        clientToken = get(config, "clipup.paddle.clientToken");
        apiKey = get(config, "clipup.paddle.apiKey");
        webhookSecret = get(config, "clipup.paddle.webhookSecret");
        testCheckout = config.hasPath("clipup.paddle.testCheckout") && config.getBoolean("clipup.paddle.testCheckout");
        for (String k : new String[] {"pro_month", "pro_year", "max_month", "max_year", "idcheck"}) {
            String v = get(config, "clipup.paddle.price." + k);
            if (!v.isEmpty()) prices.put(k, v);
        }
        log.info(live() ? "clipup payments: Paddle on ({})" : "clipup payments: off", sandbox() ? "sandbox" : "live");
    }

    private static String get(Config c, String key) {
        if (!c.hasPath("clipup.paid") || !c.getBoolean("clipup.paid")) return ""; // clipup is free: act as if there were no keys
        return c.hasPath(key) ? c.getString(key).trim() : "";
    }

    public boolean live() {
        return !clientToken.isEmpty() && !webhookSecret.isEmpty() && prices.size() == 5;
    }

    /** Whether visitors can open checkout: live keys, or sandbox keys only when PADDLE_TEST_CHECKOUT=true. */
    public boolean checkoutOpen() {
        return live() && (!sandbox() || testCheckout);
    }

    /** Sandbox tokens start with "test_". */
    public boolean sandbox() {
        return clientToken.startsWith("test_");
    }

    /** What the page needs to open Paddle's checkout. */
    public ObjectNode pageConfig() {
        ObjectNode o = om.createObjectNode();
        o.put("token", clientToken);
        ObjectNode p = o.putObject("prices");
        prices.forEach(p::put);
        return o;
    }

    /** "pro_month" etc. for a Paddle price id, or null. */
    public String productFor(String priceId) {
        for (Map.Entry<String, String> e : prices.entrySet()) if (e.getValue().equals(priceId)) return e.getKey();
        return null;
    }

    /** Checks the Paddle-Signature header (ts=...;h1=...): HMAC-SHA256 of "ts:body". */
    public boolean verify(byte[] rawBody, String header) {
        if (webhookSecret.isEmpty() || header == null) return false;
        String ts = null;
        java.util.List<String> sigs = new java.util.ArrayList<>();
        for (String part : header.split(";")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) continue;
            if (kv[0].equals("ts")) ts = kv[1];
            if (kv[0].equals("h1")) sigs.add(kv[1]);
        }
        if (ts == null || sigs.isEmpty()) return false;
        try {
            if (Math.abs(System.currentTimeMillis() / 1000 - Long.parseLong(ts)) > 300) return false;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((ts + ":").getBytes(StandardCharsets.UTF_8));
            byte[] expected = HexFormat.of().formatHex(mac.doFinal(rawBody)).getBytes(StandardCharsets.UTF_8);
            for (String s : sigs) {
                if (MessageDigest.isEqual(expected, s.getBytes(StandardCharsets.UTF_8))) return true;
            }
        } catch (Exception e) {
            log.warn("Paddle signature check failed", e);
        }
        return false;
    }

    /** A short-lived link to Paddle's customer portal, where members change or cancel their plan. */
    public String portalUrl(String customerId, String subscriptionId) {
        if (apiKey.isEmpty() || customerId == null || customerId.isEmpty()) return null;
        try {
            ObjectNode body = om.createObjectNode();
            if (subscriptionId != null && !subscriptionId.isEmpty()) body.putArray("subscription_ids").add(subscriptionId);
            String base = sandbox() ? "https://sandbox-api.paddle.com" : "https://api.paddle.com";
            HttpRequest req = HttpRequest.newBuilder(URI.create(base + "/customers/" + customerId + "/portal-sessions"))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 300) {
                log.warn("Paddle portal session failed: {} {}", res.statusCode(), res.body());
                return null;
            }
            JsonNode d = om.readTree(res.body()).path("data");
            return d.path("urls").path("general").path("overview").asText(null);
        } catch (Exception e) {
            log.warn("Paddle portal session failed", e);
            return null;
        }
    }
}
