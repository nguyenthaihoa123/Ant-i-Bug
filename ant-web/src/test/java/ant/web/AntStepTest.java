package ant.web;

import ant.core.AntCore;
import ant.core.AntStep;
import ant.config.AntConfig;
import ant.event.AntEvent;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AntStepTest {
    static final class Example extends AntWebPage {
        @AntStep("outer")
        Example outer(String secret) {
            inner(secret);
            return this;
        }

        @AntStep("inner")
        private void inner(String secret) {
            AntCore.run(AntEvent.Kind.ACTION, "inputValue", "field", () -> {});
        }

        @AntStep("failure")
        void failWith(IOException failure) throws IOException {
            throw failure;
        }
    }

    @Test
    void recordsNestedStepsAndRestoresPathAfterExceptions() {
        var page = new Example();
        var events = new ArrayList<AntEvent>();
        try (var scope = AntCore.start("steps", AntConfig.load(getClass()))) {
            AntCore.events().subscribe(events::add);
            assertSame(page, page.outer("secret"));
            var failure = new IOException("secret");
            assertSame(failure, assertThrows(IOException.class, () -> page.failWith(failure)));
            AntCore.run(AntEvent.Kind.ACTION, "after", "", () -> {});
        }
        assertEquals(List.of("outer", "inner", "inputValue", "inner", "outer", "failure", "failure", "after", "run"),
                events.stream().map(AntEvent::action).toList());
        assertEquals(List.of("outer", "inner"), events.get(2).steps());
        assertEquals(AntEvent.Status.START, events.getFirst().status());
        assertEquals(AntEvent.Status.PASS, events.get(4).status());
        assertEquals(AntEvent.Status.FAIL, events.get(6).status());
        assertTrue(events.get(7).steps().isEmpty());
        assertFalse(events.toString().contains("secret"));
        assertSame(page, page.outer("outside"));
    }
}
