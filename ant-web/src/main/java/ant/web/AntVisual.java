package ant.web;

import org.opentest4j.AssertionFailedError;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class AntVisual {
    private AntVisual() {}

    static void compare(Path baseline, byte[] png, double tolerance, Path folder) throws IOException {
        if (!Double.isFinite(tolerance) || tolerance < 0 || tolerance > 1) {
            throw new IllegalArgumentException("Visual tolerance must be between 0 and 1");
        }
        if (!Files.isRegularFile(baseline)) throw new AssertionFailedError("Missing visual baseline");
        var expected = ImageIO.read(baseline.toFile());
        var actual = ImageIO.read(new ByteArrayInputStream(png));
        if (expected == null || actual == null) throw new AssertionFailedError("Invalid visual image");
        int width = actual.getWidth(), height = actual.getHeight();
        boolean resized = width != expected.getWidth() || height != expected.getHeight();
        var diff = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        long changed = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (x >= expected.getWidth() || y >= expected.getHeight()
                        || actual.getRGB(x, y) != expected.getRGB(x, y)) {
                    changed++;
                    diff.setRGB(x, y, 0xffff2050);
                }
            }
        }
        ImageIO.write(expected, "png", folder.resolve("expected.png").toFile());
        ImageIO.write(diff, "png", folder.resolve("diff.png").toFile());
        if (resized) throw new AssertionFailedError("Visual dimensions differ");
        if (changed / ((double) width * height) > tolerance) {
            throw new AssertionFailedError("Visual mismatch: " + changed + " pixels differ");
        }
    }
}
