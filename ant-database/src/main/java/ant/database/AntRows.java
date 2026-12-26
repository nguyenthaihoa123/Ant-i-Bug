package ant.database;

import ant.core.AntCore;
import ant.event.AntEvent.Kind;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Checks an existing query result without executing the SQL again. Row indexes start at zero. */
public final class AntRows {
    private final List<Map<String, Object>> rows;
    private final boolean soft;

    private AntRows(List<Map<String, Object>> rows, boolean soft) {
        this.rows = Objects.requireNonNull(rows);
        this.soft = soft;
    }

    public static AntRows verify(List<Map<String, Object>> rows) { return new AntRows(rows, false); }
    public static AntRows softVerify(List<Map<String, Object>> rows) { return new AntRows(rows, true); }

    public AntRows count(int expected) {
        if (expected < 0) throw new IllegalArgumentException("Negative row count");
        return check("verifyRowCount", () -> {
            if (rows.size() != expected) throw new Mismatch("Expected " + expected + " rows, got " + rows.size());
        });
    }

    public AntRows cell(int index, String column, Object expected) {
        if (index < 0 || column.isBlank()) throw new IllegalArgumentException("Invalid row or column");
        return check("verifyCell", () -> {
            if (index >= rows.size()) throw new Mismatch("Missing row " + index);
            var row = rows.get(index);
            if (!row.containsKey(column)) throw new Mismatch("Missing column at row " + index);
            if (!Objects.deepEquals(expected, row.get(column))) throw new Mismatch("Cell mismatch at row " + index);
        });
    }

    private AntRows check(String operation, Runnable assertion) {
        var failures = soft ? AntCore.softFailures() : null;
        try {
            AntCore.run(Kind.ASSERT, operation, "JDBC", assertion);
        } catch (Mismatch error) {
            if (!soft) throw error;
            failures.add(error);
        }
        return this;
    }

    private static final class Mismatch extends AssertionError {
        Mismatch(String message) { super(message); }
    }
}
