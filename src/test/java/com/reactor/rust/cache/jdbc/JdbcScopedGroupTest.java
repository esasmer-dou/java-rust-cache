package com.reactor.rust.cache.jdbc;

import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class JdbcScopedGroupTest {
    @Test
    void explicitCursorSkipsProbeAndClosesItsTransaction() {
        var jdbc = new FakeJdbc(new Row("a", 1), new Row("a", 2), new Row("b", 3));
        jdbc.overflow = true;
        var ids = new ArrayList<Long>();
        jdbc.repository().cursor(2, 300, group -> group.forEachRow(row -> ids.add(row.getLong("id"))));
        assertEquals(List.of(1L, 2L, 3L), ids);
        assertEquals(List.of("select segment, id from fixture order by segment, id"), jdbc.sql);
        assertEquals(1, jdbc.binds);
        assertEquals(List.of(256), jdbc.fetchSizes);
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(1);
    }

    @Test
    void explicitCursorKeepsBoundsAndNeverRetriesFailedCallbacks() {
        var jdbc = new FakeJdbc(new Row("a", 1), new Row("a", 2));
        var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> jdbc.repository().cursor(1, 1,
                group -> group.forEachRow(row -> calls.incrementAndGet())));
        assertEquals(1, calls.get());
        assertEquals(1, jdbc.binds);
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(1);
    }

    @Test
    void cursorLookaheadPreservesTheFirstRowOfEveryExactlyBoundedGroup() {
        var jdbc = new FakeJdbc(new Row(null, 1), new Row(null, 2),
                new Row("a", 3), new Row("a", 4), new Row("b", 5), new Row("b", 6));
        var ids = new ArrayList<Long>();
        var counts = new ArrayList<Integer>();
        jdbc.repository().cursor(3, 2, group ->
                counts.add(group.forEachRow(row -> ids.add(row.getLong("id")))));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L), ids);
        assertEquals(List.of(2, 2, 2), counts);
        assertEquals(1, jdbc.binds);
        assertEquals(1, jdbc.rollbacks);
        jdbc.assertClosed(1);
    }

    @Test
    void emptyExplicitCursorReleasesConnectionWithoutCallbacks() {
        var jdbc = new FakeJdbc();
        jdbc.repository().cursor(1, 1, group -> fail("Empty cursor callback"));
        assertEquals(List.of(2), jdbc.fetchSizes);
        assertEquals(1, jdbc.rollbacks);
        jdbc.assertClosed(1);
    }

    @Test
    void smallProbeVisitsOrderedAndNullKeyGroupsOnceWithoutDtoLists() {
        var jdbc = new FakeJdbc(new Row(null, 1), new Row(null, 2), new Row("a", 3), new Row("b", 4));
        var keys = new ArrayList<String>();
        var ids = new ArrayList<Long>();
        var sizes = new ArrayList<Integer>();
        jdbc.repository().raw(3, 2, group -> {
            keys.add(group.key());
            sizes.add(group.forEachRow(row -> ids.add(row.getLong("id"))));
        });
        assertEquals(java.util.Arrays.asList(null, "a", "b"), keys);
        assertEquals(List.of(1L, 2L, 3L, 4L), ids);
        assertEquals(List.of(2, 1, 1), sizes);
        assertEquals(1, jdbc.sql.size());
        assertEquals(1, jdbc.binds);
        assertEquals(0, jdbc.rollbacks);
        assertEquals(List.of(), jdbc.autoCommitChanges);
        jdbc.assertClosed(1);
    }

    @Test
    void overflowingProbeStartsCursorWithoutReplayingAnyConsumer() {
        var jdbc = new FakeJdbc(new Row("a", 1), new Row("a", 2), new Row("b", 3));
        jdbc.overflow = true;
        var ids = new ArrayList<Long>();
        var callbacks = new AtomicInteger();
        jdbc.repository().raw(2, 300, group -> {
            callbacks.incrementAndGet();
            group.forEachRow(row -> ids.add(row.getLong("id")));
        });
        assertEquals(List.of(1L, 2L, 3L), ids);
        assertEquals(2, callbacks.get());
        assertEquals(2, jdbc.sql.size());
        assertTrue(jdbc.sql.get(0).startsWith("with reactor_group_probe"));
        assertEquals("select segment, id from fixture order by segment, id", jdbc.sql.get(1));
        assertEquals(2, jdbc.binds);
        assertEquals(List.of(256), jdbc.fetchSizes);
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(2);
    }

    @Test
    void existingTransactionSkipsProbeAndRestoresOriginalAutoCommit() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.autoCommit = false;
        jdbc.repository().raw(1, 4, group -> group.forEachRow(row -> {}));
        assertEquals(1, jdbc.sql.size());
        assertFalse(jdbc.sql.get(0).startsWith("with"));
        assertEquals(List.of(5), jdbc.fetchSizes);
        assertEquals(List.of(false, false), jdbc.autoCommitChanges);
        assertEquals(1, jdbc.rollbacks);
        jdbc.assertClosed(1);
    }

    @Test
    void emptyProbeRunsNoConsumerAndClosesEverything() {
        var jdbc = new FakeJdbc();
        jdbc.repository().raw(1, 1, group -> fail("Empty result must not invoke a group"));
        assertEquals(0, jdbc.rollbacks);
        jdbc.assertClosed(1);
    }

    @Test
    void rowAndGroupBoundsRejectBeforeTheExcessVisitor() {
        var rows = new FakeJdbc(new Row("a", 1), new Row("a", 2));
        var rowCalls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> rows.repository().raw(1, 1,
                group -> group.forEachRow(row -> rowCalls.incrementAndGet())));
        assertEquals(1, rowCalls.get());
        rows.assertClosed(1);

        var groups = new FakeJdbc(new Row("a", 1), new Row("b", 2));
        var groupCalls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> groups.repository().raw(1, 1, group -> {
            groupCalls.incrementAndGet();
            group.forEachRow(row -> {});
        }));
        assertEquals(1, groupCalls.get());
        groups.assertClosed(1);
    }

    @Test
    void callbackFailureRollsBackCursorAndNeverReplays() {
        var jdbc = new FakeJdbc(new Row("a", 1), new Row("b", 2));
        jdbc.overflow = true;
        var calls = new AtomicInteger();
        var failure = assertThrows(IllegalStateException.class, () -> jdbc.repository().raw(2, 2, group -> {
            calls.incrementAndGet();
            group.forEachRow(row -> { throw new SQLException("row conversion failed"); });
        }));
        assertEquals("row conversion failed", failure.getCause().getMessage());
        assertEquals(1, calls.get());
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(2);
    }

    @Test
    void rollbackFailureStillRestoresAutoCommitAndClosesConnection() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.overflow = true;
        jdbc.failRollback = true;
        assertThrows(IllegalStateException.class, () -> jdbc.repository().raw(1, 1,
                group -> group.forEachRow(row -> {})));
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(2);
    }

    @Test
    void failedProbeCallbackIsNotRetriedAsACursor() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        var calls = new AtomicInteger();
        var failure = assertThrows(IllegalStateException.class, () -> jdbc.repository().raw(1, 1, group -> {
            calls.incrementAndGet();
            throw new SQLException("probe callback failed");
        }));
        assertEquals("probe callback failed", failure.getCause().getMessage());
        assertEquals(1, calls.get());
        assertEquals(1, jdbc.sql.size());
        assertEquals(0, jdbc.rollbacks);
        assertEquals(List.of(), jdbc.autoCommitChanges);
        jdbc.assertClosed(1);
    }

    @Test
    void failedCursorPreparationStillRollsBackAndRestoresAutoCommit() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.failPrepare = true;
        var failure = assertThrows(IllegalStateException.class, () -> jdbc.repository().cursor(1, 1,
                group -> fail("Preparation failure cannot invoke the consumer")));
        assertEquals("prepare failed", failure.getCause().getMessage());
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(0);
    }

    @Test
    void failedProbePreparationDoesNotStartACursorTransaction() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.failPrepare = true;
        assertThrows(IllegalStateException.class, () -> jdbc.repository().raw(1, 1,
                group -> fail("Preparation failure cannot invoke the consumer")));
        assertEquals(1, jdbc.sql.size());
        assertEquals(0, jdbc.rollbacks);
        assertEquals(List.of(), jdbc.autoCommitChanges);
        jdbc.assertClosed(0);
    }

    @Test
    void retainedGroupAndSecondConsumptionAreRejected() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        var retained = new AtomicReference<JdbcRepository.ScopedGroup<String>>();
        jdbc.repository().raw(1, 1, group -> {
            retained.set(group);
            assertEquals(1, group.forEachRow(row -> {}));
            assertThrows(IllegalStateException.class, () -> group.forEachRow(row -> fail("Replay")));
        });
        assertThrows(IllegalStateException.class, () -> retained.get().key());
        assertThrows(IllegalStateException.class, () -> retained.get().forEachRow(row -> fail("Escaped row")));
        jdbc.assertClosed(1);
    }

    @Test
    void wrongThreadCannotAccessActiveGroup() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.repository().raw(1, 1, group -> {
            var error = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try { group.forEachRow(row -> fail("Wrong thread row")); }
                catch (Throwable failure) { error.set(failure); }
            });
            thread.start();
            thread.join(5000);
            assertFalse(thread.isAlive());
            assertInstanceOf(IllegalStateException.class, error.get());
            group.forEachRow(row -> {});
        });
    }

    @Test
    void unconsumedOrCaughtPartialFailureCannotPassAsComplete() {
        var untouched = new FakeJdbc(new Row("a", 1));
        assertThrows(IllegalStateException.class, () -> untouched.repository().raw(1, 1, group -> {}));
        untouched.assertClosed(1);
        var partial = new FakeJdbc(new Row("a", 1), new Row("a", 2));
        assertThrows(IllegalStateException.class, () -> partial.repository().raw(1, 2, group ->
                assertThrows(SQLException.class, () -> group.forEachRow(row -> {
                    throw new SQLException("swallowed by callback");
                }))));
        partial.assertClosed(1);
    }

    @Test
    void cancellationIsCheckedBeforeConnectionAndEachRowWithoutClearingFlag() {
        var before = new FakeJdbc(new Row("a", 1));
        try {
            Thread.currentThread().interrupt();
            assertThrows(IllegalStateException.class, () -> before.repository().raw(1, 1, group -> fail("Cancelled")));
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(0, before.connections);
        } finally {
            Thread.interrupted();
        }
        var during = new FakeJdbc(new Row("a", 1), new Row("a", 2));
        during.overflow = true;
        var calls = new AtomicInteger();
        try {
            assertThrows(IllegalStateException.class, () -> during.repository().raw(1, 2,
                    group -> group.forEachRow(row -> {
                        calls.incrementAndGet();
                        Thread.currentThread().interrupt();
                    })));
            assertEquals(1, calls.get());
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals(1, during.rollbacks);
            during.assertClosed(2);
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void typedGroupsKeepTheSameSharedProbeAndCursorLifecycle() {
        var jdbc = new FakeJdbc(new Row("a", 1), new Row("a", 2), new Row("b", 3));
        jdbc.overflow = true;
        var ids = new ArrayList<Long>();
        jdbc.repository().typed((key, rows) -> rows.forEach(row -> ids.add(row.id())));
        assertEquals(List.of(1L, 2L, 3L), ids);
        assertEquals(2, jdbc.sql.size());
        assertEquals(1, jdbc.rollbacks);
        jdbc.assertClosed(2);
    }

    @Test
    void cursorFetchIncludesOneLookaheadRowWithoutOverflowOrIncreasingTheCap() {
        for (int limit : new int[]{1, 2, 127, 128, 255, 256, Integer.MAX_VALUE}) {
            var jdbc = new FakeJdbc(new Row("a", 1));
            var ids = new ArrayList<Long>();
            jdbc.repository().cursor(1, limit,
                    group -> group.forEachRow(row -> ids.add(row.getLong("id"))));
            assertEquals(List.of(1L), ids);
            assertEquals(List.of(Math.min(255, limit) + 1), jdbc.fetchSizes);
            assertEquals(1, jdbc.rollbacks);
            jdbc.assertClosed(1);
        }
    }

    @Test
    void fetchLookaheadDoesNotRelaxTheLogicalRowBoundOrReplayTheCallback() {
        var jdbc = new FakeJdbc(new Row("a", 1), new Row("a", 2));
        var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> jdbc.repository().cursor(1, 1,
                group -> group.forEachRow(row -> calls.incrementAndGet())));
        assertEquals(1, calls.get());
        assertEquals(List.of(2), jdbc.fetchSizes);
        assertEquals(1, jdbc.binds);
        assertEquals(1, jdbc.rollbacks);
        jdbc.assertClosed(1);
    }

    @Test
    void cursorExecuteFailureClosesStatementAndRestoresTransaction() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.failExecute = true;
        var failure = assertThrows(IllegalStateException.class, () -> jdbc.repository().cursor(1, 1,
                group -> fail("Execution failed before callback")));
        assertEquals("execute failed", failure.getCause().getMessage());
        assertEquals(1, jdbc.closedConnections);
        assertEquals(1, jdbc.closedStatements);
        assertEquals(0, jdbc.closedResults);
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
    }

    @Test
    void cursorKeepsCallbackFailureAndBothSuppressedCloseFailures() {
        var jdbc = new FakeJdbc(new Row("a", 1));
        jdbc.failResultClose = true;
        jdbc.failStatementClose = true;
        var failure = assertThrows(IllegalStateException.class, () -> jdbc.repository().cursor(1, 1,
                group -> { throw new SQLException("callback failed"); }));
        var cause = failure.getCause();
        assertEquals("callback failed", cause.getMessage());
        assertEquals(2, cause.getSuppressed().length);
        assertEquals("result close failed", cause.getSuppressed()[0].getMessage());
        assertEquals("statement close failed", cause.getSuppressed()[1].getMessage());
        assertEquals(1, jdbc.rollbacks);
        assertEquals(List.of(false, true), jdbc.autoCommitChanges);
        jdbc.assertClosed(1);
    }

    private record Row(String segment, long id) {}

    private static final class Repository extends JdbcRepository {
        private static final GroupQuery QUERY = GroupQuery.bounded(
                "select segment, id from fixture order by segment, id", 4, "segment,id");

        Repository(DataSource source) { super(source, false); }

        void raw(int groups, int rows, GroupVisitor<String> consumer) {
            forEachRawQueryGroup("fixture", QUERY, statement -> statement.setInt(1, rows),
                    row -> row.getString("segment"), groups, rows, consumer);
        }

        void cursor(int groups, int rows, GroupVisitor<String> consumer) {
            forEachRawQueryGroup("fixture", GroupQuery.cursor("select segment, id from fixture order by segment, id;"),
                    statement -> statement.setInt(1, rows), row -> row.getString("segment"), groups, rows, consumer);
        }

        void typed(java.util.function.BiConsumer<String, List<Row>> consumer) {
            forEachQueryGroup("fixture", QUERY, statement -> statement.setInt(1, 4),
                    row -> new Row(row.getString("segment"), row.getLong("id")), Row::segment, 4, 4, consumer);
        }
    }

    private static final class FakeJdbc {
        final Row[] rows;
        final List<String> sql = new ArrayList<>();
        final List<Boolean> autoCommitChanges = new ArrayList<>();
        final List<Integer> fetchSizes = new ArrayList<>();
        boolean autoCommit = true;
        boolean overflow;
        boolean failRollback;
        boolean failPrepare;
        boolean failExecute;
        boolean failResultClose;
        boolean failStatementClose;
        int binds;
        int connections;
        int closedConnections;
        int closedStatements;
        int closedResults;
        int rollbacks;

        FakeJdbc(Row... rows) { this.rows = rows; }

        Repository repository() {
            return new Repository(proxy(DataSource.class, (p, method, args) -> {
                if (!method.getName().equals("getConnection")) throw new AssertionError(method);
                connections++;
                return connection();
            }));
        }

        Connection connection() {
            return proxy(Connection.class, (p, method, args) -> switch (method.getName()) {
                case "getAutoCommit" -> autoCommit;
                case "setAutoCommit" -> {
                    autoCommit = (boolean) args[0];
                    autoCommitChanges.add(autoCommit);
                    yield null;
                }
                case "prepareStatement" -> {
                    sql.add((String) args[0]);
                    if (failPrepare) throw new SQLException("prepare failed");
                    yield statement();
                }
                case "rollback" -> {
                    rollbacks++;
                    if (failRollback) throw new SQLException("rollback failed");
                    yield null;
                }
                case "close" -> { closedConnections++; yield null; }
                default -> throw new AssertionError(method);
            });
        }

        PreparedStatement statement() {
            return proxy(PreparedStatement.class, (p, method, args) -> switch (method.getName()) {
                case "setInt" -> { binds++; yield null; }
                case "setFetchSize" -> { fetchSizes.add((int) args[0]); yield null; }
                case "executeQuery" -> {
                    if (failExecute) throw new SQLException("execute failed");
                    yield result();
                }
                case "close" -> {
                    closedStatements++;
                    if (failStatementClose) throw new SQLException("statement close failed");
                    yield null;
                }
                default -> throw new AssertionError(method);
            });
        }

        ResultSet result() {
            int[] index = {-1};
            return proxy(ResultSet.class, (p, method, args) -> switch (method.getName()) {
                case "next" -> ++index[0] < rows.length;
                case "getString" -> rows[index[0]].segment();
                case "getLong" -> rows[index[0]].id();
                case "getBoolean" -> overflow;
                case "getMetaData" -> proxy(ResultSetMetaData.class, (m, called, values) -> {
                    if (!called.getName().equals("getColumnCount")) throw new AssertionError(called);
                    return 3;
                });
                case "close" -> {
                    closedResults++;
                    if (failResultClose) throw new SQLException("result close failed");
                    yield null;
                }
                default -> throw new AssertionError(method);
            });
        }

        void assertClosed(int queries) {
            assertEquals(1, closedConnections);
            assertEquals(queries, closedStatements);
            assertEquals(queries, closedResults);
        }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
