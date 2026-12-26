package ant.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class DataSourceTest {
    @Test @ExtendWith(AntDataExtension.class)
    @AntData(value = "data/orders.csv", cases = "south", mapping = {"Case=caseName", "City=city"}, seed = 42)
    void selected() throws Exception {
        assertEquals("Đà Nẵng, \"VN\"", AntMapData.mapData("#city"));
        assertEquals("0012", AntMapData.mapData("#code"));
        assertTrue(AntMapData.node("#qty").isInt());
        assertTrue(AntMapData.node("#active").booleanValue());
        assertTrue(AntMapData.node("#missing").isNull());
        assertEquals("", AntMapData.mapData("#empty"));
        assertThrows(IllegalArgumentException.class, () -> AntMapData.mapData("#City"));
        assertEquals(rows("all").get(1).resolved(42, "").data().get("id"), AntMapData.node("#id"));
    }

    @AntData(value = "data/orders.csv", mapping = {"Case=caseName", "City=city"})
    void all() {}

    @AntData(value = "data/orders.yaml", mapping = {"Case=caseName", "City=city"}, cases = {"south", "north"})
    void yaml() {}

    @AntData(value = "data/orders.csv", cases = "MARK_MISSING", mapping = "Case=caseName")
    void missing() {}

    @AntData(value = "data/orders.csv", mapping = "Case=qty")
    void collision() {}

    @AntData(value = "data/orders.csv", mapping = "Unknown=city")
    void badMapping() {}

    private static List<AntDataExtension.Row> rows(String method) throws Exception {
        var annotation = DataSourceTest.class.getDeclaredMethod(method).getAnnotation(AntData.class);
        return AntDataExtension.load(DataSourceTest.class, annotation, false);
    }

    @Test void preservesSourceOrderAndTypes() throws Exception {
        var csv = rows("all");
        assertEquals(2, csv.size());
        var yaml = rows("yaml");
        for (int i = 0; i < csv.size(); i++) {
            assertEquals(csv.get(i).index(), yaml.get(i).index());
            assertEquals(csv.get(i).data(), yaml.get(i).data());
        }
        var selected = rows("selected").getFirst();
        assertEquals(2, selected.index());
        assertEquals("south", selected.name());
        var expected = new ObjectMapper().readTree("""
                {"caseName":"south","city":"Đà Nẵng, \\"VN\\"","code":"0012","qty":2,
                "active":true,"empty":"","missing":null,"id":"${uuid}"}
                """);
        assertEquals(expected, selected.data());
        assertEquals(expected, workbook(false).get(0));
    }

    private static JsonNode workbook(boolean formula) throws Exception {
        try (var book = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = book.createSheet();
            var header = sheet.createRow(0);
            var keys = List.of("caseName", "city", "code", "qty", "active", "empty", "missing", "id");
            for (int i = 0; i < keys.size(); i++) header.createCell(i).setCellValue(keys.get(i));
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("south");
            row.createCell(1).setCellValue("Đà Nẵng, \"VN\"");
            row.createCell(2).setCellValue("0012");
            if (formula) row.createCell(3).setCellFormula("1+1");
            else row.createCell(3).setCellValue(2);
            row.createCell(4).setCellValue(true);
            row.createCell(5).setCellValue("");
            row.createCell(7).setCellValue("${uuid}");
            book.write(out);
            return AntDataSource.read("orders.xlsx", new ByteArrayInputStream(out.toByteArray()));
        }
    }

    private static JsonNode parse(String format, String content) {
        return AntDataSource.read("input." + format, new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    @Test void handlesBomAndQuotedNewlines() {
        assertEquals("one\ntwo", parse("csv", "\ufeffname\n\"one\ntwo\"").get(0).get("name").asText());
    }

    @Test void rejectsUnsafeOrAmbiguousInputWithoutEchoingValues() {
        for (var check : List.<org.junit.jupiter.api.function.Executable>of(
                () -> rows("missing"), () -> rows("collision"), () -> rows("badMapping"),
                () -> parse("csv", "a, a\nMARK,1"), () -> parse("csv", "a,b\nMARK"),
                () -> parse("csv", "a\n\"MARK"), () -> parse("yaml", "a: MARK\na: 2"),
                () -> parse("yaml", "a: !!java.lang.Object MARK"), () -> parse("yaml", "a: [MARK"),
                () -> parse("json", "{\"a\":\"MARK\",\"a\":1}"), () -> workbook(true))) {
            var error = assertThrows(ExtensionConfigurationException.class, check);
            assertFalse(error.getMessage().contains("MARK"));
            assertNull(error.getCause());
        }
    }

    @Test void seedCoversNestedRandomValuesAndKeepsSourceUnmodified() {
        var source = parse("json", """
                {"profile":["${randomEmail}", "${randomPhone}", "${randomName}"],
                 "code":"${randomDigits:8}-${randomString:6}", "id":"${uuid}"}
                """);
        var row = new AntDataExtension.Row("/nested.json", 1, source);
        var first = row.resolved(0, "API").data();
        assertEquals(first, row.resolved(0, "API").data());
        assertNotEquals(first, row.resolved(1, "API").data());
        assertTrue(first.at("/profile/0").asText().endsWith("@example.test"));
        assertTrue(first.at("/profile/1").asText().matches("09[0-9]{8}"));
        assertTrue(first.at("/profile/2").asText().startsWith("Ant "));
        assertTrue(first.path("code").asText().matches("[0-9]{8}-[a-z0-9]{6}"));
        assertEquals(4, java.util.UUID.fromString(first.path("id").asText()).version());
        assertEquals("${uuid}", source.path("id").asText());
    }

    @Test void seededWorkersAreIndependentAndRepeatable() throws Exception {
        var rows = rows("all");
        var first = rows.getFirst().resolved(42, "CHROMIUM");
        assertNotEquals(first.data().get("id"), rows.getLast().resolved(42, "CHROMIUM").data().get("id"));
        assertNotEquals(first, rows.getFirst().resolved(42, "FIREFOX"));
        assertNotEquals(first, rows.getFirst().resolved(43, "CHROMIUM"));
        IntStream.range(0, 32).parallel().forEach(i -> {
            var row = rows.get(i % 2).resolved(42, "CHROMIUM");
            var scope = AntMapData.activate(row.resource(), row.data());
            try {
                assertEquals(i % 2 == 0 ? "north" : "south", AntMapData.mapData("#caseName"));
                if (i % 2 == 0) assertEquals(first.data().get("id"), AntMapData.node("#id"));
            } finally {
                scope.close();
            }
            assertThrows(IllegalStateException.class, () -> AntMapData.mapData("#id"));
        });
    }
}
