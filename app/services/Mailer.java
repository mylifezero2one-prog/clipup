package services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends ClipUp's emails through Brevo (free plan: 300 emails a day).
 * Turn it on by setting BREVO_API_KEY, MAIL_FROM and APP_URL. Until then, emails are not sent:
 * they are only written to the server log.
 */
@Singleton
public class Mailer {
    private static final Logger log = LoggerFactory.getLogger(Mailer.class);

    public record Mail(String to, String subject, String text, long at) {}

    private final String apiKey;
    private final String from;
    private final String baseUrl;
    private final String ownerEmail;
    private final Deque<Mail> outbox = new ArrayDeque<>();
    private final ObjectMapper om = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "clipup-mailer");
        t.setDaemon(true);
        return t;
    });

    @Inject
    public Mailer(Config config) {
        this.apiKey = get(config, "clipup.brevoKey");
        this.from = get(config, "clipup.mailFrom");
        this.baseUrl = get(config, "clipup.baseUrl").replaceAll("/+$", "");
        this.ownerEmail = get(config, "clipup.ownerEmail");
        log.info(live() ? "ClipUp email: sending through Brevo as {}" : "ClipUp email: not connected (emails go to the log{})",
            live() ? from : "");
    }

    private static String get(Config c, String key) {
        return c.hasPath(key) ? c.getString(key).trim() : "";
    }

    /** True when emails really go out. */
    public boolean live() {
        return !apiKey.isEmpty() && !from.isEmpty() && !baseUrl.isEmpty();
    }

    /** The site's address for links in emails. Uses APP_URL when set. */
    public String baseUrl(String fromRequest) {
        return baseUrl.isEmpty() ? fromRequest : baseUrl;
    }

    /** Where the weekly summary goes (OWNER_EMAIL). */
    public String ownerEmail() {
        return ownerEmail;
    }

    public synchronized List<Mail> recent() {
        return new ArrayList<>(outbox);
    }

    public void send(String to, String subject, String text) {
        if (to == null || to.isEmpty()) return;
        synchronized (this) {
            outbox.addFirst(new Mail(to, subject, text, System.currentTimeMillis()));
            while (outbox.size() > 30) outbox.removeLast();
        }
        if (!live()) {
            log.info("Email (not sent, no email service connected) to {}: {}\n{}", to, subject, text);
            return;
        }
        pool.submit(() -> {
            try {
                ObjectNode body = om.createObjectNode();
                body.putObject("sender").put("name", "clipup").put("email", from);
                body.putArray("to").addObject().put("email", to);
                body.put("subject", subject);
                body.put("textContent", text);
                HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/smtp/email"))
                    .timeout(Duration.ofSeconds(20))
                    .header("api-key", apiKey)
                    .header("accept", "application/json")
                    .header("content-type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(om.writeValueAsString(body)))
                    .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() >= 300) log.warn("Brevo refused the email to {}: {} {}", to, res.statusCode(), res.body());
            } catch (Exception e) {
                log.warn("Could not send email to {}", to, e);
            }
        });
    }
}
