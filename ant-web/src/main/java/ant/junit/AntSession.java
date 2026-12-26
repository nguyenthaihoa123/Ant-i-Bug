package ant.junit;

import java.lang.annotation.*;

/** Reuse the named fixture's login state in a fresh browser context. */
@Inherited
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface AntSession {
    String value();
}
