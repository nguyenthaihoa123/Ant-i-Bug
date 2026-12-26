package ant.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AntCliTest {
    @TempDir Path dir;

    @Test void commandsAndPackagedVersion() throws Exception {
        assertEquals(0, AntCli.run("help"));
        assertEquals(0, AntCli.run("--version"));
        assertTrue(AntCli.version().matches("[0-9]+\\.[0-9]+\\.[0-9]+.*"));
        assertEquals(2, AntCli.run("unknown"));
        assertEquals(2, AntCli.run("test", dir.toString()));
    }

    @Test void createsCompanionsAndPreservesExistingCode() throws IOException {
        Path project = dir.resolve("project with spaces");
        String path = project.toString();
        assertEquals(0, AntCli.run("init", path));
        assertEquals(2, AntCli.run("init", path));
        assertTrue(Files.readString(project.resolve("pom.xml")).contains(AntCli.version()));
        for (var kind : List.of("component", "page", "test")) {
            assertEquals(0, AntCli.run("generate", kind, "Orders", path));
            assertEquals(2, AntCli.run("generate", kind, "Orders", path));
        }
        Path source = project.resolve("src/test/java/demo");
        assertTrue(Files.readString(source.resolve("OrdersPage.java")).contains("@InjectComponent"));
        assertTrue(Files.readString(source.resolve("OrdersTest.java")).contains("data/Orders.json"));
        Path existing = project.resolve("src/test/resources/data/Existing.json");
        Files.writeString(existing, "keep");
        assertEquals(2, AntCli.run("generate", "test", "Existing", path));
        assertEquals("keep", Files.readString(existing));
        assertFalse(Files.exists(source.resolve("ExistingComponent.java")));
    }

    @Test void rejectsInvalidNamesAndTraversal() {
        assertEquals(2, AntCli.run("init", dir.resolve("sub/../escape").toString()));
        assertFalse(Files.exists(dir.resolve("escape")));
        assertEquals(0, AntCli.run("init", dir.toString()));
        for (String name : List.of("", "../Bad", "X/Y", "Bad\\Path", "class", "1Bad", "Foo.java", "CON")) {
            assertEquals(2, AntCli.run("generate", "page", name, dir.toString()));
        }
        assertEquals(2, AntCli.run("generate", "unknown", "Name", dir.toString()));
    }

    @Test void separatesSuiteNamesFromTags() {
        var args = AntCli.command(new String[]{"--suite=demo.OrdersTest, WelcomeTest", "--exclude-suite=a.b._Test2",
                "--tags=smoke-fast,2nd", "--exclude-tags=slow-case"});
        assertTrue(args.containsAll(List.of("-Dant.suite=demo.OrdersTest,WelcomeTest", "-Dant.excludeSuite=a.b._Test2",
                "-Dant.tags=smoke-fast,2nd", "-Dant.excludeTags=slow-case")));
    }

    @Test void rejectsMalformedSuiteListsBeforeMaven() {
        for (String flag : List.of("--suite=", "--exclude-suite=")) {
            for (String bad : List.of("", "Invalid-Name", "1Test", "a.2Test", ".Test", "demo.", "a..Test",
                    "A,,B", "A, ", ",B", "GoodTest,bad-name", "Two Words")) {
                assertThrows(IllegalArgumentException.class, () -> AntCli.command(new String[]{flag + bad}));
            }
        }
    }

    @Test void passesOnlyRecognizedRunnerOptions() {
        var args = AntCli.command(new String[]{"--suite=OrdersTest", "--exclude-tags=slow", "--shard=1/2",
                "--parallel", "--rerun", "--threads=2", "--browsers=chromium,firefox"});
        assertTrue(args.containsAll(List.of("-Dtest=AntExecution", "-Dant.suite=OrdersTest",
                "-Dant.excludeTags=slow", "-Dant.shard=1/2", "-Dant.rerun=true", "-Dant.parallel=true",
                "-Dant.threadCount=2", "-Dant.browsers=chromium,firefox")));
        for (String arg : List.of("--shard=3/2", "--suite=../", "--tags=", "--threads=0", "--tags=a&bad",
                "--unknown=x", "--rerun=anything", "--browsers=bad", "-Dtest=x")) {
            assertThrows(IllegalArgumentException.class, () -> AntCli.command(new String[]{arg}));
        }
    }
}
