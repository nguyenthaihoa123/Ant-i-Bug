package ant.idea;

import com.microsoft.playwright.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

public final class RecorderCheck {
    static void check(boolean condition) { if (!condition) throw new AssertionError(); }

    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]);
        var html = Files.readString(Path.of(args[1]));
        Files.writeString(root.resolve("fixture.html"), html, CREATE_NEW);
        check(Actions.fixture(root, "fixture.html").equals(root.resolve("fixture.html").toRealPath()));
        for (String bad : List.of("../fixture.html", "http://localhost/a.html", "pom.xml", args[1])) {
            try { Actions.fixture(root, bad); throw new AssertionError(); }
            catch (IOException | InvalidPathException expected) { }
        }
        var plugin = Actions.class.getResourceAsStream("/META-INF/plugin.xml");
        var xml = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(plugin);
        var actions = xml.getElementsByTagName("action");
        check(actions.getLength() == 4);
        for (int i = 0; i < actions.getLength(); i++) {
            var type = actions.item(i).getAttributes().getNamedItem("class").getNodeValue();
            check(com.intellij.openapi.actionSystem.AnAction.class.isAssignableFrom(Class.forName(type)));
        }
        System.out.println("PASS SDK actions and local selection");
        String executable = File.separatorChar == '\\' ? "java.exe" : "java";
        String java = Path.of(System.getProperty("java.home"), "bin", executable).toString();
        String worker = Actions.workerClasspath(root.resolveSibling("AntFramework"));
        var original = root.resolve("src/test/java/demo/OrdersTest.java");
        String before = Files.readString(original);
        var cli = new ProcessBuilder(java, "-cp", worker, "ant.cli.AntCli", "generate", "test",
                "Orders", root.toString()).start();
        check(cli.waitFor(15, TimeUnit.SECONDS) && cli.exitValue() == 2 && before.equals(Files.readString(original)));
        for (int command : new int[]{'C', 'S'}) {
            var child = new ProcessBuilder(java, "-Dant.recorder.headless=true", "-cp", worker,
                    "ant.idea.Recorder", args[1]).start();
            try {
                try (var stream = child.getOutputStream()) { stream.write(command); }
                check(child.waitFor(30, TimeUnit.SECONDS) && child.exitValue() == 0);
                check("READY".equals(child.inputReader().readLine()));
                check(Objects.equals(child.inputReader().readLine(), command == 'C' ? null : ""));
            } finally {
                if (child.isAlive()) child.destroyForcibly();
            }
        }
        System.out.println("PASS packaged workers, overwrite protection, stop and cancel");
        String source;
        try (var pw = Playwright.create(); var browser = pw.chromium().launch()) {
            var page = Recorder.local(browser, html + """
                    <script>document.body.dataset.leak='BAD'</script>
                    <input type=password data-testid="primary" id="PRIVATE_OTP" value="PRIVATE_OTP">
                    <a data-testid="next" id="x'&quot;PRIVATE_OTP">PRIVATE_OTP</a>
                    """);
            check(page.locator("body").getAttribute("data-leak") == null);
            page.evaluate("""
                    () => {
                      const active = new Set();
                      window.listenerCount = () => active.size;
                      const on = document.addEventListener.bind(document);
                      const off = document.removeEventListener.bind(document);
                      document.addEventListener = (k,f,c) => { active.add(k); on(k,f,c); };
                      document.removeEventListener = (k,f,c) => { active.delete(k); off(k,f,c); };
                    }
                    """);
            try (var recorder = new Recorder(page)) {
                page.locator("input[type=password]").focus();
                page.locator("a").click();
                String sensitive = recorder.stop(false);
                check(!sensitive.contains("PRIVATE") && sensitive.contains("#input1"));
            }
            check(page.evaluate("listenerCount()").equals(0));
            try (var recorder = new Recorder(page)) {
                page.locator("main button").click();
                check(recorder.stop(true).isEmpty());
            }
            check(page.evaluate("listenerCount()").equals(0));
            try (var recorder = new Recorder(page)) {
                page.locator("main input").fill("PRIVATE_VALUE");
                page.evaluate("document.querySelector('main').outerHTML=document.querySelector('main').outerHTML");
                page.locator("main button").click();
                source = recorder.stop(false);
                check(!source.contains("PRIVATE") && source.contains("#input1") && source.contains("recorded2.clickElement"));
                check(source.contains("main") && source.contains("\\\"save\\\""));
            }
            check(page.evaluate("listenerCount()").equals(0));
            System.out.println("PASS redaction, listener cleanup, cancellation, scoped duplicates and rerender");
        }
        var dir = root.resolve("src/test/java/demo");
        Files.writeString(dir.resolve("ReplayPage.java"), """
                package demo;
                public class ReplayPage extends ant.web.AntWebPage {
                """ + source + "}", CREATE_NEW);
        Files.writeString(root.resolve("src/test/resources/replay.json"), "{\"input1\":\"Ant\"}", CREATE_NEW);
        Files.writeString(root.resolve("src/test/resources/ant.properties"), "\nant.actionTimeoutMs=1200\n",
                StandardOpenOption.APPEND);
        Files.writeString(dir.resolve("ReplayTest.java"), """
                package demo;
                class ReplayTest extends ant.test.AntWebTest {
                    private final ReplayPage form = new ReplayPage();
                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void replay() {
                        var p = web().context().page().playwrightPage();
                        p.setContent("<main id='panel'><input><button>Go</button><output></output></main>"
                            + "<footer><button data-testid='save'>Other</button></footer>"
                            + "<script>document.querySelector('main button').onclick=()=>"
                            + "document.querySelector('output').textContent=document.querySelector('input').value</script>");
                        form.replayRecorded();
                        ant.assertions.AntAssert.verifyEquals("Ant", p.locator("output").textContent());
                    }

                    private void checkPanel(String panel, boolean present) {
                        checkPanel(panel, present, present);
                    }

                    private void checkPanel(String panel, boolean filled, boolean clicked) {
                        var p = web().context().page().playwrightPage();
                        p.setContent("<header><input data-testid='search'><button data-testid='save'>Other</button></header>"
                            + panel + "<script>window.counts={input:0,click:0,outside:0};"
                            + "for(const k of ['input','click']) document.addEventListener(k,e=>"
                            + "counts[e.target.closest('main#panel') && !e.target.closest('.wrong') ? k : 'outside']++);</script>");
                        if (clicked) {
                            form.replayRecorded();
                            org.junit.jupiter.api.Assertions.assertEquals("Ant", p.locator("main input:not(.wrong)").inputValue());
                        } else {
                            org.junit.jupiter.api.Assertions.assertThrows(ant.web.AntLocatorTimeoutException.class,
                                    form::replayRecorded);
                        }
                        org.junit.jupiter.api.Assertions.assertEquals("", p.locator("header input").inputValue());
                        org.junit.jupiter.api.Assertions.assertEquals(0, p.evaluate("counts.outside"));
                        org.junit.jupiter.api.Assertions.assertEquals(filled ? 1 : 0, p.evaluate("counts.input"));
                        org.junit.jupiter.api.Assertions.assertEquals(clicked ? 1 : 0, p.evaluate("counts.click"));
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void disabledSaveMustNotClickCancel() {
                        checkPanel("<main id='panel'><input data-testid='search'><button data-testid='save' disabled>Save</button><button class='wrong' data-testid='cancel'>Cancel</button></main>", true, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void absentSave() {
                        checkPanel("<main id='panel'><input><button class='wrong' data-testid='cancel'>Cancel</button></main>", true, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void reorderedSiblings() {
                        checkPanel("<main id='panel'><input class='wrong' data-testid='next'><input data-testid='search'><button class='wrong' data-testid='cancel'>Cancel</button><button data-testid='save'>Save</button></main>", true, true);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void ambiguousButtons() {
                        checkPanel("<main id='panel'><input><button>Cancel</button><button>Save</button></main>", true, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void duplicateSave() {
                        checkPanel("<main id='panel'><input><button data-testid='save' disabled>Save</button><button data-testid='save'>Other</button></main>", true, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void conflictingInput() {
                        checkPanel("<main id='panel'><input id='other'><button>Save</button></main>", false, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void wrongType() {
                        checkPanel("<main id='panel'><input type='password' data-testid='search'><button>Save</button></main>", false, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void disabledInput() {
                        checkPanel("<main id='panel'><input disabled data-testid='search'><input><button>Save</button></main>", false, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void duplicatePanel() {
                        checkPanel("<main id='panel'><input><button>Save</button></main><main id='panel'><input><button>Other</button></main>", false, false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void earlierDuplicate() {
                        checkPanel("<main id='panel'><input data-testid='search'><button data-testid='save'>Go</button></main>", true);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void lostPrimaryAttributes() {
                        checkPanel("<main id='panel'><input><button>Go</button></main>", true);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void absentInput() {
                        checkPanel("<main id='panel'><button data-testid='save'>Go</button></main>", false);
                    }

                    @org.junit.jupiter.api.Test @ant.data.AntData("replay.json")
                    void absentPanel() {
                        checkPanel("<main><input data-testid='search'><button data-testid='save'>Other</button></main>", false);
                    }
                }
                """, CREATE_NEW);
    }
}
