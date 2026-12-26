package ant.utils;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExcelFiles {
    private ExcelFiles() {}

    static List<List<String>> read(Path file, String sheetName) throws IOException {
        try (var input = Files.newInputStream(file); Workbook book = WorkbookFactory.create(input)) {
            Sheet sheet = book.getSheet(sheetName);
            if (sheet == null) throw new IllegalArgumentException("Unknown sheet " + sheetName);
            var formatter = new DataFormatter(Locale.ROOT);
            formatter.setUseCachedValuesForFormulaCells(true);
            var rows = new ArrayList<List<String>>();
            for (int i = 0; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                List<String> values = new ArrayList<>();
                if (row != null) {
                    for (int j = 0; j < row.getLastCellNum(); j++) {
                        values.add(formatter.formatCellValue(row.getCell(j)));
                    }
                }
                rows.add(List.copyOf(values));
            }
            return List.copyOf(rows);
        }
    }

    static void write(Path file, String sheetName, List<? extends List<?>> rows) throws IOException {
        if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            throw new IllegalArgumentException("Expected .xlsx output");
        }
        try (Workbook book = new XSSFWorkbook()) {
            Sheet sheet = book.createSheet(sheetName);
            for (var values : rows) {
                Row row = sheet.createRow(sheet.getPhysicalNumberOfRows());
                for (int j = 0; j < values.size(); j++) {
                    Object value = values.get(j);
                    Cell cell = row.createCell(j);
                    if (value instanceof Number n) cell.setCellValue(n.doubleValue());
                    else if (value instanceof Boolean b) cell.setCellValue(b);
                    else if (value != null) cell.setCellValue(value.toString());
                }
            }
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (var out = Files.newOutputStream(file)) {
                book.write(out);
            }
        }
    }
}
