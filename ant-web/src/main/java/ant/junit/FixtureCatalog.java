package ant.junit;

import ant.web.AntWebFixture;
import ant.api.AntApiFixture;
import ant.api.AntApiFixtures;
import io.github.classgraph.ScanResult;
import io.github.classgraph.ClassGraph;
import io.github.classgraph.ClassInfo;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;

import java.lang.reflect.InvocationTargetException;
import java.util.Comparator;
import java.util.List;

record FixtureCatalog(List<Class<? extends AntWebFixture>> types, List<Class<? extends AntApiFixture>> apiTypes) {
    static FixtureCatalog discover(ClassLoader loader) {
        try (var scan = new ClassGraph().overrideClassLoaders(loader)
                .enableClassInfo().ignoreClassVisibility().scan()) {
            return new FixtureCatalog(find(scan, AntWebFixture.class), find(scan, AntApiFixture.class));
        } catch (RuntimeException | LinkageError failure) {
            throw new ExtensionConfigurationException("Failed to discover Ant fixtures on the test classpath.", failure);
        }
    }

    private static <T> List<Class<? extends T>> find(ScanResult scan, Class<T> contract) {
        return scan.getClassesImplementing(contract.getName()).stream()
                .filter(type -> !type.isAbstract() && !type.isInterface() && !type.isAnonymousInnerClass())
                .sorted(Comparator.comparing(ClassInfo::getName))
                .<Class<? extends T>>map(type -> type.loadClass(contract)).toList();
    }

    void registerApi(AntApiFixtures registry) {
        for (var type : apiTypes) registry.register(instantiate(type));
    }

    List<AntWebFixture> instantiate() {
        return types.stream().<AntWebFixture>map(FixtureCatalog::instantiate).toList();
    }

    private static <T> T instantiate(Class<T> type) {
        try {
            var constructor = type.getDeclaredConstructor();
            if (!constructor.trySetAccessible()) {
                throw new ExtensionConfigurationException("Cannot access the constructor of Ant fixture " + type.getName());
            }
            return constructor.newInstance();
        } catch (InvocationTargetException failure) {
            throw new ExtensionConfigurationException("Constructor failed for Ant fixture " + type.getName(), failure.getCause());
        } catch (ReflectiveOperationException | SecurityException failure) {
            throw new ExtensionConfigurationException(
                    "Ant fixture " + type.getName() + " requires an accessible no-argument constructor.", failure);
        }
    }
}
