package ant.web;

import ant.api.AntRequest;
import ant.api.AntResponse;
import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.options.Cookie;
import com.microsoft.playwright.options.SameSiteAttribute;

import java.net.HttpCookie;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;

/** Explicitly transfer named cookies for one origin within the current case. */
public final class AntCookieBridge {
    private final AntWebContext web;
    private final URI origin;
    private final Set<String> names;

    public AntCookieBridge(AntWebContext web, String origin, String... names) {
        this.web = web;
        this.origin = URI.create(origin).resolve("/");
        this.names = Set.of(names);
        if (this.names.isEmpty() || this.origin.getHost() == null ||
                !Set.of("http", "https").contains(this.origin.getScheme()) || this.origin.getUserInfo() != null)
            throw new IllegalArgumentException("Supply an HTTP origin and explicit cookie names");
    }

    private void check(URI uri) {
        if (!origin.equals(uri.resolve("/"))) throw new IllegalArgumentException("Cookie origin mismatch");
    }

    public int toWeb(AntResponse response) {
        check(response.uri());
        return AntCore.measure(Kind.ACTION, "cookiesToWeb", "session", () -> {
            int count = 0;
            for (String header : response.headers().allValues("Set-Cookie")) {
                for (HttpCookie cookie : HttpCookie.parse(header)) {
                    if (!names.contains(cookie.getName())) continue;
                    if (cookie.getDomain() != null && !cookie.getDomain().equalsIgnoreCase(origin.getHost()))
                        throw new IllegalArgumentException("Expected a cookie scoped to the configured host");
                    if (cookie.getSecure() && !"https".equals(origin.getScheme()))
                        throw new IllegalArgumentException("Secure cookie on HTTP");
                    String path = cookie.getPath();
                    if (path == null || !path.startsWith("/")) {
                        String source = response.uri().getRawPath();
                        int slash = source.lastIndexOf('/');
                        path = slash <= 0 ? "/" : source.substring(0, slash);
                    }
                    if (cookie.getMaxAge() == 0) {
                        web.playwrightContext().clearCookies(new BrowserContext.ClearCookiesOptions()
                                .setName(cookie.getName()).setDomain(origin.getHost()).setPath(path));
                        continue;
                    }
                    Cookie target = new Cookie(cookie.getName(), cookie.getValue()).setDomain(origin.getHost())
                            .setPath(path).setSecure(cookie.getSecure()).setHttpOnly(cookie.isHttpOnly());
                    if (cookie.getMaxAge() > 0) target.setExpires((double) Instant.now().getEpochSecond() + cookie.getMaxAge());
                    for (String attr : header.split(";")) {
                        String[] pair = attr.strip().split("=", 2);
                        if (pair.length == 2 && pair[0].equalsIgnoreCase("SameSite"))
                            target.setSameSite(SameSiteAttribute.valueOf(pair[1].strip().toUpperCase(Locale.ROOT)));
                    }
                    web.playwrightContext().addCookies(List.of(target));
                    count++;
                }
            }
            return count;
        });
    }

    public AntRequest toApi(AntRequest request) {
        check(request.uri());
        return AntCore.measure(Kind.ACTION, "cookiesToApi", "session", () -> {
            var header = new StringJoiner("; ");
            for (Cookie cookie : web.playwrightContext().cookies(request.uri().toString())) {
                if (names.contains(cookie.name)) header.add(cookie.name + "=" + cookie.value);
            }
            if (header.length() == 0) throw new IllegalStateException("No matching browser cookies");
            return request.header("Cookie", header.toString());
        });
    }
}
