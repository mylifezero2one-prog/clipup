package services;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import com.typesafe.config.Config;
import java.util.List;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** "Continue with Google": checks the token Google's button gives the page. Turned on by GOOGLE_CLIENT_ID. */
@Singleton
public class GoogleAuth {
    private static final Logger log = LoggerFactory.getLogger(GoogleAuth.class);

    public record Person(String sub, String email, boolean emailVerified, String name) {}

    private final String clientId;
    private final GoogleIdTokenVerifier verifier;

    @Inject
    public GoogleAuth(Config config) {
        clientId = config.hasPath("clipup.googleClientId") ? config.getString("clipup.googleClientId").trim() : "";
        verifier = clientId.isEmpty() ? null
            : new GoogleIdTokenVerifier.Builder(new NetHttpTransport(), GsonFactory.getDefaultInstance())
                .setAudience(List.of(clientId)).build();
        log.info(live() ? "clipup Google sign-in: on" : "clipup Google sign-in: off");
    }

    public boolean live() {
        return verifier != null;
    }

    public String clientId() {
        return clientId;
    }

    /** The person behind a Google ID token, or null if the token isn't valid. */
    public Person check(String idToken) {
        if (verifier == null || idToken == null || idToken.isEmpty()) return null;
        try {
            GoogleIdToken token = verifier.verify(idToken);
            if (token == null) return null;
            GoogleIdToken.Payload p = token.getPayload();
            Object name = p.get("name");
            return new Person(p.getSubject(), p.getEmail() == null ? "" : p.getEmail(),
                Boolean.TRUE.equals(p.getEmailVerified()), name == null ? "" : name.toString());
        } catch (Exception e) {
            log.warn("Google sign-in check failed", e);
            return null;
        }
    }
}
