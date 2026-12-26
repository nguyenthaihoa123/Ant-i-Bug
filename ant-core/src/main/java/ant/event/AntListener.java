package ant.event;

import java.util.function.Consumer;

/** Subscribe with AntCore.events().subscribe(listener) in a fixture or @BeforeEach. */
@FunctionalInterface
public interface AntListener extends Consumer<AntEvent> {
    void onEvent(AntEvent event);
    @Override default void accept(AntEvent event) { onEvent(event); }
}
