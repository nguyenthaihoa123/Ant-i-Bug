package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.options.Cookie;

import java.util.List;

public final class AntStorage {
    private final AntPage page;
    AntStorage(AntPage page) { this.page = page; }

    public Store local() { return new Store("localStorage"); }
    public Store session() { return new Store("sessionStorage"); }

    public final class Store {
        private final String name;
        private Store(String name) { this.name = name; }
        public String get(String key) {
            return AntCore.measure(Kind.ACTION, "getItem", name, () -> (String)
                    page.playwrightPage().evaluate("key => " + name + ".getItem(key)", key));
        }
        public void set(String key, String value) {
            AntCore.run(Kind.ACTION, "setItem", name, () -> page.playwrightPage()
                    .evaluate("([key,value]) => " + name + ".setItem(key,value)", List.of(key, value)));
        }
        public void remove(String key) {
            AntCore.run(Kind.ACTION, "removeItem", name, () ->
                    page.playwrightPage().evaluate("key => " + name + ".removeItem(key)", key));
        }
        public void clear() {
            AntCore.run(Kind.ACTION, "clear", name, () -> page.playwrightPage().evaluate(name + ".clear()"));
        }
    }

    private BrowserContext context() { return page.playwrightPage().context(); }

    public List<Cookie> cookies() { return context().cookies(page.url()); }
    public String getCookie(String name) {
        return cookies().stream().filter(c -> c.name.equals(name)).map(c -> c.value).findFirst().orElse(null);
    }
    public void setCookie(String name, String value) {
        AntCore.run(Kind.ACTION, "setCookie", "page", () -> context().addCookies(List.of(
                new Cookie(name, value).setUrl(java.net.URI.create(page.url()).resolve("/").toString()))));
    }
    public void removeCookie(String name) {
        AntCore.run(Kind.ACTION, "removeCookie", "page", () -> {
            for (Cookie cookie : cookies()) {
                if (cookie.name.equals(name)) context().clearCookies(new BrowserContext.ClearCookiesOptions()
                        .setName(name).setDomain(cookie.domain).setPath(cookie.path));
            }
        });
    }
    public void clearCookies() { AntCore.run(Kind.ACTION, "clearCookies", "context", () -> context().clearCookies()); }
}
