package ant.example.orders;

import ant.api.*;
import ant.config.AntEnvironment;
import ant.database.AntDatabase;
import java.util.UUID;

/** Only provision the local server and database if a case requests the orders service. */
public final class OrdersFixture implements AntApiFixture {
    private AntDatabase db;
    private OrderServer server;

    @Override public String name() { return "demo-orders"; }

    @Override public AntAPI.Client create(AntEnvironment environment) throws Exception {
        environment.set("ant.db.demo-orders.url", "jdbc:h2:mem:orders_" + UUID.randomUUID());
        db = AntDatabase.named(name());
        db.update("CREATE TABLE orders (id VARCHAR PRIMARY KEY, product VARCHAR NOT NULL, quantity INT NOT NULL, status VARCHAR NOT NULL)");
        server = new OrderServer(db);
        environment.set("ant.service.demo-orders.baseUrl", server.url());
        var client = AntAPI.at(environment.service(name()))
                .timeout(ant.core.AntCore.config().getDuration("ant.api.timeoutMs", 15000));
        var tokens = AntTokenManager.clientCredentials(client, "/oauth/token", "demo", "fixture", "orders");
        return client.auth(tokens);
    }

    @Override public void close() {
        try {
            if (server != null) server.close();
        } finally {
            if (db != null) db.close();
        }
    }
}
