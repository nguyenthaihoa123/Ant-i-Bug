package ant.idea;

import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.*;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.LocalFileSystem;

import javax.swing.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Base64;
import java.util.concurrent.*;

public final class Actions {
    private static final Key<Session> ACTIVE = Key.create("ant.framework.recording");

    private static void error(Project project, String message) {
        Messages.showErrorDialog(project, message, "Ant Framework");
    }

    private static void later(Project project, Runnable task) {
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) task.run();
        });
    }

    private static ProcessBuilder worker(String main, String... args) {
        Path plugin = PluginManagerCore.getPlugin(PluginId.getId("ant.framework.tools")).getPluginPath();
        String executable = File.separatorChar == '\\' ? "java.exe" : "java";
        var command = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-cp", workerClasspath(plugin), main);
        command.command().addAll(java.util.List.of(args));
        command.environment().put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
        return command.redirectError(ProcessBuilder.Redirect.DISCARD);
    }

    static String workerClasspath(Path plugin) {
        return plugin.resolve("worker") + File.separator + "*";
    }

    public static final class Generate extends AnAction {
        @Override public void actionPerformed(AnActionEvent event) {
            var project = event.getProject();
            if (project == null || project.getBasePath() == null) return;
            String kind = Messages.showEditableChooseDialog("Generate in src/test/java/demo", "Ant Framework",
                    null, new String[]{"page","component","test"}, "test", null);
            if (kind == null || !java.util.Set.of("page","component","test").contains(kind)) return;
            String name = Messages.showInputDialog(project, "Class stem (e.g. Orders)", "Generate Ant Code", null);
            if (name == null) return;
            String root = project.getBasePath();
            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                try {
                    var cli = worker("ant.cli.AntCli", "generate", kind, name, root)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                    if (!cli.waitFor(30, TimeUnit.SECONDS)) cli.destroyForcibly();
                    else if (cli.exitValue() == 0) {
                        later(project, () -> {
                            LocalFileSystem.getInstance().refreshIoFiles(java.util.List.of(new File(root)), true, true, null);
                            Messages.showInfoMessage(project, "Generated in src/test/java/demo", "Ant Framework");
                        });
                        return;
                    }
                } catch (IOException | InterruptedException ignored) { }
                later(project, () -> error(project, "Check Maven project, class name and existing files."));
            });
        }
    }

    static Path fixture(Path root, String relative) throws IOException {
        var file = Path.of(relative);
        if (file.isAbsolute() || file.getRoot() != null || !relative.endsWith(".html")
                || root.toString().startsWith("\\\\")) throw new IOException();
        var base = root.toRealPath();
        var selected = base.resolve(file).normalize();
        if (!selected.startsWith(base)) throw new IOException();
        for (var part : base.relativize(selected)) {
            base = base.resolve(part);
            if (Files.isSymbolicLink(base) || Files.readAttributes(base,
                    java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isOther()) throw new IOException();
        }
        if (!Files.isRegularFile(selected) || Files.size(selected) > 2_000_000) throw new IOException();
        return selected;
    }

    public static final class Start extends AnAction {
        @Override public void actionPerformed(AnActionEvent event) {
            var project = event.getProject();
            if (project == null || project.getBasePath() == null) return;
            if (project.getUserData(ACTIVE) != null) {
                error(project, "Stop or cancel the current recording first.");
                return;
            }
            String file = Messages.showInputDialog(project, "Local test HTML path relative to this project",
                    "Start Ant Recorder", null);
            if (file == null) return;
            try {
                var session = new Session(project, fixture(Path.of(project.getBasePath()), file));
                Disposer.register(project, session);
                project.putUserData(ACTIVE, session);
                ApplicationManager.getApplication().executeOnPooledThread(session::record);
            } catch (IOException | InvalidPathException error) {
                error(project, "Choose a local .html file inside this project (up to 2 MB).");
            }
        }
    }

    public static final class Stop extends AnAction {
        @Override public void actionPerformed(AnActionEvent event) { finish(event, false); }
    }

    public static final class Cancel extends AnAction {
        @Override public void actionPerformed(AnActionEvent event) { finish(event, true); }
    }

    private static void finish(AnActionEvent event, boolean cancel) {
        var project = event.getProject();
        if (project == null) return;
        var session = project.getUserData(ACTIVE);
        if (session == null) error(project, "No active recording.");
        else session.finish(cancel);
    }

    private static final class Session implements Disposable {
        final Project project;
        final Path file;
        final CountDownLatch done = new CountDownLatch(1);
        volatile boolean cancelled;

        Session(Project project, Path file) { this.project = project; this.file = file; }

        void finish(boolean cancel) {
            if (cancel) cancelled = true;
            done.countDown();
        }

        @Override public void dispose() { finish(true); }

        void record() {
            Process child = null;
            String result = null;
            try {
                child = worker("ant.idea.Recorder", file.toString()).start();
                var process = child;
                var ready = new CountDownLatch(1);
                CompletableFuture.delayedExecutor(45, TimeUnit.SECONDS).execute(() -> {
                    if (ready.getCount() != 0 && process.isAlive()) process.destroyForcibly();
                });
                try (var reader = child.inputReader(StandardCharsets.UTF_8)) {
                    if (!"READY".equals(reader.readLine())) throw new IOException();
                    ready.countDown();
                    child.onExit().thenRun(done::countDown);
                    if (!done.await(10, TimeUnit.MINUTES)) cancelled = true;
                    CompletableFuture.delayedExecutor(20, TimeUnit.SECONDS).execute(() -> {
                        if (process.isAlive()) process.destroyForcibly();
                    });
                    try (var out = child.getOutputStream()) { out.write(cancelled ? 'C' : 'S'); }
                    String line = reader.readLine();
                    if (!cancelled && line != null && child.waitFor(15, TimeUnit.SECONDS) && child.exitValue() == 0)
                        result = new String(Base64.getDecoder().decode(line), StandardCharsets.UTF_8);
                }
            } catch (IOException | InterruptedException | IllegalArgumentException ignored) {
                // No page content or driver errors in IDE diagnostics.
            } finally {
                if (child != null && child.isAlive()) child.destroyForcibly();
                String java = result;
                later(project, () -> {
                    project.putUserData(ACTIVE, null);
                    boolean show = !cancelled;
                    Disposer.dispose(this);
                    if (show) preview(project, java);
                });
            }
        }
    }

    private static void preview(Project project, String java) {
        if (java == null || java.isEmpty()) {
            error(project, "No usable recording. Check Chromium, local fixture and unique locators.");
            return;
        }
        var editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        var view = new JTextArea(java, 18, 78);
        view.setEditable(false);
        if (editor == null) {
            JOptionPane.showMessageDialog(null, new JScrollPane(view), "Ant Preview", JOptionPane.PLAIN_MESSAGE);
            return;
        }
        var doc = editor.getDocument();
        var file = FileDocumentManager.getInstance().getFile(doc);
        int offset = editor.getCaretModel().getOffset();
        long stamp = doc.getModificationStamp();
        if (file == null || !file.getName().endsWith(".java") || !file.isWritable()
                || doc.getText().contains("replayRecorded(") || doc.getText().contains("recorded1;")) {
            error(project, "Select a writable Java page without an existing recording.");
            return;
        }
        int choice = JOptionPane.showOptionDialog(editor.getComponent(), new JScrollPane(view),
                "Ant Preview — " + file.getName(), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, new String[]{"Insert at caret", "Cancel"}, "Cancel");
        if (choice == 0 && !editor.isDisposed() && stamp == doc.getModificationStamp()) {
            WriteCommandAction.runWriteCommandAction(project, () -> doc.insertString(offset, java));
        }
    }
}
