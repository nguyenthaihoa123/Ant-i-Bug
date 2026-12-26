package ant.data;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.apache.commons.csv.CSVFormat;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;

final class AntDataSource {
    private static final ObjectMapper JSON = strict(new ObjectMapper());
    private static final YAMLFactory FACTORY = new YAMLFactory();
    private static final ObjectMapper YAML = strict(new ObjectMapper(FACTORY));
    private static final Pattern NUMBER = Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[Ee][+-]?[0-9]+)?");

    private AntDataSource() {}

    private static ObjectMapper strict(ObjectMapper mapper) {
        return mapper.enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    static JsonNode read(String path, InputStream input) {
        String format = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        try {
            return switch (format) {
                case "csv" -> csv(input);
                case "xlsx" -> workbook(input);
                case "yaml", "yml" -> yaml(input);
                case "json" -> JSON.readTree(input);
                default -> throw new ExtensionConfigurationException("Unsupported @AntData format");
            };
        } catch (ExtensionConfigurationException safe) {
            throw safe;
        } catch (IOException | RuntimeException invalid) {
            // Parser messages and causes can contain source values.
            throw new ExtensionConfigurationException("Invalid " + format + " test data");
        }
    }

    private static JsonNode yaml(InputStream input) throws IOException {
        byte[] bytes = input.readAllBytes();
        try (var parser = FACTORY.createParser(bytes)) {
            while (parser.nextToken() != null) {
                if (parser.getTypeId() != null || parser.isCurrentAlias()) {
                    throw new ExtensionConfigurationException("YAML tags and aliases are not supported");
                }
            }
        }
        return YAML.readTree(bytes);
    }

    private static ArrayNode csv(InputStream input) throws IOException {
        var rows = JSON.createArrayNode();
        var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()));
        reader.mark(1);
        if (reader.read() != 0xfeff) reader.reset();
        try (var parser = CSVFormat.RFC4180.parse(reader)) {
            var records = parser.iterator();
            if (!records.hasNext()) throw new ExtensionConfigurationException("Missing CSV header");
            var keys = headers(records.next().toList());
            while (records.hasNext()) {
                var record = records.next();
                if (record.size() != keys.size()) throw width(rows.size() + 1);
                var row = rows.addObject();
                for (int i = 0; i < keys.size(); i++) {
                    String text = record.get(i);
                    boolean typed = text.equals("true") || text.equals("false") || text.equals("null")
                            || NUMBER.matcher(text).matches();
                    row.set(keys.get(i), typed ? JSON.readTree(text) : TextNode.valueOf(text));
                }
            }
        }
        return rows;
    }

    private static ArrayNode workbook(InputStream input) throws IOException {
        var rows = JSON.createArrayNode();
        try (var book = new XSSFWorkbook(input)) {
            var sheet = book.getSheetAt(0);
            var header = sheet.getRow(0);
            if (header == null) throw new ExtensionConfigurationException("Missing XLSX header");
            var names = new ArrayList<String>();
            for (int i = 0; i < header.getLastCellNum(); i++) {
                names.add(cell(header.getCell(i)).textValue());
            }
            var keys = headers(names);
            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                var record = sheet.getRow(i);
                if (record == null || record.getLastCellNum() < 1 || record.getLastCellNum() > keys.size()) {
                    throw width(i);
                }
                var row = rows.addObject();
                for (int j = 0; j < keys.size(); j++) row.set(keys.get(j), cell(record.getCell(j)));
            }
        }
        return rows;
    }

    private static JsonNode cell(Cell cell) throws IOException {
        if (cell == null) return NullNode.instance;
        return switch (cell.getCellType()) {
            case BLANK -> NullNode.instance;
            case STRING -> TextNode.valueOf(cell.getStringCellValue());
            case BOOLEAN -> BooleanNode.valueOf(cell.getBooleanCellValue());
            case NUMERIC -> JSON.readTree(java.math.BigDecimal.valueOf(cell.getNumericCellValue())
                    .stripTrailingZeros().toPlainString());
            default -> throw new ExtensionConfigurationException("Unsupported XLSX cell at " + cell.getAddress());
        };
    }

    private static ExtensionConfigurationException width(int index) {
        return new ExtensionConfigurationException("Invalid column count at data row " + index);
    }

    private static List<String> headers(List<String> names) {
        var keys = new LinkedHashSet<String>();
        for (var name : names) {
            if (name == null || name.isBlank() || !keys.add(name.strip())) {
                throw new ExtensionConfigurationException("Empty or duplicate header at column " + (keys.size() + 1));
            }
        }
        if (keys.isEmpty()) throw new ExtensionConfigurationException("Missing header");
        return List.copyOf(keys);
    }
}
