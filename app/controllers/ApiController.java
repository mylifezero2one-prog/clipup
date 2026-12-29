package controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Optional;
import java.util.function.Supplier;
import javax.inject.Inject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.libs.Json;
import play.mvc.BodyParser;
import play.mvc.Controller;
import play.mvc.Http;
import play.mvc.Result;
import services.ApiException;
import services.Didit;
import services.DocStore;
import services.GoogleAuth;
import services.Mailer;
import services.Paddle;
import services.Safepay;
import services.Places;
import services.Store;

/** The JSON API the clipup page talks to, plus the webhooks Paddle and Didit call. */
public class ApiController extends Controller {
    private static final Logger log = LoggerFactory.getLogger(ApiController.class);
    private static final String USER = "user";
    private static final String VERSION = "sv";
    private final Store store;
    private final GoogleAuth google;
    private final Paddle paddle;
    private final Safepay safepay;
    private final Didit didit;
    private final Mailer mailer;
    private final Places places;
    private final ObjectMapper om = new ObjectMapper();

    @Inject
    public ApiController(Store store, GoogleAuth google, Paddle paddle, Didit didit, Mailer mailer, Places places, Safepay safepay) {
        this.safepay = safepay;
        this.places = places;
        this.store = store;
        this.google = google;
        this.paddle = paddle;
        this.didit = didit;
        this.mailer = mailer;
    }

    public Result state(Http.Request request) {
        Optional<String> name = signedIn(request);
        if (name.isEmpty()) return ok(signedOut()).withNewSession();
        return handle(() -> ok(store.state(name.get())));
    }

    public Result signup(Http.Request request) {
        return handle(() -> {
            Store.Login l = store.signup(body(request), origin(request));
            return ok(store.state(l.name())).withSession(session(l));
        });
    }

    public Result login(Http.Request request) {
        return handle(() -> {
            Store.Login l = store.login(body(request));
            return ok(store.state(l.name())).withSession(session(l));
        });
    }

    /** "Continue with Google": the page sends the token from Google's button. */
    public Result google(Http.Request request) {
        return handle(() -> {
            GoogleAuth.Person p = google.check(body(request).path("credential").asText(""));
            if (p == null) throw new ApiException("Google sign-in didn't work. Please try again.");
            Store.Login l = store.google(p);
            return ok(store.state(l.name())).withSession(session(l));
        });
    }

    public Result logout(Http.Request request) {
        return ok(signedOut()).withNewSession();
    }

    public Result forgot(Http.Request request) {
        return handle(() -> {
            store.forgot(body(request), origin(request));
            return ok(message("If that account exists, we've emailed it a link to reset the password."));
        });
    }

    public Result reset(Http.Request request) {
        return handle(() -> {
            store.reset(body(request));
            return ok(message("Password changed. Sign in with your new password.")).withNewSession();
        });
    }

    public Result verifyEmail(Http.Request request) {
        return handle(() -> {
            store.verifyEmail(body(request));
            return ok(message("Thanks! Your email is confirmed."));
        });
    }

    public Result doAction(String action, Http.Request request) {
        return handle(() -> respond(request, store.act(user(request), origin(request), body(request), store.action(action))));
    }

    public Result offerAction(String id, String action, Http.Request request) {
        return handle(() -> respond(request, store.act(user(request), origin(request), body(request), store.offerAction(id, action))));
    }

    public Result photo(String id) {
        DocStore.Photo p = store.photo(id);
        if (p == null) return notFound();
        return ok(p.data()).as(p.mime()).withHeader("Cache-Control", "public, max-age=31536000, immutable");
    }

    // ---------- ID check ----------

    /** The area name (e.g. "Gulberg, Lahore") for the position from "Use my current location". */
    public Result place(Http.Request request) {
        return handle(() -> {
            user(request);
            JsonNode b = body(request);
            double lat = b.path("lat").asDouble(999), lng = b.path("lng").asDouble(999);
            ObjectNode o = Json.newObject();
            o.put("label", places.name(lat, lng));
            return ok(o);
        });
    }

    /** Starts a paid ID check and returns Didit's page to send the member to. */
    public Result idStart(Http.Request request) {
        return handle(() -> {
            if (!didit.live()) throw new ApiException("ID checks aren't available yet.");
            String name = user(request);
            String vendor = store.reserveIdCheck(name);
            Didit.Session s = didit.create(vendor, mailer.baseUrl(origin(request)) + "/#idcheck");
            if (s == null || s.url().isEmpty()) {
                store.refundIdCheck(name);
                throw new ApiException(502, "The ID check couldn't start. Your attempt wasn't used. Please try again.");
            }
            store.idSessionStarted(name, s.id());
            ObjectNode o = Json.newObject();
            o.put("url", s.url());
            return ok(o);
        });
    }

    /** After the member comes back from Didit: asks Didit for the result. */
    public Result idRefresh(Http.Request request) {
        return handle(() -> {
            String name = user(request);
            String session = store.idSession(name);
            if (didit.live() && !session.isEmpty()) store.idResult(name, session, didit.status(session));
            return ok(store.state(name));
        });
    }

    @BodyParser.Of(BodyParser.Bytes.class)
    public Result diditWebhook(Http.Request request) {
        byte[] raw = request.body().asBytes().toArray();
        if (!didit.verify(raw, request.header("X-Signature").orElse(null), request.header("X-Timestamp").orElse(null))) {
            return unauthorized();
        }
        try {
            JsonNode j = om.readTree(raw);
            store.idResult(j.path("vendor_data").asText(""), j.path("session_id").asText(""), j.path("status").asText(null));
        } catch (Exception e) {
            log.warn("Didit webhook could not be read", e);
        }
        return ok();
    }

