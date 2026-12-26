package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.*;
import java.net.URI;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Page-scoped subscriptions. Close each registration to restore previous routes/listeners. */
public final class AntNetwork {
    private final AntPage page;
    AntNetwork(AntPage page) { this.page = page; }

    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    private static boolean matches(Request request, String method, String path) {
        return method.equalsIgnoreCase(request.method()) && path.equals(URI.create(request.url()).getPath());
    }

    public Response waitForResponse(String method, String path, Runnable trigger) {
        return waitForResponse(r -> matches(r.request(), method, path), trigger);
    }

    public Response waitForResponse(Predicate<Response> match, Runnable trigger) {
        return page.waitUntil().forResponse(match, trigger);
    }

    public Request waitForRequest(String method, String path, Runnable trigger) {
        return page.waitUntil().forRequest(r -> matches(r, method, path), trigger);
    }

    public Registration onRequest(Consumer<Request> handler) {
        Page tab = page.playwrightPage();
        tab.onRequest(handler);
        return () -> tab.offRequest(handler);
    }

    public Registration onResponse(Consumer<Response> handler) {
        Page tab = page.playwrightPage();
        tab.onResponse(handler);
        return () -> tab.offResponse(handler);
    }

    public Registration route(String pattern, Consumer<Route> handler) {
        Page tab = page.playwrightPage();
        AntCore.run(Kind.ACTION, "registerRoute", "page", () -> tab.route(pattern, handler));
        return () -> tab.unroute(pattern, handler);
    }

    public Registration mockJson(String pattern, int status, String json) {
        return route(pattern, route -> route.fulfill(new Route.FulfillOptions()
                .setContentType("application/json; charset=utf-8").setStatus(status).setBody(json)));
    }

    public Registration block(String pattern) { return route(pattern, Route::abort); }
}
