package ant.api;

import ant.config.AntConfig;
import ant.config.AntEnvironment;
import ant.core.AntCore;
import ant.data.AntDataContext;
import ant.data.AntDataMapping;
import java.time.*;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TokenAndMappingTest {
    static class TestClock extends Clock {
        Instant now = Instant.EPOCH;
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    }

    @Test void refreshesOnceBeforeExpiry() {
        var clock = new TestClock();
        var counter = new AtomicInteger();
        var tokens = new AntTokenManager(() -> new AntTokenManager.Token(
                "demo-" + counter.incrementAndGet(), Duration.ofSeconds(100)), Duration.ofSeconds(10), clock);
        IntStream.range(0, 20).parallel().forEach(i -> tokens.current());
        assertEquals(1, counter.get());
        var first = tokens.current();
        clock.now = Instant.ofEpochSecond(89);
        assertSame(first, tokens.current());
        clock.now = Instant.ofEpochSecond(90);
        assertNotSame(first, tokens.current());
        tokens.invalidate();
        assertEquals(2, counter.get());
        tokens.current();
        assertEquals(3, counter.get());
    }

    @Test void mapsValuesWithoutReparsingAndRestoresEnvironment() {
        try (var scope = AntCore.start("mapping", AntConfig.load(getClass()))) {
            String value = "A \"B\" $1 \\ {{env:unresolved}}";
            AntDataContext.put("name", value);
            AntDataContext.put("qty", 5);
            AntEnvironment.current().set("ant.service.cart.baseUrl", "http://localhost:8080");
            var json = AntDataMapping.parse("""
                    {"items":["{{context:qty}}","item-{{context:name}}"],"url":"{{env:ant.service.cart.baseUrl}}"}
                    """);
            assertEquals(5, json.at("/items/0").intValue());
            assertEquals("item-" + value, json.at("/items/1").asText());
            assertEquals("http://localhost:8080", json.path("url").textValue());
            assertThrows(NoSuchElementException.class, () -> AntDataMapping.parse("\"{{context:missing}}\""));
            try (var nested = AntCore.start("nested", AntConfig.load(getClass()))) {
                assertThrows(IllegalArgumentException.class, () -> AntEnvironment.current().service("cart"));
            }
            assertEquals("http://localhost:8080", AntEnvironment.current().service("cart"));
        }
    }
}
