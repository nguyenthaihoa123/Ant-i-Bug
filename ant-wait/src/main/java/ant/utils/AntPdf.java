package ant.utils;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.opentest4j.AssertionFailedError;

import java.io.IOException;
import java.nio.file.Path;

/** Detached text snapshot. No open file handle and no OCR. */
public final class AntPdf {
    private final int pages;
    private final String text;

    private AntPdf(int pages, String text) {
        this.pages = pages;
        this.text = text;
    }

    static AntPdf read(Path path) throws IOException {
        try (var document = Loader.loadPDF(path.toFile())) {
            return new AntPdf(document.getNumberOfPages(), new PDFTextStripper().getText(document));
        }
    }

    public int pages() { return pages; }
    public String text() { return text; }

    public AntPdf verifyPages(int expected) {
        if (expected < 0) throw new IllegalArgumentException("Negative page count");
        AntCore.run(Kind.ASSERT, "verifyPages", "PDF", () -> {
            if (pages != expected) throw new AssertionFailedError("PDF page count", expected, pages);
        });
        return this;
    }

    public AntPdf verifyContains(String expected) {
        AntCore.run(Kind.ASSERT, "verifyContains", "PDF", () -> {
            if (!text.contains(expected)) throw new AssertionFailedError("Missing PDF text");
        });
        return this;
    }
}
