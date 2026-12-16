package services;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.typesafe.config.Config;
import java.security.Security;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.inject.Inject;
import javax.inject.Singleton;
import models.PushSub;
import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Sends pop-up notifications to phones and computers (Web Push), using
 * github.com/web-push-libs/webpush-java. Turn it on with VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY.
 * Until then, nothing is sent.
 */
@Singleton
public class Pusher {
    private static final Logger log = LoggerFactory.getLogger(Pusher.class);
    /** A Pusher that never sends, for tests and local runs. */
    public static final Pusher OFF = new Pusher("", "", "");

    private final String publicKey;
    private final PushService service;
    private final ObjectMapper om = new ObjectMapper();
    private final ExecutorService pool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "clipup-push");
        t.setDaemon(true);
        return t;
    });

    @Inject
    public Pusher(Config config) {
        this(get(config, "clipup.vapidPublic"), get(config, "clipup.vapidPrivate"), get(config, "clipup.vapidSubject"));
    }

    private Pusher(String pub, String priv, String subject) {
        PushService s = null;
        if (!pub.isEmpty() && !priv.isEmpty()) {
            try {
                if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) Security.addProvider(new BouncyCastleProvider());
                s = new PushService(pub, priv, subject.isEmpty() ? "mailto:hello@clipup.org" : subject);
            } catch (Exception e) {
                log.warn("Push notifications are off: the VAPID keys could not be read ({})", e.toString());
            }
        }
        this.service = s;
        this.publicKey = s == null ? "" : pub;
    }

    private static String get(Config c, String key) {
        return c.hasPath(key) ? c.getString(key).trim() : "";
    }

    /** The public key browsers need to subscribe, or "" when push is off. */
    public String publicKey() {
        return publicKey;
    }

    public boolean live() {
        return service != null;
    }

    /**
     * Sends one notification to each of a member's devices, in the background.
     * Devices that have unsubscribed or expired are passed to {@code gone} so they can be forgotten.
     */
    public void send(List<PushSub> subs, String title, String body, String url, String tag, Consumer<PushSub> gone) {
        if (service == null || subs == null || subs.isEmpty()) return;
        ObjectNode j = om.createObjectNode();
        j.put("title", title);
        j.put("body", body);
        j.put("url", url);
        j.put("tag", tag);
        String payload = j.toString();
        for (PushSub s : List.copyOf(subs)) {
            pool.execute(() -> {
                try {
                    HttpResponse r = service.send(new Notification(s.endpoint, s.p256dh, s.auth, payload), Encoding.AES128GCM);
                    int code = r.getStatusLine().getStatusCode();
                    if (code == 404 || code == 410) gone.accept(s);
                    else if (code >= 400) log.warn("Push to {} failed with {}", host(s.endpoint), code);
                } catch (Exception e) {
                    log.warn("Push to {} failed: {}", host(s.endpoint), e.toString());
                }
            });
        }
    }

    private static String host(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (Exception e) {
            return "?";
        }
    }
}
