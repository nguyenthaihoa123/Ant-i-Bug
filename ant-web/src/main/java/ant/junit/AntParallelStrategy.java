package ant.junit;

import ant.config.AntConfig;
import org.junit.platform.engine.ConfigurationParameters;
import org.junit.platform.engine.support.hierarchical.ParallelExecutionConfiguration;
import org.junit.platform.engine.support.hierarchical.ParallelExecutionConfigurationStrategy;

public final class AntParallelStrategy implements ParallelExecutionConfigurationStrategy {
    @Override public ParallelExecutionConfiguration createConfiguration(ConfigurationParameters parameters) {
        var config = AntConfig.load(getClass());
        int threads = config.getBoolean("ant.parallel", false) ? config.getInt("ant.threadCount", 2) : 1;
        if (threads < 1) throw new IllegalArgumentException("ant.threadCount must be positive");
        return new ParallelExecutionConfiguration() {
            public int getParallelism() { return threads; }
            public int getMinimumRunnable() { return threads; }
            public int getMaxPoolSize() { return threads; }
            public int getCorePoolSize() { return threads; }
            public int getKeepAliveSeconds() { return 30; }
            public java.util.function.Predicate<java.util.concurrent.ForkJoinPool> getSaturatePredicate() {
                return pool -> true;
            }
        };
    }
}
