package com.reactor.rust.cache.jdbc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.function.BiConsumer;

public abstract class JdbcRepository implements AutoCloseable {

    private final DataSource dataSource;
    private final boolean schemaInit;
    private volatile boolean initialized;

    protected JdbcRepository(DataSource dataSource, boolean schemaInit) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.schemaInit = schemaInit;
    }

    protected final void ensureInitialized() {
        if (!schemaInit || initialized) {
            return;
        }
        synchronized (this) {
            if (initialized) {
                return;
            }
            try (Connection connection = dataSource.getConnection()) {
                initializeSchema(connection);
                initialized = true;
            } catch (Exception e) {
                throw new IllegalStateException("JDBC schema initialization failed", e);
            }
        }
    }

    protected void initializeSchema(Connection connection) throws Exception {
        // Default: no schema bootstrap. Samples can override for local/demo databases.
    }

    protected final com.reactor.rust.jdbc.JdbcTransactions transactions() {
        return new com.reactor.rust.jdbc.JdbcTransactions(dataSource, this::ensureInitialized);
    }

    protected final <T> List<T> query(
            String operation,
            String sql,
            SqlBinder binder,
            RowMapper<T> mapper) {
        ensureInitialized();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet resultSet = statement.executeQuery()) {
                List<T> rows = new ArrayList<>();
                while (resultSet.next()) {
                    rows.add(mapper.map(resultSet));
                }
                return rows;
            }
        } catch (Exception e) {
            throw new IllegalStateException(operation + " failed", e);
        }
    }

    protected final <T> T queryOne(
            String operation,
            String sql,
            SqlBinder binder,
            RowMapper<T> mapper,
            T emptyValue) {
        ensureInitialized();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet resultSet = statement.executeQuery()) {
                return resultSet.next() ? mapper.map(resultSet) : emptyValue;
            }
        } catch (Exception e) {
            throw new IllegalStateException(operation + " failed", e);
        }
    }

    /** Streams ordered groups through a bounded PostgreSQL cursor, never retaining all groups. */
    protected final <T, K> void forEachQueryGroup(String operation, String sql, SqlBinder binder,
            RowMapper<T> mapper, Function<T, K> key, int maxGroups, int maxRowsPerGroup,
            BiConsumer<K, List<T>> consumer) {
        forEachQueryGroup(operation, sql, null, binder, mapper, key, maxGroups, maxRowsPerGroup, consumer);
    }

    /** Uses one autocommit read for a small complete result, otherwise the original cursor. */
    protected final <T, K> void forEachQueryGroup(String operation, GroupQuery query, SqlBinder binder,
            RowMapper<T> mapper, Function<T, K> key, int maxGroups, int maxRowsPerGroup,
            BiConsumer<K, List<T>> consumer) {
        Objects.requireNonNull(query, "query");
        forEachQueryGroup(operation, query.sql, query.probe, binder, mapper, key,
                maxGroups, maxRowsPerGroup, consumer);
    }

    private <T, K> void forEachQueryGroup(String operation, String sql, String probe, SqlBinder binder,
            RowMapper<T> mapper, Function<T, K> key, int maxGroups, int maxRowsPerGroup,
            BiConsumer<K, List<T>> consumer) {
        executeGroupQuery(operation, sql, probe, binder, maxGroups, maxRowsPerGroup,
                (result, firstReady) -> consumeGroups(result, firstReady, mapper, key,
                        maxGroups, maxRowsPerGroup, consumer));
    }

    /**
     * Visits ordered groups without row DTOs or group lists. Each group must be consumed
     * exactly once, synchronously inside its callback; neither group nor JDBC row may escape.
     * The key reader must not advance the result set. A probe overflow never replays callbacks.
     */
    protected final <K> void forEachRawQueryGroup(String operation, GroupQuery query, SqlBinder binder,
            RowMapper<K> key, int maxGroups, int maxRowsPerGroup, GroupVisitor<K> consumer) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(consumer, "consumer");
        executeGroupQuery(operation, query.sql, query.probe, binder, maxGroups, maxRowsPerGroup,
                (result, firstReady) -> consumeRawGroups(result, firstReady, key,
                        maxGroups, maxRowsPerGroup, consumer));
    }

    private void executeGroupQuery(String operation, String sql, String probe, SqlBinder binder,
            int maxGroups, int maxRowsPerGroup, GroupResultConsumer consumer) {
        if (maxGroups < 1 || maxRowsPerGroup < 1) throw new IllegalArgumentException("Group bounds must be positive");
        try {
            checkGroupCancellation();
            ensureInitialized();
            try (Connection connection = dataSource.getConnection()) {
                boolean autoCommit = connection.getAutoCommit();
                if (probe != null && autoCommit && consumeGroupProbe(connection, probe, binder, consumer)) return;
                consumeGroupCursor(connection, sql, binder, maxRowsPerGroup, autoCommit, consumer);
            }
        } catch (Exception e) {
            throw new IllegalStateException(operation + " failed", e);
        }
    }

    private static boolean consumeGroupProbe(Connection connection, String probe, SqlBinder binder,
            GroupResultConsumer consumer) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(probe)) {
            binder.bind(statement);
            try (ResultSet result = statement.executeQuery()) {
                checkGroupCancellation();
                if (!result.next()) return true;
                // Overflow is detected before any callback, so the cursor never replays user code.
                if (result.getBoolean(result.getMetaData().getColumnCount())) return false;
                consumer.accept(result, true);
                checkGroupCancellation();
                return true;
            }
        }
    }

    private static void consumeGroupCursor(Connection connection, String sql, SqlBinder binder,
            int maxRowsPerGroup, boolean autoCommit, GroupResultConsumer consumer) throws Exception {
        checkGroupCancellation();
        connection.setAutoCommit(false);
        try {
            consumeGroupStatement(connection, sql, binder, maxRowsPerGroup, consumer);
        } finally {
            // This helper owns the cursor transaction, including callback and preparation failures.
            try {
                connection.rollback();
            } finally {
                connection.setAutoCommit(autoCommit);
            }
        }
    }

    private static void consumeGroupStatement(Connection connection, String sql, SqlBinder binder,
            int maxRowsPerGroup, GroupResultConsumer consumer) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            // Group consumption peeks at the next row to detect its boundary or EOF.
            // Keep that lookahead in the page without exceeding the existing 256-row cap.
            statement.setFetchSize(Math.min(255, maxRowsPerGroup) + 1);
            binder.bind(statement);
            consumeGroupResult(statement, consumer);
        }
    }

    private static void consumeGroupResult(PreparedStatement statement,
            GroupResultConsumer consumer) throws Exception {
        try (ResultSet result = statement.executeQuery()) {
            consumer.accept(result, false);
            checkGroupCancellation();
        }
    }

    private static <T, K> void consumeGroups(ResultSet result, boolean firstReady,
            RowMapper<T> mapper, Function<T, K> key, int maxGroups, int maxRowsPerGroup,
            BiConsumer<K, List<T>> consumer) throws Exception {
        K current = null;
        List<T> group = new ArrayList<>(Math.min(16, maxRowsPerGroup));
        int groups = 0;
        boolean ready = firstReady || result.next();
        while (ready) {
            checkGroupCancellation();
            T value = mapper.map(result);
            K next = key.apply(value);
            if (!group.isEmpty() && !Objects.equals(current, next)) {
                if (++groups > maxGroups) throw new IllegalStateException("Query group bound exceeded");
                consumer.accept(current, group);
                group = new ArrayList<>(Math.min(16, maxRowsPerGroup));
            }
            current = next;
            if (group.size() == maxRowsPerGroup) throw new IllegalStateException("Query row bound exceeded");
            group.add(value);
            ready = result.next();
        }
        if (!group.isEmpty()) {
            checkGroupCancellation();
            if (++groups > maxGroups) throw new IllegalStateException("Query group bound exceeded");
            consumer.accept(current, group);
        }
    }

    private static <K> void consumeRawGroups(ResultSet result, boolean firstReady, RowMapper<K> key,
            int maxGroups, int maxRowsPerGroup, GroupVisitor<K> consumer) throws Exception {
        checkGroupCancellation();
        boolean ready = firstReady || result.next();
        K current = ready ? key.map(result) : null;
        int groups = 0;
        while (ready) {
            checkGroupCancellation();
            if (++groups > maxGroups) throw new IllegalStateException("Query group bound exceeded");
            ScopedGroup<K> group = new ScopedGroup<>(result, key, current, maxRowsPerGroup);
            try {
                consumer.accept(group);
                if (!group.complete) throw new IllegalStateException("Query group was not fully consumed");
                checkGroupCancellation();
                ready = group.nextReady;
                current = group.nextKey;
            } finally {
                group.active = false;
                group.result = null;
                group.keyReader = null;
                group.nextKey = null;
            }
        }
    }

    private static void checkGroupCancellation() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("Grouped query cancelled");
    }

    @FunctionalInterface
    private interface GroupResultConsumer {
        void accept(ResultSet result, boolean firstReady) throws Exception;
    }

    @FunctionalInterface
    public interface GroupVisitor<K> {
        void accept(ScopedGroup<K> group) throws Exception;
    }

    @FunctionalInterface
    public interface RowVisitor {
        /** The current row is borrowed only for this call; do not retain or advance it. */
        void accept(ResultSet row) throws Exception;
    }

    /** Single-pass, callback-scoped access to one group; not an asynchronous cursor. */
    public static final class ScopedGroup<K> {
        private ResultSet result;
        private RowMapper<K> keyReader;
        private final K key;
        private final int maxRows;
        private final Thread owner = Thread.currentThread();
        private boolean active = true;
        private boolean started;
        private boolean complete;
        private boolean nextReady;
        private K nextKey;

        private ScopedGroup(ResultSet result, RowMapper<K> keyReader, K key, int maxRows) {
            this.result = result;
            this.keyReader = keyReader;
            this.key = key;
            this.maxRows = maxRows;
        }

        public K key() {
            ensureActive();
            return key;
        }

        public int forEachRow(RowVisitor visitor) throws Exception {
            ensureActive();
            Objects.requireNonNull(visitor, "visitor");
            if (started) throw new IllegalStateException("Query group is single-pass");
            started = true;
            int rows = 0;
            do {
                checkGroupCancellation();
                if (rows == maxRows) throw new IllegalStateException("Query row bound exceeded");
                visitor.accept(result);
                rows++;
            } while (advanceRow());
            return rows;
        }

        // Keep cursor/key traversal separate from the caller's serialization callback.
        private boolean advanceRow() throws Exception {
            checkGroupCancellation();
            if (result.next()) {
                K next = keyReader.map(result);
                if (Objects.equals(key, next)) return true;
                nextKey = next;
                nextReady = true;
            }
            complete = true;
            return false;
        }

        private void ensureActive() {
            if (Thread.currentThread() != owner || !active)
                throw new IllegalStateException("Query group is outside its synchronous callback");
        }
    }

    /** Startup-only SQL plan. Bounded probes may repeat the binder, but never a consumer. */
    protected static final class GroupQuery {
        private final String sql;
        private final String probe;

        private GroupQuery(String sql, String probe) {
            this.sql = sql;
            this.probe = probe;
        }

        /** Known bulk reads skip the speculative small-result query; row/group limits still apply. */
        public static GroupQuery cursor(String sql) {
            return new GroupQuery(normalize(sql), null);
        }

        public static GroupQuery bounded(String sql, int probeRows, String orderBy) {
            String original = normalize(sql);
            if (probeRows < 1 || probeRows > 256) throw new IllegalArgumentException("Probe rows must be 1..256");
            if (!isValidOrderByList(orderBy))
                throw new IllegalArgumentException("Group order must be a literal list of column names");
            String probe = "with reactor_group_probe as (select * from (" + original
                    + ") reactor_group_source limit " + (probeRows + 1) + ") "
                    + "select reactor_group_probe.*, (select count(*) > " + probeRows
                    + " from reactor_group_probe) as reactor_group_overflow from reactor_group_probe order by " + orderBy;
            return new GroupQuery(original, probe);
        }

        private static boolean isValidOrderByList(String orderBy) {
            if (orderBy == null || orderBy.isEmpty()) return false;
            int len = orderBy.length();
            int i = 0;
            while (true) {
                if (i >= len || !isIdentStart(orderBy.charAt(i))) return false;
                i++;
                while (i < len && isIdentPart(orderBy.charAt(i))) i++;
                while (i < len && isAsciiWhitespace(orderBy.charAt(i))) i++;
                if (i == len) return true;
                if (orderBy.charAt(i) != ',') return false;
                i++;
                while (i < len && isAsciiWhitespace(orderBy.charAt(i))) i++;
            }
        }

        private static boolean isIdentStart(char c) {
            return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
        }

        private static boolean isIdentPart(char c) {
            return isIdentStart(c) || (c >= '0' && c <= '9');
        }

        private static boolean isAsciiWhitespace(char c) {
            return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == 0x0B;
        }

        private static String normalize(String sql) {
            if (sql == null || sql.isBlank()) throw new IllegalArgumentException("Group SQL must not be blank");
            String original = sql.strip();
            return original.endsWith(";") ? original.substring(0, original.length() - 1) : original;
        }
    }

    protected final int update(String operation, String sql, SqlBinder binder) {
        ensureInitialized();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException(operation + " failed", e);
        }
    }

    protected final List<String> queryStrings(String operation, String sql, String columnName) {
        List<String> raw = query(operation, sql, SqlBinder.none(), new StringColumnMapper(columnName));
        List<String> values = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            String v = raw.get(i);
            if (v != null && !v.isBlank()) values.add(v);
        }
        return values;
    }

    private static final class StringColumnMapper implements RowMapper<String> {
        private final String columnName;

        private StringColumnMapper(String columnName) {
            this.columnName = columnName;
        }

        @Override
        public String map(ResultSet row) throws Exception {
            return row.getString(columnName);
        }
    }

    private static final SqlBinder NOOP_BINDER = new SqlBinder() {
        @Override
        public void bind(PreparedStatement statement) {}
    };

    protected final <T> void forEachIdPage(
            int pageSize,
            int maxPageSize,
            Function<Long, List<T>> pageFetcher,
            ToLongFunction<T> idExtractor,
            Consumer<List<T>> pageConsumer) {
        int boundedPageSize = Math.max(1, Math.min(pageSize, maxPageSize));
        long lastSeenId = 0;
        while (true) {
            List<T> page = pageFetcher.apply(lastSeenId);
            if (page.isEmpty()) {
                return;
            }
            pageConsumer.accept(page);
            if (page.size() < boundedPageSize) {
                return;
            }
            lastSeenId = idExtractor.applyAsLong(page.get(page.size() - 1));
        }
    }

    @Override
    public void close() {
        if (dataSource instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                throw new IllegalStateException("JDBC datasource close failed", e);
            }
        }
    }

    @FunctionalInterface
    public interface SqlBinder {
        void bind(PreparedStatement statement) throws Exception;

        static SqlBinder none() {
            return NOOP_BINDER;
        }
    }

    @FunctionalInterface
    public interface RowMapper<T> {
        T map(ResultSet row) throws Exception;
    }
}
