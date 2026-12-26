package ant.web.internal;

import ant.core.AntCore;
import ant.core.AntStep;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;

@Aspect
public class AntStepAspect {
    @Around(value = "execution(@ant.core.AntStep * *(..)) && @annotation(step)", argNames = "point,step")
    public Object around(ProceedingJoinPoint point, AntStep step) throws Throwable {
        return AntCore.step(step.value(), point::proceed);
    }
}
