package ant.junit;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface AntRetry {
    int maxRetries() default 1;
    int delayMillis() default -1;
}
