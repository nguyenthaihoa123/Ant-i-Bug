package ant.api;

import ant.config.AntEnvironment;
import ant.core.AntCore;
import java.util.*;

public final class AntApiFixtures implements AutoCloseable {
    private final Map<String,AntApiFixture> factories = new HashMap<>();
    private final Map<String,AntAPI.Client> clients = new HashMap<>();
    private final Deque<AntApiFixture> opened = new ArrayDeque<>();

    private AntApiFixtures() {}
    public static AntApiFixtures current() { return AntCore.service(AntApiFixtures.class, AntApiFixtures::new); }
    public void register(AntApiFixture factory) {
        opened.push(factory);
        String name = factory.name();
        if (name == null || name.isBlank() || factories.putIfAbsent(name, factory) != null)
            throw new IllegalArgumentException("Invalid or duplicate AntApiFixture name: " + name);
    }

    AntAPI.Client client(String name) {
        if (clients.containsKey(name)) return clients.get(name);
        var factory = factories.get(name);
        var env = AntEnvironment.current();
        try {
            var client = factory == null ? AntAPI.at(env.service(name))
                    .timeout(AntCore.config().getDuration("ant.api.timeoutMs", 15000)) : factory.create(env);
            clients.put(name, Objects.requireNonNull(client));
            return client;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot initialize API service " + name, e);
        }
    }

    @Override public void close() throws Exception {
        Exception failure = null;
        while (!opened.isEmpty()) {
            try { opened.pop().close(); }
            catch (Exception e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        clients.clear();
        factories.clear();
        if (failure != null) throw failure;
    }
}
