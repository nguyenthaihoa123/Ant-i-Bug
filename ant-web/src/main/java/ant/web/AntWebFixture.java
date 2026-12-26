package ant.web;

/** Concrete implementations on the test classpath are applied to each new Ant Web context. */
public interface AntWebFixture {
    void install(AntWebContext context) throws Exception;

    default java.util.Map<String, AntSessionValidator> sessionValidators() {
        return java.util.Map.of();
    }

    default java.util.Map<String, java.util.function.Consumer<AntWebContext>> sessions() {
        return java.util.Map.of();
    }
}
