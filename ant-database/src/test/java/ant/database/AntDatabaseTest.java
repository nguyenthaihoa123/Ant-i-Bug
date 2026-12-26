package ant.database;

import ant.core.AntCore;
import ant.config.AntConfig;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class AntDatabaseTest {
    @Test void checksMissingRowsColumnsAndSqlNullSeparately() {
        try (var scope = AntCore.start("rows", AntConfig.load(getClass()));
             var db = AntDatabase.connect("jdbc:h2:mem:" + UUID.randomUUID())) {
            var rows = db.query("SELECT CAST(? AS INT) AS id, CAST(NULL AS VARCHAR) AS title", 7);
            AntRows.verify(rows).count(1).cell(0, "id", 7).cell(0, "TITLE", null);
            assertThrows(AssertionError.class, () -> AntRows.verify(rows).cell(0, "missing", null));
            assertTrue(AntCore.softFailures().isEmpty());
            AntRows.softVerify(rows).count(2).cell(1, "id", null).cell(0, "missing", null)
                    .cell(0, "id", 8).cell(0, "title", null);
            assertThrows(IllegalArgumentException.class, () -> AntRows.softVerify(rows).cell(-1, "id", 7));
            assertThrows(IllegalStateException.class, () -> db.query("SELECT * FROM no_such_table"));
            assertEquals(4, AntCore.softFailures().size());
        }
    }

    @Test void isolatesTransactionsAndPreservesNullAndApostrophes() {
        String url = "jdbc:h2:mem:" + UUID.randomUUID();
        try (var writer = AntDatabase.connect(url); var reader = AntDatabase.connect(url)) {
            writer.update("CREATE TABLE notes(id INT PRIMARY KEY, title VARCHAR)");
            String title = "O'Neil · Đơn hàng";
            int count = writer.transaction(tx -> {
                int affected = tx.update("INSERT INTO notes VALUES (?, ?)", 1, title);
                assertEquals(0L, reader.scalar(Long.class, "SELECT COUNT(*) FROM notes"));
                return affected;
            });
            assertEquals(1, count);
            assertEquals(title, reader.one("SELECT title FROM notes WHERE id=?", 1).get("title"));
            assertThrows(IllegalArgumentException.class, () -> writer.transaction(tx -> {
                tx.update("DELETE FROM notes");
                throw new IllegalArgumentException("rollback");
            }));
            assertEquals(1L, reader.scalar(Long.class, "SELECT COUNT(*) FROM notes"));
            writer.update("INSERT INTO notes VALUES (?, ?)", 2, null);
            assertNull(reader.scalar(String.class, "SELECT title FROM notes WHERE id=?", 2));
            assertThrows(IllegalStateException.class, () -> reader.one("SELECT * FROM notes"));
        }
    }
}
