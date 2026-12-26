package ant.mobile;

import ant.assertions.AntSoftAssert;
import ant.config.AntConfig;
import ant.core.AntCore;
import ant.event.AntEvent;
import ant.report.AntReport;
import java.io.IOException;
import java.lang.reflect.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;

public final class AntMobile {
    public enum Platform { Android, iOS }

    public record Device(URI server, Platform platform, String udid, String app, int timeoutMs) {
        public Device {
            if (server == null || server.getHost() == null || !Set.of("http", "https").contains(server.getScheme())
                    || server.getUserInfo() != null || server.getQuery() != null || server.getFragment() != null
                    || platform == null || udid == null || udid.isBlank() || app == null || app.isBlank()
                    || timeoutMs < 1) throw new IllegalArgumentException("Invalid mobile configuration");
        }
        public static Device load(AntConfig config) {
            try {
                return new Device(URI.create(config.getString("ant.mobile.server")),
                        Platform.valueOf(config.getString("ant.mobile.platform")),
                        config.getString("ant.mobile.udid"), config.getString("ant.mobile.app"),
                        config.getInt("ant.mobile.timeoutMs", 5000));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Invalid ant.mobile configuration");
            }
        }
    }

    public record Capture(boolean step, boolean success, boolean failure) {
        public static Capture load(AntConfig config) {
            return new Capture(config.getBoolean("ant.captureOnStep", false),
                    config.getBoolean("ant.captureOnSuccess", false),
                    config.getBoolean("ant.captureOnFailure", true));
        }
    }

    @FunctionalInterface public interface Flow { void run(AntMobile mobile) throws Throwable; }

    public static void run(Class<?> anchor, Flow flow) throws Throwable {
        var config = AntConfig.load(anchor);
        run(config, Device.load(config), Capture.load(config), flow);
    }

    public static Path run(AntConfig config, Device device, Capture capture, Flow flow) throws Throwable {
        var root = Files.createDirectories(Path.of(config.getString("ant.report.directory", "target/mobile")));
        var dir = Files.createTempDirectory(root, "mobile-").toAbsolutePath();
        try (var report = new AntReport(dir.toString()); var core = AntCore.start("native", config)) {
            var run = report.begin("native", "AntMobile", "native", config.environment(),
                    device.platform.name(), "", 1);
            AntCore.events().subscribe(run::accept);
            try (var api = new Appium(device.server)) {
                api.start(device);
                var mobile = new AntMobile(api, device);
                if (capture.step) AntCore.events().subscribe(event -> {
                    if (event.kind() == AntEvent.Kind.STEP && event.status() != AntEvent.Status.START) {
                        var image = dir.resolve("step-" + (++mobile.step) + ".png");
                        if (mobile.image(image)) run.stepImage(event, image);
                    }
                });
                boolean passed = false;
                try {
                    flow.run(mobile);
                    AntSoftAssert.assertAll();
                    passed = true;
                } finally {
                    if ((passed ? capture.success : capture.failure) && mobile.image(dir.resolve("screenshot.png"))) {
                        run.artifacts(dir);
                    }
                }
            } catch (Throwable error) {
                core.failed(error, false);
                throw error;
            }
        }
        return dir;
    }

    private final Appium api;
    private final Device device;
    private int step;

    private AntMobile(Appium api, Device device) {
        this.api = api;
        this.device = device;
    }

    private boolean image(Path file) {
        try {
            var bytes = Base64.getDecoder().decode(api.command("screenshot", null).asText());
            Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
            return true;
        } catch (IOException | RuntimeException failed) {
            System.err.println("[ANT] Native screenshot unavailable");
            return false;
        }
    }

    public void step(String label, Runnable work) throws Throwable {
        AntCore.step(label, () -> { work.run(); return null; });
    }

    public <T> T page(Class<T> type) { return inject(type, null, new HashSet<>()); }

    private <T> T inject(Class<T> type, NativeElement parent, Set<Class<?>> chain) {
        if (!chain.add(type)) throw new IllegalArgumentException("Circular native component");
        try {
            var constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            var instance = constructor.newInstance();
            for (Class<?> base = type; base != null; base = base.getSuperclass()) {
                for (var field : base.getDeclaredFields()) {
                    var spec = field.getAnnotation(Native.class);
                    if (spec == null) continue;
                    if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) {
                        throw new IllegalArgumentException("Native fields must be mutable instance fields");
                    }
                    var raw = device.platform == Platform.Android ? spec.android() : spec.ios();
                    long budget = device.timeoutMs * 1_000_000L;
                    var element = new NativeElement(api, parent, raw, budget, -1);
                    field.setAccessible(true);
                    if (field.getType() == NativeElement.class) field.set(instance, element);
                    else if (field.getType() == List.class && field.getGenericType() instanceof ParameterizedType list
                            && list.getActualTypeArguments()[0] == NativeElement.class) {
                        field.set(instance, new AbstractList<NativeElement>() {
                            @Override public int size() { return element.count(); }
                            @Override public NativeElement get(int i) {
                                Objects.checkIndex(i, size());
                                return new NativeElement(api, parent, raw, budget, i);
                            }
                        });
                    } else field.set(instance, inject(field.getType(), element, chain));
                }
            }
            return instance;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalArgumentException("Native page needs accessible fields and a no-arg constructor");
        } finally {
            chain.remove(type);
        }
    }
}
