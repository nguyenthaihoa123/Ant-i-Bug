package ant.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface AntData {
    String value();
    String[] cases() default {};
    String[] mapping() default {};
    long seed() default Long.MIN_VALUE;
}
