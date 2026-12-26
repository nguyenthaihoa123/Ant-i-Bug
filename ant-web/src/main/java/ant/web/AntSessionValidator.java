package ant.web;

@FunctionalInterface
public interface AntSessionValidator {
    /** Called in a temporary context restored from the cached state. False requests a fresh login. */
    boolean valid(AntWebContext context);
}
