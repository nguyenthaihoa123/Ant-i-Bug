package ant.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

final class Scaffold {
    private static final String JAVA = "src/test/java/demo/";
    private static final String RES = "src/test/resources/";
    private final Path root;
    private final Map<Path, String> files = new LinkedHashMap<>();

    private Scaffold(Path root) { this.root = root; }

    static Path root(String directory) throws IOException {
        if (directory.isBlank()) throw new IllegalArgumentException("Provide a project directory");
        Path raw = Path.of(directory);
        for (Path segment : raw) {
            if (segment.toString().equals("..")) throw new IllegalArgumentException("Parent traversal is not allowed");
        }
        Path root = raw.toAbsolutePath().normalize();
        if (root.getParent() == null) throw new IllegalArgumentException("A filesystem root is not a project");
        checkDirectories(root);
        return root;
    }

    private static void checkDirectories(Path path) throws IOException {
        for (Path dir = path; dir != null; dir = dir.getParent()) {
            if (Files.notExists(dir, NOFOLLOW_LINKS)) continue;
            var attrs = Files.readAttributes(dir, BasicFileAttributes.class, NOFOLLOW_LINKS);
            if (!attrs.isDirectory() || attrs.isSymbolicLink() || attrs.isOther()) {
                throw new IOException("Expected an ordinary directory without links: " + dir);
            }
        }
    }

    static Path project(String directory) throws IOException {
        Path root = root(directory);
        if (!Files.isRegularFile(root.resolve("pom.xml"), NOFOLLOW_LINKS)) {
            throw new IOException("Missing project pom.xml. Run ant-cli init first");
        }
        return root;
    }

    static void init(Path root) throws IOException {
        if (Files.exists(root)) {
            try (var entries = Files.list(root)) {
                if (entries.findAny().isPresent()) throw new IOException("Choose an empty project directory");
            }
        }
        var plan = new Scaffold(root);
        plan.add("pom.xml", "pom.xml", "", false);
        plan.add(JAVA + "AntExecution.java", "AntExecution.java.txt", "", false);
        for (String file : List.of("junit-platform.properties", "ant.properties")) {
            plan.add(RES + file, file, "", false);
        }
        plan.classes("test", "Welcome");
        plan.write();
    }

    static void generate(Path root, String kind, String name) throws IOException {
        var plan = new Scaffold(root);
        plan.classes(kind, name);
        plan.write();
    }

    private void classes(String kind, String name) throws IOException {
        if (!Set.of("component", "page", "test").contains(kind)) {
            throw new IllegalArgumentException("Expected component, page or test");
        }
        if (!name.matches("[A-Z][a-zA-Z0-9_]{0,79}") || name.matches("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) {
            throw new IllegalArgumentException("Use a Java class stem such as Orders");
        }
        add(JAVA + name + "Component.java", "Component.java.txt", name, !kind.equals("component"));
        if (kind.equals("component")) return;
        add(JAVA + name + "Page.java", "Page.java.txt", name, !kind.equals("page"));
        if (kind.equals("test")) {
            add(JAVA + name + "Test.java", "Test.java.txt", name, false);
            add(RES + "data/" + name + ".json", "sample.json", name, false);
        }
    }

    private void add(String relative, String template, String name, boolean companion) throws IOException {
        Path file = root.resolve(relative);
        checkDirectories(file.getParent());
        if (Files.exists(file, NOFOLLOW_LINKS)) {
            if (companion && Files.isRegularFile(file, NOFOLLOW_LINKS)) return;
            throw new IOException("Refusing to overwrite " + relative);
        }
        try (var input = Scaffold.class.getResourceAsStream("/templates/" + template)) {
            if (input == null) throw new IOException("Missing template " + template);
            String text = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            files.put(file, text.replace("@NAME@", name).replace("@VERSION@", AntCli.version()));
        }
    }

    private void write() throws IOException {
        for (var entry : files.entrySet()) {
            Path path = entry.getKey();
            Files.createDirectories(path.getParent());
            Files.writeString(path, entry.getValue(), StandardOpenOption.CREATE_NEW);
            System.out.println("Created " + root.relativize(path));
        }
    }
}
