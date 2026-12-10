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
import services.Store;

/** The JSON API the ClipUp page talks to. */
public class ApiController extends Controller {
    private static final String KEY = "user";
    private final Store store;

    @Inject
    public ApiController(Store store) {
        this.store = store;
    }

    public Result state(Http.Request request) {
        Optional<String> name = request.session().get(KEY);
        if (name.isEmpty() || !store.exists(name.get())) {
            return ok(signedOut()).removingFromSession(request, KEY);
        }
        return handle(() -> ok(store.state(name.get())));
    }

    public Result signup(Http.Request request) {
        return handle(() -> {
            String name = store.signup(body(request));
            return ok(store.state(name)).addingToSession(request, KEY, name);
        });
    }

    public Result login(Http.Request request) {
        return handle(() -> {
            String name = store.login(body(request));
            return ok(store.state(name)).addingToSession(request, KEY, name);
        });
    }

    public Result logout(Http.Request request) {
        return ok(signedOut()).withNewSession();
    }

    public Result doAction(String action, Http.Request request) {
        return handle(() -> ok(store.act(user(request), body(request), store.action(action))));
    }

    public Result offerAction(String id, String action, Http.Request request) {
        return handle(() -> ok(store.act(user(request), body(request), store.offerAction(id, action))));
    }

    private static String user(Http.Request request) {
        return request.session().get(KEY).orElseThrow(() -> new ApiException(401, "Please sign in."));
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
