package ant.mobile;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Native {
    String[] android();
    String[] ios();
}
