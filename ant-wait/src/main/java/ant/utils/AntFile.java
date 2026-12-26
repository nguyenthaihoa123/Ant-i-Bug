package ant.utils;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import org.opentest4j.AssertionFailedError;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.Objects;

/** Metadata snapshot. Content checks read the current UTF-8 file. */
public record AntFile(Path path, long bytes, Instant modified) {
    static AntFile read(Path path) throws IOException {
        var attrs = Files.readAttributes(path, BasicFileAttributes.class);
        if (!attrs.isRegularFile()) throw new IOException("Expected a regular file");
        return new AntFile(path, attrs.size(), attrs.lastModifiedTime().toInstant());
    }

    public AntFile verifySize(long expected) {
        if (expected < 0) throw new IllegalArgumentException("Negative file size");
        AntCore.run(Kind.ASSERT, "verifySize", "file", () -> {
            if (bytes != expected) throw new AssertionFailedError("File size mismatch", expected, bytes);
        });
        return this;
    }

    public AntFile verifyContains(String expected) throws IOException {
        Objects.requireNonNull(expected);
        String text = AntUtils.readFile(path);
        AntCore.run(Kind.ASSERT, "verifyContains", "file", () -> {
            if (!text.contains(expected)) throw new AssertionFailedError("Missing file text");
        });
        return this;
    }
}
