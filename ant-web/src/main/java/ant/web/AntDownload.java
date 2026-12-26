package ant.web;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import com.microsoft.playwright.Download;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

public final class AntDownload {
    private final Download download;

    AntDownload(AntPage page, Runnable trigger) {
        download = page.waitUntil().forDownload(trigger);
    }

    public String fileName() { return download.suggestedFilename(); }

    public Path saveAs(Path destination) {
        return AntCore.measure(Kind.ACTION, "saveDownload", "file", () -> {
            Path path = destination.toAbsolutePath().normalize();
            try {
                Files.createDirectories(path.getParent());
                // Playwright overwrites an existing destination. Reserve a new file first.
                Files.createFile(path);
                try {
                    download.saveAs(path);
                } catch (RuntimeException failure) {
                    try { Files.deleteIfExists(path); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
                    throw failure;
                }
                return path;
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
    }

    public Path saveTo(Path directory) {
        String name = Objects.requireNonNull(fileName());
        if (name.isBlank() || name.equals(".") || name.equals("..") || name.contains("/")
                || name.contains("\\") || name.contains(":")) throw new IllegalArgumentException("Invalid download name");
        return saveAs(directory.resolve(name));
    }

    public AntDownload verifyFileName(String expected) {
        ant.assertions.AntAssert.verifyEquals(expected, fileName());
        return this;
    }

    public AntDownload verifyNotEmpty() {
        AntCore.run(Kind.ASSERT, "verifyDownloadNotEmpty", "file", () -> {
            try (var stream = download.createReadStream()) {
                if (stream.read() == -1) throw new AssertionError("Empty download");
            } catch (IOException error) { throw new UncheckedIOException(error); }
        });
        return this;
    }
}
