package demo;

import ant.api.AntAPI;
import ant.api.AntApiFixture;
import ant.config.AntEnvironment;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public final class OrdersFixture implements AntApiFixture {
    private static final String PAGE = """
            <!doctype html><html lang="en"><meta charset="utf-8"><title>Orders</title>
            <label for="order-id">Order ID</label><input id="order-id">
            <button type="button" id="lookup">Look up</button>
            <output role="status" id="status"></output>
            <script>
            document.querySelector('#lookup').addEventListener('click', async () => {
                const id = document.querySelector('#order-id').value;
                const response = await fetch('/api/orders/' + encodeURIComponent(id));
                const order = await response.json();
                document.querySelector('#status').textContent = response.ok ? order.status : order.message;
            });
            </script></html>
            """;
    private HttpServer server;

    @Override public String name() {
        return "quickstart-orders";
    }

    @Override public AntAPI.Client create(AntEnvironment environment) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", request -> {
            try (request) {
                var path = request.getRequestURI().getPath();
                int status;
                String body;
                String contentType;
                switch (path) {
                    case "/" -> {
                        status = 200;
                        body = PAGE;
                        contentType = "text/html";
                    }
                    case "/api/orders/demo-100" -> {
                        status = 200;
                        body = "{\"id\":\"demo-100\",\"status\":\"READY\"}";
                        contentType = "application/json";
                    }
                    default -> {
                        status = 404;
                        body = "{\"code\":\"ORDER_NOT_FOUND\",\"message\":\"Order not found\"}";
                        contentType = "application/json";
                    }
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                request.getResponseHeaders().set("Content-Type", contentType + "; charset=utf-8");
                request.sendResponseHeaders(status, bytes.length);
                request.getResponseBody().write(bytes);
            }
        });
        server.start();
        String address = "http://127.0.0.1:" + server.getAddress().getPort();
        environment.set("ant.service.quickstart-orders.baseUrl", address);
        return AntAPI.at(address);
    }

    @Override public void close() {
        if (server != null) server.stop(0);
    }
}
