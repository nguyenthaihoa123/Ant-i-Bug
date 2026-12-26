package ant.mobile;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import java.util.*;
import java.util.function.Function;
import java.util.concurrent.locks.LockSupport;

public final class NativeElement {
    private static final String KEY = "element-6066-11e4-a52e-4f735466cecf";
    record Locator(String using, String value) {
        static Locator parse(String raw) {
            var parts = raw.split("=", 2);
            if (parts.length != 2 || parts[1].isBlank()
                    || !Set.of("id", "accessibility id", "xpath").contains(parts[0])) {
                throw new IllegalArgumentException("Invalid native locator");
            }
            return new Locator(parts[0], parts[1]);
        }
    }

    private final Appium api;
    private final NativeElement parent;
    private final List<Locator> choices;
    private final long budget;
    private final int index;

    NativeElement(Appium api, NativeElement parent, String[] raw, long budget, int index) {
        if (raw.length == 0) throw new IllegalArgumentException("Missing platform locators");
        this.api = api;
        this.parent = parent;
        this.choices = Arrays.stream(raw).map(Locator::parse).toList();
        this.budget = budget;
        this.index = index;
        if (parent != null && choices.stream().anyMatch(c -> c.using.equals("xpath") && !c.value.startsWith(".//"))) {
            throw new IllegalArgumentException("Use relative .// XPath inside components");
        }
    }

    public void tap() { perform("tap", null); }
    public void type(String text) { perform("type", Objects.requireNonNull(text)); }
    public String text() { return perform("text", null); }

    private String perform(String action, String input) {
        return AntCore.measure(Kind.ACTION, action, "native", () -> {
            String path = resolve(action, false).getFirst();
            return switch (action) {
                case "tap" -> api.command(path + "/click", Map.of()).asText();
                case "type" -> api.command(path + "/value", Map.of("text", input)).asText();
                default -> api.command(path + "/text", null).asText();
            };
        });
    }

    int count() {
        return find("list", System.nanoTime() + budget, true).size();
    }

    private List<String> resolve(String action, boolean all) {
        long deadline = System.nanoTime() + budget;
        try {
            while (System.nanoTime() < deadline) {
                if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Interrupted");
                var matches = find(action, deadline, all);
                if (!matches.isEmpty() && System.nanoTime() < deadline) {
                    AntCore.locatorEvent(action, "native", "ready", true);
                    return matches;
                }
                LockSupport.parkNanos(Math.min(25_000_000L, deadline - System.nanoTime()));
            }
            throw Appium.timeout();
        } catch (RuntimeException error) {
            AntCore.locatorEvent(action, "native", "unresolved", false);
            throw error;
        }
    }

    private List<String> find(String action, long deadline, boolean all) {
        return underRoots(deadline, root -> search(root, action, deadline, all, null));
    }

    // A displayed ancestor is only usable if the complete descendant path succeeds.
    private List<String> underRoots(long deadline, Function<String, List<String>> visit) {
        if (parent == null) return visit.apply("");
        return parent.underRoots(deadline, root -> parent.search(root, "scope", deadline, false, visit));
    }

    private List<String> search(String root, String action, long deadline, boolean all,
                                Function<String, List<String>> descend) {
        for (var choice : choices) {
            try {
                var nodes = api.probe(root + "elements", choice, deadline);
                if (!nodes.isArray()) throw new IllegalStateException("Invalid element list");
                var matches = new ArrayList<String>();
                int visible = 0;
                for (int i = 0; i < nodes.size(); i++) {
                    String id = nodes.get(i).path(KEY).asText("");
                    if (!id.matches("[a-zA-Z0-9_-]+")) throw new IllegalStateException("Invalid element id");
                    String path = "element/" + id;
                    if (!api.probe(path + "/displayed", null, deadline).asBoolean()) continue;
                    if (index >= 0 && index != visible++) continue;
                    if ((action.equals("tap") || action.equals("type"))
                            && !api.probe(path + "/enabled", null, deadline).asBoolean()) continue;
                    if (action.equals("type") && !api.editable(path, deadline)) continue;
                    if (descend != null) {
                        var children = descend.apply(path + "/");
                        if (!children.isEmpty()) return children;
                        continue;
                    }
                    matches.add(path);
                    if (!all) return matches;
                }
                if (!matches.isEmpty()) return matches;
            } catch (Appium.Stale ignored) {
                // Only discovery can retry. Never replay an action.
            }
        }
        return List.of();
    }
}
