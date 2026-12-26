package ant.junit;

import ant.config.AntConfig;
import ant.data.AntDataExtension;
import com.microsoft.playwright.TimeoutError;
import org.junit.jupiter.api.extension.*;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.stream.Stream;

public final class AntInvocations implements TestTemplateInvocationContextProvider {
    private static final ExtensionContext.Namespace NS = ExtensionContext.Namespace.create(AntInvocations.class);

    @Override
    public boolean supportsTestTemplate(ExtensionContext context) {
        return context.getRequiredTestMethod().isAnnotationPresent(AntTest.class);
    }

    @Override
    public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(ExtensionContext context) {
        boolean apiOnly = ant.test.AntApiTest.class.isAssignableFrom(context.getRequiredTestClass());
        if (!apiOnly && !context.getRequiredTestClass().isAnnotationPresent(AntWebTest.class)) {
            throw new ExtensionConfigurationException("@AntTest requires AntWebTest or AntApiTest");
        }
        if (context.getRequiredTestMethod().isAnnotationPresent(org.junit.jupiter.api.Test.class)) {
            throw new ExtensionConfigurationException("Replace @Test with @AntTest, do not combine both");
        }
        var config = AntConfig.load(context.getRequiredTestClass());
        var retry = context.getRequiredTestMethod().getAnnotation(AntRetry.class);
        int max = retry == null ? config.getInt("ant.retry", 0) : retry.maxRetries();
        int delay = retry == null || retry.delayMillis() == -1
                ? config.getInt("ant.retry.delayMillis", 0) : retry.delayMillis();
        if (max < 0) throw new ExtensionConfigurationException("ant.retry must be nonnegative");
        if (delay < 0) throw new ExtensionConfigurationException("ant.retry.delayMillis must be nonnegative");
        // SAME_THREAD lets Jupiter finish each invocation before requesting the next one.
        var rows = AntDataExtension.rows(context);
        long seed = context.getRequiredTestMethod().getAnnotation(ant.data.AntData.class).seed();
        var cases = context.getConfigurationParameter(AntRunner.CASES).orElse("").lines().toList();
        String key = methodKey(context);
        Stream<AntBrowser> engines = apiOnly ? Stream.of((AntBrowser) null) : AntBrowser.matrix(config).stream();
        return engines.flatMap(browser -> rows.stream()
                .filter(row -> cases.isEmpty() || cases.contains(context.getRequiredTestClass().getName())
                        || cases.contains(key) || cases.contains(caseKey(context, row, browser)))
                .map(row -> row.resolved(seed, browser == null ? "API" : browser.name()))
                .flatMap(row ->
                Stream.<Attempt>iterate(new Attempt(browser, row, 1, max, delay), a -> a != null,
                        a -> a.retry ? new Attempt(browser, row, a.number + 1, max, delay) : null)));
    }

    private static String methodKey(ExtensionContext context) {
        return context.getRequiredTestClass().getName() + "#" + context.getRequiredTestMethod().getName();
    }

    private static String caseKey(ExtensionContext context, AntDataExtension.Row row, AntBrowser browser) {
        return methodKey(context) + "/" + row.index() + "/" + (browser == null ? "API" : browser.name());
    }

    static Attempt current(ExtensionContext context) {
        return context.getStore(NS).get(Attempt.class, Attempt.class);
    }

    static final class Attempt implements TestTemplateInvocationContext {
        final AntBrowser browser;
        final AntDataExtension.Row row;
        final int number;
        final int max;
        final int delay;
        boolean retry;

        Attempt(AntBrowser browser, AntDataExtension.Row row, int number, int max, int delay) {
            this.browser = browser;
            this.row = row;
            this.number = number;
            this.max = max;
            this.delay = delay;
        }

        @Override public String getDisplayName(int index) {
            return (browser == null ? "API" : browser) + " [" + row.index() + "] " + ant.event.AntMask.redact(row.name()) + " · attempt " + number;
        }

        @Override public void prepareInvocation(ExtensionContext context) {
            context.getStore(NS).put(Attempt.class, this);
            row.prepare(context);
            if (context.getConfigurationParameter(AntRunner.REPORT).isPresent()) {
                context.publishReportEntry(AntRunner.ID, caseKey(context, row, browser));
            }
        }

        boolean canRetry(Throwable failure) {
            if (failure instanceof java.io.UncheckedIOException wrapped) failure = wrapped.getCause();
            return number <= max && (failure instanceof TimeoutError
                    || failure instanceof java.net.http.HttpTimeoutException
                    || failure instanceof SocketTimeoutException || failure instanceof ConnectException);
        }
    }
}