    // ---------- payments ----------

    @BodyParser.Of(BodyParser.Bytes.class)
    public Result paddleWebhook(Http.Request request) {
        byte[] raw = request.body().asBytes().toArray();
        if (!paddle.verify(raw, request.header("Paddle-Signature").orElse(null))) return unauthorized();
        try {
            store.paddleEvent(om.readTree(raw));
        } catch (ApiException e) {
            return status(500);
        } catch (Exception e) {
            log.warn("Paddle webhook could not be read", e);
        }
        return ok();
    }

    /** A link to Paddle's page where members change, cancel or update payment for their plan. */
    public Result managePlan(Http.Request request) {
        return handle(() -> {
            String[] ids = store.paddleIds(user(request));
            String url = paddle.portalUrl(ids[0], ids[1]);
            if (url == null) throw new ApiException(502, "The plan page couldn't open. Please try again in a minute.");
            ObjectNode o = Json.newObject();
            o.put("url", url);
            return ok(o);
        });
    }

    /** Starts a payment and returns Safepay's page to send the member to. */
    public Result payStart(Http.Request request) {
        return handle(() -> {
            ObjectNode o = Json.newObject();
            o.put("url", store.startPayment(user(request), body(request).path("product").asText(""), origin(request)));
            return ok(o);
        });
    }

    /** After the member comes back from Safepay: asks Safepay whether the payment went through. */
    public Result payCheck(Http.Request request) {
        return handle(() -> {
            String name = user(request);
            store.askSafepay(name);
            return ok(store.state(name));
        });
    }

    /** Temporary, test mode only: opens Safepay's test checkout without an account. */
    public Result tryCheckout(String kind) {
        try {
            String url = store.tryCheckout(kind);
            if (kind.equals("plan")) return url == null ? notFound() : ok(url);
            return url == null ? notFound() : redirect(url).withHeader("Referrer-Policy", "no-referrer");
        } catch (Exception e) {
            return status(502, e.getMessage());
        }
    }

    /** Stops a Safepay plan renewing. */
    public Result cancelPlan(Http.Request request) {
        return handle(() -> {
            String name = user(request);
            store.cancelPlan(name);
            return ok(store.state(name));
        });
    }

    @BodyParser.Of(BodyParser.Bytes.class)
    public Result safepayWebhook(Http.Request request) {
        byte[] raw = request.body().asBytes().toArray();
        if (!safepay.verify(raw, request.header("X-SFPY-SIGNATURE").orElse(null))) {
            log.warn("Safepay message refused: the signature didn't match");
            return unauthorized();
        }
        try {
            JsonNode e = om.readTree(raw);
            log.info("Safepay message: {}", e.path("type").asText("unknown"));
            store.safepayEvent(e);
        } catch (ApiException e) {
            return status(500); // not saved: Safepay sends it again
        } catch (Exception e) {
            log.warn("Safepay message could not be read", e);
        }
        return ok();
    }

    // ---------- helpers ----------

    /** Signs the browser out if the account was deleted, and refreshes the session after a password change or rename. */
    private Result respond(Http.Request request, ObjectNode state) {
        if (!state.path("signedIn").asBoolean(false)) return ok(signedOut()).withNewSession();
        JsonNode x = state.path("extra");
        if (x.path("renamed").isTextual()) return ok(state).addingToSession(request, USER, x.path("renamed").asText());
        if (x.path("sessionVersion").isInt()) return ok(state).addingToSession(request, VERSION, String.valueOf(x.path("sessionVersion").asInt()));
        return ok(state);
    }

    private Optional<String> signedIn(Http.Request request) {
        Optional<String> name = request.session().get(USER);
        if (name.isEmpty()) return Optional.empty();
        int version;
        try {
            version = Integer.parseInt(request.session().get(VERSION).orElse("0"));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        return store.valid(name.get(), version) ? name : Optional.empty();
    }

    private String user(Http.Request request) {
        return signedIn(request).orElseThrow(() -> new ApiException(401, "Please sign in."));
    }

    private static Http.Session session(Store.Login l) {
        return new Http.Session(java.util.Map.of(USER, l.name(), VERSION, String.valueOf(l.version())));
    }

    /** The site's address as the browser sees it. APP_URL overrides this for emails. */
    private static String origin(Http.Request request) {
        String proto = request.header("X-Forwarded-Proto").orElse(request.secure() ? "https" : "http");
        if (proto.contains(",")) proto = proto.substring(0, proto.indexOf(','));
        String host = request.header("X-Forwarded-Host").orElse(request.host());
        if (host.contains(",")) host = host.substring(0, host.indexOf(','));
        return proto.trim() + "://" + host.trim();
    }

    private static JsonNode body(Http.Request request) {
        JsonNode b = request.body().asJson();
        return b != null ? b : Json.newObject();
    }

    /** What a signed-out visitor's page needs: whether "Continue with Google" is available. */
    private ObjectNode signedOut() {
        ObjectNode o = Json.newObject();
        o.put("signedIn", false);
        o.put("google", google.live() ? google.clientId() : "");
        return o;
    }

    private static ObjectNode message(String text) {
        ObjectNode o = Json.newObject();
        o.put("message", text);
        return o;
    }

    private static Result handle(Supplier<Result> work) {
        try {
            return work.get();
        } catch (ApiException e) {
            ObjectNode err = Json.newObject();
            err.put("error", e.getMessage());
            return status(e.status, err);
        }
    }
}
