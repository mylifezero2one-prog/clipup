package controllers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Optional;
import java.util.function.Supplier;
import javax.inject.Inject;
import play.libs.Json;
import play.mvc.Controller;
import play.mvc.Http;
import play.mvc.Result;
import services.ApiException;
import services.DocStore;
import services.Store;

/** The JSON API the ClipUp page talks to. */
public class ApiController extends Controller {
    private static final String USER = "user";
    private static final String VERSION = "sv";
    private final Store store;

    @Inject
    public ApiController(Store store) {
        this.store = store;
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

    public Result adminAction(String action, Http.Request request) {
        return handle(() -> respond(request, store.act(user(request), origin(request), body(request), store.adminAction(action))));
    }

    public Result photo(String id) {
        DocStore.Photo p = store.photo(id);
        if (p == null) return notFound();
        return ok(p.data()).as(p.mime()).withHeader("Cache-Control", "public, max-age=31536000, immutable");
    }

    /** Signs the browser out if the account was deleted, and refreshes the session after a password change. */
    private static Result respond(Http.Request request, ObjectNode state) {
        if (!state.path("signedIn").asBoolean(false)) return ok(state).withNewSession();
        JsonNode sv = state.path("extra").path("sessionVersion");
        if (sv.isInt()) return ok(state).addingToSession(request, VERSION, String.valueOf(sv.asInt()));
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
        return proto.trim() + "://" + request.host();
    }

    private static JsonNode body(Http.Request request) {
        JsonNode b = request.body().asJson();
        return b != null ? b : Json.newObject();
    }

    private static ObjectNode signedOut() {
        ObjectNode o = Json.newObject();
        o.put("signedIn", false);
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
