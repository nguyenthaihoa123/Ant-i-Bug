package ant.utils;

import ant.web.AntWebElement;
import ant.web.AntWebElements;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class AntUtils {
    private AntUtils() {}

    public static String today(String pattern) { return dateFromToday(0, pattern); }

    public static String now(String pattern) {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern(pattern));
    }

    public static String dateFromToday(long days, String pattern) {
        return LocalDate.now().plusDays(days).format(DateTimeFormatter.ofPattern(pattern));
    }

    public static String addDays(String date, long days, String pattern) {
        var format = DateTimeFormatter.ofPattern(pattern);
        return LocalDate.parse(date, format).plusDays(days).format(format);
    }

    public static int randomInt(int minInclusive, int maxExclusive) {
        return ThreadLocalRandom.current().nextInt(minInclusive, maxExclusive);
    }

    private static String random(int length, String alphabet) {
        if (length < 0) throw new IllegalArgumentException("Negative length");
        StringBuilder result = new StringBuilder(length);
        for (int i = 0; i < length; i++) result.append(alphabet.charAt(randomInt(0, alphabet.length())));
        return result.toString();
    }

    public static String randomDigits(int length) { return random(length, "0123456789"); }
    public static String randomString(int length) {
        return random(length, "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789");
    }
    public static String uuid() { return UUID.randomUUID().toString(); }
    public static String randomEmail() { return "ant-" + uuid() + "@example.test"; }

    /** One in-memory fake per Ant invocation. Pass this instance to a fixture on another thread. */
    public static AntInbox inbox() {
        return ant.core.AntCore.service(AntInbox.class, AntInbox::new);
    }

    public static AntFile inspect(Path path) throws IOException {
        return AntFile.read(path);
    }

    public static AntPdf readPdf(Path path) throws IOException {
        return AntPdf.read(path);
    }

    public static boolean fileExists(Path file) { return Files.isRegularFile(file); }
    public static String readFile(Path file) throws IOException { return Files.readString(file); }
    public static void writeFile(Path file, String content) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, content);
    }
    public static List<List<String>> readExcel(Path file, String sheet) throws IOException {
        return ExcelFiles.read(file, sheet);
    }
    public static void writeExcel(Path file, String sheet, List<? extends List<?>> rows) throws IOException {
        ExcelFiles.write(file, sheet, rows);
    }

    public static AntWebElement setWebElementByParam(AntWebElement template, Object... values) {
        return template.withParams(values);
    }

    public static AntWebElements setWebElementByParam(AntWebElements template, Object... values) {
        return template.withParams(values);
    }
}
