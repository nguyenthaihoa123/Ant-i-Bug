package ant.example.orders;

import com.fasterxml.jackson.databind.ObjectMapper;
import ant.database.AntDatabase;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.UUID;

/** Disposable HTTP service backed by a dedicated H2 database for each invocation. */
final class OrderServer implements AutoCloseable {
    record Order(String id, String product, int quantity, String status) {}
    private final HttpServer server;
    private final ObjectMapper json = new ObjectMapper();
    private final String token = UUID.randomUUID().toString();
    private final AntDatabase db;
    private final String session = UUID.randomUUID().toString();
    private final String confirmation = UUID.randomUUID().toString();

    OrderServer(AntDatabase db) throws IOException {
        this.db = db;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    private boolean hasCookie(HttpExchange request, String name, String value) {
        return request.getRequestHeaders().getOrDefault("Cookie", java.util.List.of()).stream()
                .flatMap(line -> java.util.Arrays.stream(line.split(";")))
                .anyMatch(part -> part.strip().equals(name + "=" + value));
    }

    private Order find(String id) {
        var rows = db.query("SELECT * FROM orders WHERE id = ?", id);
        if (rows.isEmpty()) return null;
        var row = rows.getFirst();
        return new Order(id, (String) row.get("product"), (Integer) row.get("quantity"), (String) row.get("status"));
    }

    private synchronized void handle(HttpExchange request) throws IOException {
        try (request) {
            String path = request.getRequestURI().getPath();
            String method = request.getRequestMethod();
            if (method.equals("GET") && path.equals("/")) {
                try (var html = getClass().getResourceAsStream("/demo/order.html")) {
                    send(request, 200, "text/html", html.readAllBytes());
                }
                return;
            }
            if (path.equals("/oauth/token") && method.equals("POST")) {
                String basic = "Basic " + java.util.Base64.getEncoder().encodeToString(
                        "demo:fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                if (!basic.equals(request.getRequestHeaders().getFirst("Authorization"))) {
                    reply(request, 401, Map.of("error", "Invalid client"));
                } else {
                    reply(request, 200, Map.of("access_token", token, "expires_in", 300));
                }
                return;
            }
            if (path.startsWith("/ui/") && !hasCookie(request, "order_session", session)) {
                reply(request, 401, Map.of("error", "Missing web session"));
                return;
            }
            if (path.startsWith("/api/") && !("Bearer " + token).equals(request.getRequestHeaders().getFirst("Authorization"))) {
                reply(request, 401, Map.of("error", "Unauthorized"));
                return;
            }
            String[] parts = path.split("/");
            Order order = parts.length >= 4 ? find(parts[3]) : null;
            if (method.equals("POST") && path.equals("/api/orders")) {
                var body = json.readTree(request.getRequestBody());
                order = new Order(body.path("id").asText(), body.path("product").asText(), body.path("quantity").asInt(), "PENDING");
                db.update("INSERT INTO orders(id, product, quantity, status) VALUES (?, ?, ?, ?)",
                        order.id(), order.product(), order.quantity(), order.status());
                request.getResponseHeaders().add("Set-Cookie", "order_session=" + session + "; Path=/; HttpOnly; SameSite=Lax");
                reply(request, 201, order);
            } else if (order != null && method.equals("GET") &&
                    (path.equals("/api/orders/" + order.id()) || path.equals("/ui/orders/" + order.id()))) {
                if (path.startsWith("/api/") && order.status().equals("CONFIRMED")
                        && !hasCookie(request, "order_confirmed", confirmation)) {
                    reply(request, 403, Map.of("error", "Confirmation cookie required"));
                    return;
                }
                reply(request, 200, order);
            } else if (order != null && method.equals("POST") && path.equals("/ui/orders/" + order.id() + "/confirm")
                    && url().equals(request.getRequestHeaders().getFirst("Origin"))) {
                String id = order.id();
                db.transaction(tx -> tx.update("UPDATE orders SET status = ? WHERE id = ?", "CONFIRMED", id));
                request.getResponseHeaders().add("Set-Cookie", "order_confirmed=" + confirmation + "; Path=/; HttpOnly; SameSite=Lax");
                reply(request, 200, find(id));
            } else reply(request, 404, Map.of("error", "Not found"));
        }
    }

    private void reply(HttpExchange exchange, int status, Object data) throws IOException {
        send(exchange, status, "application/json", json.writeValueAsBytes(data));
    }

    private static void send(HttpExchange exchange, int status, String type, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", type + "; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    @Override public void close() { server.stop(0); }
}
