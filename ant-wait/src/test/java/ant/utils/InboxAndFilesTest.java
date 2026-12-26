package ant.utils;

import ant.config.AntConfig;
import ant.core.AntCore;
import ant.event.AntEvent;
import ant.report.AntReport;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.opentest4j.AssertionFailedError;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Isolated
class InboxAndFilesTest {
    private static final Duration LIMIT = Duration.ofSeconds(2);

    @Test void selectsFreshMessageAndKeepsContentsOutOfTelemetry(@TempDir Path dir) throws Exception {
        var events = new ArrayList<AntEvent>();
        var original = System.out;
        var output = new ByteArrayOutputStream();
        try (var console = new PrintStream(output);
             var report = new AntReport(dir.toString());
             var scope = AntCore.start("inbox", AntConfig.load(getClass()))) {
            System.setOut(console);
            var run = report.begin("demo", "suite", "test", "local", "row", 1);
            AntCore.events().subscribe(events::add);
            AntCore.events().subscribe(run::accept);
            var inbox = AntUtils.inbox();
            inbox.deliver("user", "test", "stale 123456");
            int mark = inbox.mark();
            inbox.deliver("other", "test", "unrelated");
            inbox.deliver("user", "other", "unrelated");
            assertThrows(TimeoutException.class, () -> inbox.await("user", "test", mark, Duration.ofMillis(45)));
            var delivery = CompletableFuture.runAsync(() ->
                    inbox.deliver("user", "test", "SYNTHETIC_BODY 001927"));
            var message = inbox.await("user", "test", mark, LIMIT);
            delivery.get(2, TimeUnit.SECONDS);
            assertEquals("001927", message.otp(6));
            assertTrue(message.body().startsWith("SYNTHETIC_BODY"));
            inbox.deliver("user", "test", "second");
            assertSame(message, inbox.await("user", "test", mark, LIMIT));
            assertThrows(IllegalArgumentException.class, () -> inbox.await("user", "test", mark, Duration.ZERO));
        } finally {
            System.setOut(original);
        }
        assertTrue(events.stream().anyMatch(e -> e.status() == AntEvent.Status.TIMEOUT));
        assertTrue(events.stream().anyMatch(e -> e.kind() == AntEvent.Kind.WAIT && e.status() == AntEvent.Status.PASS));
        for (String sink : java.util.List.of(events.toString(), output.toString(), Files.readString(dir.resolve("index.html")))) {
            assertFalse(sink.contains("001927"));
            assertFalse(sink.contains("SYNTHETIC_BODY"));
        }
    }

    @Test void rejectsAmbiguousOrPartialCodes() throws Exception {
        var inbox = new AntInbox();
        for (String body : java.util.List.of("1234567", "no code", "123456 and 654321")) {
            int mark = inbox.mark();
            inbox.deliver("user", "test", body);
            var message = inbox.await("user", "test", mark, LIMIT);
            assertThrows(IllegalStateException.class, () -> message.otp(6));
        }
    }

    @Test void isolatesSimultaneousCasesAndNestedInvocations() throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var jobs = new ArrayList<Future<String>>();
            for (String value : java.util.List.of("one", "two")) {
                jobs.add(pool.submit(() -> {
                    var config = AntConfig.load(getClass());
                    try (var scope = AntCore.start("worker", config)) {
                        var inbox = AntUtils.inbox();
                        inbox.deliver("user", "test", value);
                        barrier.await(5, TimeUnit.SECONDS);
                        try (var nested = AntCore.start("nested", config)) {
                            assertEquals(0, AntUtils.inbox().mark());
                        }
                        assertSame(inbox, AntUtils.inbox());
                        return inbox.await("user", "test", 0, LIMIT).body();
                    }
                }));
            }
            assertEquals("one", jobs.getFirst().get(10, TimeUnit.SECONDS));
            assertEquals("two", jobs.getLast().get(10, TimeUnit.SECONDS));
        }
    }

    @Test void checksFilesAndRejectsMalformedContent(@TempDir Path dir) throws Exception {
        var path = dir.resolve("notes.txt");
        assertThrows(IOException.class, () -> AntUtils.inspect(path));
        assertThrows(IOException.class, () -> AntUtils.readPdf(path));
        assertThrows(IOException.class, () -> AntUtils.inspect(dir));
        AntUtils.writeFile(path, "Đơn hàng");
        var file = AntUtils.inspect(path).verifySize(Files.size(path)).verifyContains("Đơn");
        assertEquals(Files.getLastModifiedTime(path).toInstant(), file.modified());
        assertThrows(AssertionFailedError.class, () -> file.verifySize(0));
        assertThrows(AssertionFailedError.class, () -> file.verifyContains("absent"));
        assertThrows(IOException.class, () -> AntUtils.readPdf(path));
        Files.write(path, new byte[]{(byte) 0xff});
        assertThrows(IOException.class, () -> AntUtils.inspect(path).verifyContains("x"));
        Files.delete(path);
    }

    @Test void extractsUnicodeAndReleasesPdf(@TempDir Path dir) throws Exception {
        Path path = dir.resolve("order.pdf");
        try (var doc = new PDDocument();
             var font = PDDocument.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
            var page = new PDPage();
            doc.addPage(page);
            doc.addPage(new PDPage());
            try (var stream = new PDPageContentStream(doc, page)) {
                stream.beginText();
                stream.setFont(PDType0Font.load(doc, font), 14);
                stream.newLineAtOffset(40, 700);
                stream.showText("Đơn hàng Đà Nẵng");
                stream.endText();
            }
            doc.save(path.toFile());
        }
        var pdf = AntUtils.readPdf(path);
        Files.delete(path);
        pdf.verifyPages(2).verifyContains("Đà Nẵng");
        assertThrows(AssertionFailedError.class, () -> pdf.verifyPages(1));
        assertThrows(AssertionFailedError.class, () -> pdf.verifyContains("missing"));
    }
}
