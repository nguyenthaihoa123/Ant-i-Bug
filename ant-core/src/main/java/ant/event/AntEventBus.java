package ant.event;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Synchronous, scoped to one invocation. */
public final class AntEventBus {
    private final List<Consumer<AntEvent>> listeners = new ArrayList<>();

    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    public Registration subscribe(Consumer<AntEvent> listener) {
        listeners.add(Objects.requireNonNull(listener));
        return () -> listeners.remove(listener);
    }

    public void clear() { listeners.clear(); }

    public void publish(AntEvent event) {
        for (var listener : List.copyOf(listeners)) {
            try {
                listener.accept(event);
            } catch (RuntimeException | AssertionError failure) {
                System.err.println("[ANT] Listener failed " + failure.getClass().getSimpleName());
            }
        }
    }
}
