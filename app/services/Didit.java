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
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** ID checks through Didit: the member scans an ID and takes a selfie on Didit's page. Turned on by DIDIT_* settings. */
@Singleton
public class Didit {
    private static final Logger log = LoggerFactory.getLogger(Didit.class);
    private static final String BASE = "https://verification.didit.me/v3/session/";

    public record Session(String id, String url) {}

    private final String apiKey;
    private final String workflowId;
    private final String webhookSecret;
    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    @Inject
    public Didit(Config config) {
        apiKey = get(config, "clipup.didit.apiKey");
        workflowId = get(config, "clipup.didit.workflowId");
        webhookSecret = get(config, "clipup.didit.webhookSecret");
        log.info(live() ? "clipup ID checks: Didit on" : "clipup ID checks: off");
    }

    private static String get(Config c, String key) {
        return c.hasPath(key) ? c.getString(key).trim() : "";
    }

    public boolean live() {
        return !apiKey.isEmpty() && !workflowId.isEmpty();
    }

    /** Starts a check and returns the page to send the member to, or null if Didit didn't answer. */
    public Session create(String vendorData, String callbackUrl) {
        try {
            ObjectNode body = om.createObjectNode();
            body.put("workflow_id", workflowId);
            body.put("vendor_data", vendorData);
            body.put("callback", callbackUrl);
            HttpRequest req = HttpRequest.newBuilder(URI.create(BASE))
                .timeout(Duration.ofSeconds(20))
                .header("x-api-key", apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 300) {
                log.warn("Didit session failed: {} {}", res.statusCode(), res.body());
                return null;
            }
            JsonNode j = om.readTree(res.body());
            return new Session(j.path("session_id").asText(""), j.path("url").asText(""));
        } catch (Exception e) {
            log.warn("Didit session failed", e);
            return null;
        }
    }

    /** The current result of a check: Approved, Declined, In Review, ... or null if unknown. */
    public String status(String sessionId) {
        if (sessionId == null || !sessionId.matches("[0-9a-fA-F-]{36}")) return null;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + sessionId + "/decision/"))
                .timeout(Duration.ofSeconds(20))
                .header("x-api-key", apiKey)
                .GET()
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 300) return null;
            return om.readTree(res.body()).path("status").asText(null);
        } catch (Exception e) {
            log.warn("Didit status failed", e);
            return null;
        }
    }

    /** Checks the X-Signature header: HMAC-SHA256 of the exact body bytes, and a recent X-Timestamp. */
    public boolean verify(byte[] rawBody, String signature, String timestamp) {
        if (webhookSecret.isEmpty() || signature == null || timestamp == null) return false;
        try {
            if (Math.abs(System.currentTimeMillis() / 1000 - Long.parseLong(timestamp.trim())) > 300) return false;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(webhookSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = HexFormat.of().formatHex(mac.doFinal(rawBody)).getBytes(StandardCharsets.UTF_8);
            return MessageDigest.isEqual(expected, signature.trim().getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            return false;
        }
    }
}
