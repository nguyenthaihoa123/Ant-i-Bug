package ant.database;

import ant.config.AntEnvironment;
import ant.core.AntCore;
import ant.event.AntEvent.Kind;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;
import java.util.function.Function;

/** Owns one JDBC connection. Open a separate instance for each thread. */
public final class AntDatabase implements AutoCloseable {
    private final Connection connection;

    @FunctionalInterface private interface Sql<T> { T run() throws SQLException; }
    private static <T> T execute(String name, Sql<T> operation) {
        return AntCore.measure(Kind.DB, name, "JDBC", () -> {
            try { return operation.run(); }
            catch (SQLException e) { throw new IllegalStateException("JDBC " + name + " failed, SQLState " + e.getSQLState(), e); }
        });
    }

    private AntDatabase(Connection connection) { this.connection = connection; }
    public static AntDatabase connect(String url) {
        return execute("connect", () -> new AntDatabase(DriverManager.getConnection(url)));
    }
    public static AntDatabase connect(String url, String user, String password) {
        return execute("connect", () -> new AntDatabase(DriverManager.getConnection(url, user, password)));
    }
    public static AntDatabase connect(DataSource source) {
        return execute("connect", () -> new AntDatabase(source.getConnection()));
    }
    public static AntDatabase named(String name) {
        var env = AntEnvironment.current();
        String prefix = "ant.db." + name;
        String user = env.get(prefix + ".user", null);
        return user == null ? connect(env.database(name)) : connect(env.database(name), user, env.get(prefix + ".password", ""));
    }

    private static void bind(PreparedStatement statement, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) statement.setObject(i + 1, params[i]);
    }

    public int update(String sql, Object... params) {
        return execute("update", () -> {
            try (var statement = connection.prepareStatement(sql)) {
                bind(statement, params);
                return statement.executeUpdate();
            }
        });
    }

    public List<Map<String,Object>> query(String sql, Object... params) {
        return execute("query", () -> {
            try (var statement = connection.prepareStatement(sql)) {
                bind(statement, params);
                try (var result = statement.executeQuery()) {
                    var metadata = result.getMetaData();
                    var rows = new ArrayList<Map<String,Object>>();
                    while (result.next()) {
                        var row = new TreeMap<String,Object>(String.CASE_INSENSITIVE_ORDER);
                        for (int i = 1; i <= metadata.getColumnCount(); i++) {
                            String key = metadata.getColumnLabel(i);
                            if (row.containsKey(key)) throw new IllegalArgumentException("Use distinct SQL column aliases");
                            row.put(key, result.getObject(i));
                        }
                        rows.add(Collections.unmodifiableMap(row));
                    }
                    return List.copyOf(rows);
                }
            }
        });
    }

    public Map<String,Object> one(String sql, Object... params) {
        var rows = query(sql, params);
        if (rows.size() != 1) throw new IllegalStateException("Expected one row, got " + rows.size());
        return rows.getFirst();
    }

    public <T> T scalar(Class<T> type, String sql, Object... params) {
        var row = one(sql, params);
        if (row.size() != 1) throw new IllegalStateException("Expected one column");
        return type.cast(row.values().iterator().next());
    }

    public <T> T transaction(Function<AntDatabase, T> work) {
        return execute("transaction", () -> {
            if (!connection.getAutoCommit()) throw new IllegalStateException("Nested transactions are not supported");
            connection.setAutoCommit(false);
            try {
                T result = work.apply(this);
                connection.commit();
                return result;
            } catch (RuntimeException | Error | SQLException error) {
                try { connection.rollback(); }
                catch (SQLException rollback) {
                    error.addSuppressed(rollback);
                    try { connection.close(); } catch (SQLException close) { error.addSuppressed(close); }
                }
                throw error;
            } finally {
                if (!connection.isClosed()) connection.setAutoCommit(true);
            }
        });
    }

    @Override public void close() {
        execute("close", () -> { connection.close(); return null; });
    }
}
