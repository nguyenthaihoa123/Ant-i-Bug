package ant.utils;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class AntUtilsTest {
    @Test void fileAndExcel(@TempDir Path folder) throws Exception {
        Path text = folder.resolve("sub/data.txt");
        AntUtils.writeFile(text, "Đăng nhập");
        assertEquals("Đăng nhập", AntUtils.readFile(text));
        assertTrue(AntUtils.fileExists(text));
        Path book = folder.resolve("data.xlsx");
        AntUtils.writeExcel(book, "Data", List.of(List.of("Mã","Tên","Tổng"), List.of("001","Hà Nội",42),
                List.of("=1+2", "", true)));
        var rows = AntUtils.readExcel(book, "Data");
        assertEquals(List.of("001","Hà Nội","42"), rows.get(1));
        assertEquals(List.of("=1+2","","TRUE"), rows.get(2));
        assertThrows(IllegalArgumentException.class, () -> AntUtils.readExcel(book, "Wrong"));
    }

    @Test void datesAndRandom() {
        assertEquals("29/02/2024", AntUtils.addDays("28/02/2024", 1, "dd/MM/yyyy"));
        assertEquals(AntUtils.today("yyyy-MM-dd"), AntUtils.dateFromToday(0, "yyyy-MM-dd"));
        assertEquals(9, AntUtils.randomInt(9,10));
        assertTrue(AntUtils.randomString(25).matches("[a-zA-Z0-9]{25}"));
        assertTrue(AntUtils.randomDigits(8).matches("[0-9]{8}"));
        assertTrue(AntUtils.randomEmail().endsWith("@example.test"));
        assertThrows(IllegalArgumentException.class, () -> AntUtils.randomDigits(-1));
    }
}
