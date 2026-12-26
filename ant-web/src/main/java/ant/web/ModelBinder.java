package ant.web;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

final class ModelBinder {
    private ModelBinder() {
    }

    static void inject(Object model, WebScope root) {
        inject(model, root, model.getClass().getSimpleName(), new ArrayDeque<>());
    }

    private static void inject(Object model, WebScope root, String path, Deque<Class<?>> components) {
        Map<String, Field> fields = injectableFields(model.getClass(), path);
        Map<String, WebScope> scopes = new HashMap<>();
        Map<Field, Object> values = new LinkedHashMap<>();
        for (Field field : fields.values()) {
            String fieldPath = path + "." + field.getName();
            WebElement element = field.getAnnotation(WebElement.class);
            if (element != null) {
                WebScope scope = elementScope(field.getName(), root, fields, scopes, new HashSet<>(), path);
                boolean collection = field.getType() == AntWebElements.class;
                var target = scope.element(element.name().isBlank() ? fieldPath : fieldPath + " (" + element.name() + ")", collection);
                values.put(field, collection ? new AntWebElements(target) : target);
            } else {
                Class<? extends AntComponent> type = field.getType().asSubclass(AntComponent.class);
                if (components.contains(type)) {
                    throw invalid(fieldPath, "component injection has a cycle through " + type.getSimpleName());
                }
                String within = field.getAnnotation(InjectComponent.class).within();
                WebScope scope = elementScope(within, root, fields, scopes, new HashSet<>(), path);
                AntComponent component = instantiate(type, fieldPath);
                component.attach(scope, fieldPath);
                components.push(type);
                try {
                    inject(component, scope, fieldPath, components);
                } finally {
                    components.pop();
                }
                values.put(field, component);
            }
        }
        for (var injection : values.entrySet()) {
            try {
                injection.getKey().set(model, injection.getValue());
            } catch (IllegalAccessException error) {
                throw new IllegalArgumentException("Cannot inject " + path + "." + injection.getKey().getName(), error);
            }
        }
    }

    private static WebScope elementScope(String name, WebScope root, Map<String, Field> fields,
                                         Map<String, WebScope> scopes, Set<String> visiting, String path) {
        if (name.isBlank()) {
            return root;
        }
        WebScope resolved = scopes.get(name);
        if (resolved != null) {
            return resolved;
        }
        Field field = fields.get(name);
        WebElement selector = field == null ? null : field.getAnnotation(WebElement.class);
        if (selector == null) {
            throw invalid(path + "." + name, "within must refer to a field with @WebElement in the same model");
        }
        if (!visiting.add(name)) {
            throw invalid(path + "." + name, "within has a cycle");
        }
        WebScope parent = elementScope(selector.within(), root, fields, scopes, visiting, path);
        WebScope result = parent.within(AntBy.from(selector));
        visiting.remove(name);
        scopes.put(name, result);
        return result;
    }

    private static Map<String, Field> injectableFields(Class<?> model, String path) {
        Map<String, Field> fields = new LinkedHashMap<>();
        Map<String, Field> seen = new HashMap<>();
        for (Class<?> type = model; type != AntWebPage.class && type != AntComponent.class;
             type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                String fieldPath = path + "." + field.getName();
                boolean element = field.isAnnotationPresent(WebElement.class);
                boolean component = field.isAnnotationPresent(InjectComponent.class);
                Field previous = seen.putIfAbsent(field.getName(), field);
                if (previous != null && (element || component || fields.containsKey(field.getName()))) {
                    throw invalid(fieldPath, "injection field is shadowed in the class hierarchy");
                }
                if (!element && !component) {
                    continue;
                }
                if (Modifier.isStatic(field.getModifiers()) || Modifier.isFinal(field.getModifiers())) {
                    throw invalid(fieldPath, "an injection field must be an instance field without final");
                }
                if (element && component) {
                    throw invalid(fieldPath, "choose one injection annotation");
                }
                if (element && ((field.getType() != AntWebElement.class && field.getType() != AntWebElements.class)
                        || field.getAnnotation(WebElement.class).value().length == 0
                        || java.util.Arrays.stream(field.getAnnotation(WebElement.class).value()).anyMatch(String::isBlank))) {
                    throw invalid(fieldPath, "@WebElement requires AntWebElement or AntWebElements and a selector");
                }
                if (component && (!AntComponent.class.isAssignableFrom(field.getType())
                        || Modifier.isAbstract(field.getType().getModifiers()))) {
                    throw invalid(fieldPath, "@InjectComponent requires a concrete AntComponent type");
                }
                if (!field.trySetAccessible()) {
                    throw invalid(fieldPath, "field is not accessible to Ant Web");
                }
                fields.put(field.getName(), field);
            }
        }
        return fields;
    }

    static <T> T instantiate(Class<T> type, String path) {
        try {
            var constructor = type.getDeclaredConstructor();
            if (!constructor.trySetAccessible()) {
                throw invalid(path, "constructor is not accessible to Ant Web");
            }
            return constructor.newInstance();
        } catch (InvocationTargetException error) {
            throw new IllegalArgumentException("Constructor failed for " + path, error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new IllegalArgumentException(path + " must have an accessible no-argument constructor.", error);
        }
    }

    private static IllegalArgumentException invalid(String path, String problem) {
        return new IllegalArgumentException(path + " " + problem + ".");
    }
}
