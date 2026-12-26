package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

public final class AntUpload {
    private final Page page;
    private final Duration timeout;
    public AntUpload(Page page, Duration timeout) {
        this.page = page;
        this.timeout = timeout;
    }

    private static void validate(Path[] files) {
        for (Path file : files) {
            if (!Files.isRegularFile(file) || !Files.isReadable(file)) throw new IllegalArgumentException("Unreadable upload file: " + file);
        }
    }

    public static void uploadFiles(AntWebElement input, Path... files) {
        AntCore.run(Kind.ACTION, files.length == 0 ? "clearFiles" : "uploadFiles", input.displayName(), () -> {
            validate(files);
            var target = input.resolve("uploadFiles", null, (l, ms) -> ActionTargets.matches(l,
                    "(el,n) => el.matches('input[type=file]:enabled') && (n === 0 ? el.files.length > 0 : n === 1 || el.multiple)", files.length, ms)
                    && l.isEnabled(new Locator.IsEnabledOptions().setTimeout(ms)));
            var options = new Locator.SetInputFilesOptions();
            if (target.millis() > 0) options.setTimeout(target.millis());
            target.locator().setInputFiles(files, options);
        });
    }

    public void chooseFiles(Runnable trigger, Path... files) {
        AntCore.run(Kind.ACTION, "chooseFiles", "page", () -> {
            validate(files);
            var chooser = page.waitForFileChooser(new Page.WaitForFileChooserOptions().setTimeout(timeout.toMillis()), trigger);
            if (files.length > 1 && !chooser.isMultiple()) throw new IllegalArgumentException("Expected a multi-file chooser");
            chooser.setFiles(files);
        });
    }
}
