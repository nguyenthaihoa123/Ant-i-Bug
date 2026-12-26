package ant.api;

import ant.config.AntEnvironment;

/** Discovered per test classloader. create() runs on first use of the service in each invocation. */
public interface AntApiFixture extends AutoCloseable {
    String name();
    AntAPI.Client create(AntEnvironment environment) throws Exception;
    @Override default void close() throws Exception {}
}
