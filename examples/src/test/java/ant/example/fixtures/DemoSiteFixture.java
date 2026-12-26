package ant.example.fixtures;

import ant.web.AntWebContext;
import ant.web.AntWebFixture;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Route;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class DemoSiteFixture implements AntWebFixture {
    static final String ORIGIN = "https://ant-login.test";

    private final ObjectMapper json = new ObjectMapper();
    private final String loginHtml;
    private final Map<String, String> accounts;

    public DemoSiteFixture() throws IOException {
        loginHtml = readResource("/demo/login.html");
        Map<String, String> demoAccounts = json.readerForMapOf(String.class)
                .readValue(readResource("/demo/accounts.json"));
        accounts = Map.copyOf(demoAccounts);
    }

    @Override
    public void install(AntWebContext context) {
        context.playwrightContext().route(ORIGIN + "/**", route -> {
            switch (URI.create(route.request().url()).getPath()) {
                case "/login" -> route.fulfill(new Route.FulfillOptions()
                        .setContentType("text/html; charset=utf-8").setBody(loginHtml));
                case "/api/login" -> {
                    String authenticatedAccount = authenticate(route.request());
                    route.fulfill(new Route.FulfillOptions()
                            .setStatus(authenticatedAccount == null ? 401 : 200)
                            .setContentType("application/json")
                            .setBody(authenticatedAccount == null ? "{}" : authenticatedAccount));
                }
                default -> route.fulfill(new Route.FulfillOptions().setStatus(404));
            }
        });
    }

    @Override
    public Map<String, java.util.function.Consumer<AntWebContext>> sessions() {
        return Map.of("demo", context -> {
            var account = accounts.entrySet().iterator().next();
            context.page(ant.example.pages.LoginPage.class)
                    .inputEmail(account.getKey())
                    .inputPassword(account.getValue())
                    .submit()
                    .expectSignedInAs(account.getKey());
        });
    }

    private String authenticate(Request request) {
        String body = request.postData();
        if (!request.method().equals("POST") || body == null || body.isBlank()) {
            return null;
        }
        try {
            var credentials = json.readTree(body);
            String email = credentials.path("email").textValue();
            String password = credentials.path("password").textValue();
            if (email == null || password == null || !password.equals(accounts.get(email))) {
                return null;
            }
            return json.writeValueAsString(Map.of("email", email));
        } catch (JsonProcessingException invalidJson) {
            return null;
        }
    }

    private static String readResource(String path) throws IOException {
        try (var input = DemoSiteFixture.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new FileNotFoundException(path);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
