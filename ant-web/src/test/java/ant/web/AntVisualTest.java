package ant.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opentest4j.AssertionFailedError;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertThrows;

class AntVisualTest {
    @TempDir Path dir;

    private static byte[] png(int width, int height, int changed) throws IOException {
        var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < changed; i++) image.setRGB(i % width, i / width, 0xffffff);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }

    @Test void acceptsUpToAndIncludingThePixelLimit() throws IOException {
        Path baseline = Files.write(dir.resolve("baseline.png"), png(360, 740, 0));
        AntVisual.compare(baseline, png(360, 740, 1997), 0.0075, dir);
        byte[] exact = png(360, 740, 1998);
        AntVisual.compare(baseline, exact, 0.0075, dir);
        assertThrows(AssertionFailedError.class,
                () -> AntVisual.compare(baseline, exact, Math.nextDown(0.0075), dir));
        assertThrows(AssertionFailedError.class,
                () -> AntVisual.compare(baseline, png(360, 740, 1999), 0.0075, dir));
    }

    @Test void preservesExactThresholdsAtOtherResolutions() throws IOException {
        Path small = Files.write(dir.resolve("small.png"), png(100, 100, 0));
        AntVisual.compare(small, png(100, 100, 7), 0.0007, dir);
        Path large = Files.write(dir.resolve("large.png"), png(1920, 1080, 0));
        AntVisual.compare(large, png(1920, 1080, 15552), 0.0075, dir);
    }

    @Test void requiresEqualDimensionsAndExactPixelsAtZero() throws IOException {
        Path baseline = Files.write(dir.resolve("baseline.png"), png(2, 2, 0));
        AntVisual.compare(baseline, png(2, 2, 0), 0, dir);
        assertThrows(AssertionFailedError.class, () -> AntVisual.compare(baseline, png(2, 2, 1), 0, dir));
        assertThrows(AssertionFailedError.class, () -> AntVisual.compare(baseline, png(1, 2, 0), 1, dir));
    }
}
