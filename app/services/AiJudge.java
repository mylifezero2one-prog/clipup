package services;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The moderation agent: asks Claude (Anthropic's Messages API) to judge listings, profile photos,
 * reports and appeals against clipup's trading rules. Turned on by ANTHROPIC_API_KEY.
 */
@Singleton
public class AiJudge implements Judge {
    private static final Logger log = LoggerFactory.getLogger(AiJudge.class);

    static final String RULES = String.join("\n",
        "clipup is a site where people trade items, services and experiences (no money).",
        "NOT allowed: sexual or adult items or images; firearms, ammunition, explosives; illegal drugs;",
        "stolen, fake or counterfeit goods; weapons made to hurt people (switchblades, knuckle dusters, tasers,",
        "pepper spray); everyday or working knives. Also not allowed: scams, photos that clearly don't match",
        "the item, hateful or abusive content, personal data of others (phone numbers, addresses) in listings.",
        "Allowed with care: display or collectible swords and antique blades (the member confirmed this).",
        "Everything else is allowed, including services and experiences. Ordinary objects are fine.");

    private final String key;
    private final String model;
    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    @Inject
    public AiJudge(Config config) {
        this.key = config.hasPath("clipup.aiKey") ? config.getString("clipup.aiKey").trim() : "";
        String m = config.hasPath("clipup.aiModel") ? config.getString("clipup.aiModel").trim() : "";
        this.model = m.isEmpty() ? "claude-haiku-5-5" : m;
        log.info(live() ? "clipup moderation: AI agent on ({})" : "clipup moderation: AI agent off (rules only)", model);
    }

    @Override
    public boolean live() {
        return !key.isEmpty();
    }

    @Override
    public Verdict listing(String text, java.util.List<Photo> photos) {
        return ask("A member just posted or edited this listing. Decide if it can stay on clipup.\n"
            + "Use \"hide\" if it breaks a rule, \"suspend\" only for something seriously harmful or clearly a scam, "
            + "otherwise \"allow\". When unsure, allow. The listing may have several photos; judge all of them.\n\nLISTING:\n" + text, photos);
    }

    @Override
    public Verdict profilePhoto(Photo photo) {
        return ask("This is a member's new profile photo. Use \"hide\" if it is sexual, violent, hateful or otherwise "
            + "unsuitable for a public profile, otherwise \"allow\". Faces, pets, objects and logos are fine.", photo);
    }

    @Override
    public Verdict reports(String listing, Photo photo, String reports, String history) {
        return ask("Members reported this listing. Read the reports, look at the listing and the member's history, "
            + "and decide fairly. Reports can be wrong or unfair, so only act if the listing really breaks a rule.\n"
            + "\"allow\" = dismiss the reports, \"hide\" = hide the listing, \"suspend\" = suspend the member "
            + "(only for serious or repeated harm, or a clear scam).\n\nLISTING:\n" + listing
            + "\n\nREPORTS:\n" + reports + "\n\nMEMBER HISTORY:\n" + history, photo);
    }

    @Override
    public Verdict appeal(String listing, Photo photo, String hiddenReason, String history) {
        return ask("A listing was hidden and the member appealed. Review it again, strictly but fairly.\n"
            + "\"allow\" = restore the listing, \"hide\" = keep it hidden.\n\nREASON IT WAS HIDDEN:\n" + hiddenReason
            + "\n\nLISTING:\n" + listing + "\n\nMEMBER HISTORY:\n" + history, photo);
    }

    private Verdict ask(String task, Photo photo) {
        return ask(task, photo == null ? java.util.List.of() : java.util.List.of(photo));
    }

    private Verdict ask(String task, java.util.List<Photo> photos) {
        if (!live()) return Verdict.ALLOW;
        try {
            ObjectNode body = om.createObjectNode();
            body.put("model", model);
            body.put("max_tokens", 300);
            body.put("system", "You are the moderation agent for clipup.\n\nRULES:\n" + RULES
                + "\n\nReply with only a JSON object: {\"action\": \"allow\" | \"hide\" | \"suspend\", "
                + "\"reason\": \"one short sentence the member will read\"}");
            ArrayNode content = body.putArray("messages").addObject().put("role", "user").putArray("content");
            for (Photo photo : photos) {
                if (photo == null || photo.data() == null || photo.data().length == 0) continue;
                ObjectNode img = content.addObject().put("type", "image");
                img.putObject("source").put("type", "base64").put("media_type", photo.mime())
                    .put("data", Base64.getEncoder().encodeToString(photo.data()));
            }
            content.addObject().put("type", "text").put("text", task);
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.anthropic.com/v1/messages"))
                .timeout(Duration.ofSeconds(60))
                .header("x-api-key", key)
                .header("anthropic-version", "2023-06-01")
                .header("content-type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
                .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() >= 300) {
                log.warn("Moderation request failed: {} {}", res.statusCode(), res.body());
                return null; // try again later
            }
            String text = "";
            for (JsonNode c : om.readTree(res.body()).path("content")) {
                if ("text".equals(c.path("type").asText())) text += c.path("text").asText();
            }
            return parse(text);
        } catch (Exception e) {
            log.warn("Moderation request failed", e);
            return null;
        }
    }

    /** Reads the agent's JSON answer. Anything unexpected counts as "allow". */
    static Verdict parse(String text) {
        try {
            int a = text.indexOf('{'), b = text.lastIndexOf('}');
            if (a < 0 || b < a) return Verdict.ALLOW;
            JsonNode j = new ObjectMapper().readTree(text.substring(a, b + 1));
            String action = j.path("action").asText("allow").toLowerCase();
            if (!action.equals("hide") && !action.equals("suspend")) action = "allow";
            String reason = j.path("reason").asText("");
            if (reason.length() > 200) reason = reason.substring(0, 200);
            return new Verdict(action, reason);
        } catch (Exception e) {
            return Verdict.ALLOW;
        }
    }
}
