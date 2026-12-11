package io.github.rroyoo.mockjdbc.proxy;

import io.github.rroyoo.mockjdbc.mock.CallableStatement;
import io.github.rroyoo.mockjdbc.mock.MockedQuery;
import io.github.rroyoo.mockjdbc.mock.ParameterMetadata;
import io.github.rroyoo.mockjdbc.mock.PlainStatement;
import io.github.rroyoo.mockjdbc.mock.PreparedStatement;
import io.github.rroyoo.mockjdbc.mock.QueryExecutionStatus;
import io.github.rroyoo.mockjdbc.mock.SerializedResultSet;
import java.sql.BatchUpdateException;
import java.sql.Connection;
import java.sql.ParameterMetaData;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * Core capture component: stores intercepted JDBC query events and emits protobuf events via {@link
 * AsyncMockedQueryEventDispatcher}.
 *
 * <p>All capture calls are driven by the agent-level JDBC wrapper handlers.
 */
public final class JdbcExecutionCapture implements AutoCloseable {

    private final String datasourceId;
    private volatile SqlDialect sqlDialect = SqlDialect.UNKNOWN;
    private boolean sqlDialectDetected;
    private final ConcurrentLinkedQueue<JdbcQueryInterceptedEvent> events =
            new ConcurrentLinkedQueue<>();
    private final Consumer<JdbcQueryInterceptedEvent> localConsumer;
    final AsyncMockedQueryEventDispatcher dispatcher;
    final ByteBuddyResultSetWrapperFactory resultSetWrapperFactory;

    public JdbcExecutionCapture(
            String datasourceId,
            Consumer<JdbcQueryInterceptedEvent> localConsumer,
            MockedQueryEventProducer producer,
            AsyncDispatchConfig config) {
        this.datasourceId = normalizeDatasourceId(datasourceId);
        this.localConsumer = Objects.requireNonNull(localConsumer, "localConsumer is required");
        Objects.requireNonNull(producer, "producer is required");
        Objects.requireNonNull(config, "config is required");
        this.dispatcher = new AsyncMockedQueryEventDispatcher(producer, config);
        this.resultSetWrapperFactory = new ByteBuddyResultSetWrapperFactory(config.rowBatchSize());
    }

    synchronized void detectSqlDialect(Connection connection) {
        if (sqlDialectDetected) {
            return;
        }
        sqlDialect = SqlDialectDetector.detect(connection);
        sqlDialectDetected = true;
    }

    /**
     * Captures a non-SELECT execution (INSERT, UPDATE, DELETE, DDL, error path).
     *
     * @param sql executed SQL string
     * @param params ordered parameter values for the single execution (empty for plain Statement)
     * @param updateCount rows affected (0 for error path)
     * @param elapsedMs elapsed execution time in milliseconds
     * @param success whether the execution completed without error
     * @param error non-null when the execution threw an exception
     */
    void captureUpdate(
            String sql,
            List<Object> params,
            long updateCount,
            long elapsedMs,
            boolean success,
            Throwable error) {
        publishUpdate(sql, params, updateCount, elapsedMs, success, error, null, null);
    }

    private void captureUpdate(
            String sql,
            List<Object> params,
            long updateCount,
            long elapsedMs,
            boolean success,
            Throwable error,
            int batchIndex) {
        publishUpdate(sql, params, updateCount, elapsedMs, success, error, null, batchIndex);
    }

    java.sql.ResultSet captureUpdateWithGeneratedKeys(
            String sql,
            List<Object> params,
            long updateCount,
            long elapsedMs,
            boolean success,
            Throwable error,
            java.sql.ResultSet generatedKeys)
            throws java.sql.SQLException {
        if (generatedKeys == null) {
            captureUpdate(sql, params, updateCount, elapsedMs, success, error);
            return null;
        }
        return resultSetWrapperFactory.wrapSingleResultSet(
                generatedKeys,
                serialized ->
                        publishUpdate(
                                sql,
                                params,
                                updateCount,
                                elapsedMs,
                                success,
                                error,
                                serialized,
                                null));
    }

    private void publishUpdate(
            String sql,
            List<Object> params,
            long updateCount,
            long elapsedMs,
            boolean success,
            Throwable error,
            SerializedResultSet generatedKeys,
            Integer batchIndex) {
        // List.copyOf rejects null elements; use ArrayList wrapper to allow null parameters (e.g.
        // setNull())
        var paramGroups =
                params.isEmpty()
                        ? List.<List<Object>>of()
                        : List.of(Collections.unmodifiableList(new ArrayList<>(params)));
        var event =
                new JdbcQueryInterceptedEvent(
                        datasourceId, sql, paramGroups, elapsedMs, success, error);
        events.add(event);
        localConsumer.accept(event);

        var paramMetadata = toParameterMetadata(params);
        var serializedResultSet =
                ByteBuddyResultSetWrapperFactory.resultSetFromUpdateResult(updateCount);
        var query =
                buildMockedQuery(
                        sql,
                        paramMetadata,
                        serializedResultSet,
                        error,
                        elapsedMs,
                        success,
                        datasourceId,
                        updateCount,
                        0L,
                        generatedKeys);
        if (batchIndex != null) {
            query = query.toBuilder().setBatchIndex(batchIndex).build();
        }
        dispatcher.publish(query);
    }

    /**
     * A single JDBC parameter captured for a {@code CallableStatement} execution, carrying its
     * 1-based index, JDBC {@link ParameterMetaData} mode (IN/OUT/INOUT), and resolved value.
     *
     * <p>For OUT/INOUT parameters, {@code value} reflects whatever was retrieved via {@code
     * getXxx(int)} after execution completed; it is the bound IN value if the OUT value was never
     * read back by the caller.
     */
    record CapturedParameter(int index, int mode, Object value) {}

    /**
     * Captures a {@code CallableStatement} execution that declared OUT/INOUT parameters via {@code
     * registerOutParameter}, using pre-merged {@link CapturedParameter} entries that already carry
     * the correct JDBC parameter mode and resolved value.
     *
     * @param sql executed callable SQL string
     * @param params merged IN/OUT/INOUT parameters, ordered by 1-based index
     * @param updateCount rows affected (0 for error path)
     * @param elapsedMs elapsed execution time in milliseconds
     * @param success whether the execution completed without error
     * @param error non-null when the execution threw an exception
     */
    void captureCallableUpdate(
            String sql,
            List<CapturedParameter> params,
            long updateCount,
            long elapsedMs,
            boolean success,
            Throwable error) {
        var flatValues = params.stream().map(CapturedParameter::value).toList();
        var paramGroups =
                flatValues.isEmpty()
                        ? List.<List<Object>>of()
                        : List.of(Collections.unmodifiableList(new ArrayList<>(flatValues)));
        var event =
                new JdbcQueryInterceptedEvent(
                        datasourceId, sql, paramGroups, elapsedMs, success, error);
        events.add(event);
        localConsumer.accept(event);

        var paramMetadata = toParameterMetadataFromCaptured(params);
        var serializedResultSet =
                ByteBuddyResultSetWrapperFactory.resultSetFromUpdateResult(updateCount);
        dispatcher.publish(
                buildMockedQuery(
                        sql,
                        paramMetadata,
                        serializedResultSet,
                        error,
                        elapsedMs,
                        success,
                        datasourceId,
                        updateCount,
                        0L,
                        null));
    }

    /**
     * Captures a SELECT result after the ResultSet has been fully consumed. Called from inside the
     * {@link ByteBuddyResultSetWrapperFactory} row-capturing wrapper.
     */
    void captureSelect(
            String sql,
            List<Object> params,
            SerializedResultSet serializedResultSet,
            long elapsedMs,
            boolean success) {
        var paramGroups =
                params.isEmpty()
                        ? List.<List<Object>>of()
                        : List.of(Collections.unmodifiableList(new ArrayList<>(params)));
        var event =
                new JdbcQueryInterceptedEvent(
                        datasourceId, sql, paramGroups, elapsedMs, success, null);
        events.add(event);
        localConsumer.accept(event);

        var paramMetadata = toParameterMetadata(params);
        dispatcher.publish(
                buildMockedQuery(
                        sql,
                        paramMetadata,
                        serializedResultSet,
                        null,
                        elapsedMs,
                        success,
                        datasourceId,
                        0L,
                        serializedResultSet.getRowsCount(),
                        null));
    }

    /**
     * Captures a prepared batch execution: one {@link JdbcQueryInterceptedEvent} carrying every
     * batched parameter set, and one protobuf event per batch entry.
     *
     * @param groups parameter sets added via {@code addBatch()}, in order
     * @param counts per-entry update counts, or {@code null} on failure
     */
    void captureBatch(
            String sql,
            List<List<Object>> groups,
            long[] counts,
            long elapsedMs,
            boolean success,
            Throwable error) {
        if (groups.isEmpty()) {
            return;
        }
        var event =
                new JdbcQueryInterceptedEvent(
                        datasourceId, sql, List.copyOf(groups), elapsedMs, success, error);
        events.add(event);
        localConsumer.accept(event);

        var outcomes = batchEntryOutcomes(groups.size(), counts, success, error);
        for (var i = 0; i < outcomes.size(); i++) {
            var outcome = outcomes.get(i);
            var query =
                    buildMockedQuery(
                                    sql,
                                    toParameterMetadata(groups.get(i)),
                                    ByteBuddyResultSetWrapperFactory.resultSetFromUpdateResult(
                                            outcome.updateCount()),
                                    outcome.error(),
                                    elapsedMs,
                                    outcome.success(),
                                    datasourceId,
                                    outcome.updateCount(),
                                    0L,
                                    null)
                            .toBuilder()
                            .setBatchIndex(i)
                            .build();
            dispatcher.publish(query);
        }
    }

    /** Captures a plain {@code Statement} batch as one query event per SQL command. */
    void captureStatementBatch(
            List<String> statements,
            long[] counts,
            long elapsedMs,
            boolean success,
            Throwable error) {
        var outcomes = batchEntryOutcomes(statements.size(), counts, success, error);
        for (var i = 0; i < outcomes.size(); i++) {
            var outcome = outcomes.get(i);
            publishUpdate(
                    statements.get(i),
                    List.of(),
                    outcome.updateCount(),
                    elapsedMs,
                    outcome.success(),
                    outcome.error(),
                    null,
                    i);
        }
    }

    private static List<BatchEntryOutcome> batchEntryOutcomes(
            int batchSize, long[] counts, boolean success, Throwable error) {
        if (batchSize == 0) {
            return new ArrayList<>();
        }
        var actualCounts = actualBatchCounts(counts, error);
        if (success) {
            return successfulBatchEntryOutcomes(batchSize, actualCounts);
        }

        return failedBatchEntryOutcomes(batchSize, actualCounts, error);
    }

    private static long[] actualBatchCounts(long[] counts, Throwable error) {
        return error instanceof BatchUpdateException batchError
                ? batchError.getLargeUpdateCounts()
                : counts;
    }

    private static List<BatchEntryOutcome> successfulBatchEntryOutcomes(
            int batchSize, long[] actualCounts) {
        var result = new ArrayList<BatchEntryOutcome>();
        for (var i = 0; i < batchSize; i++) {
            var count = actualCounts != null && i < actualCounts.length ? actualCounts[i] : 0L;
            result.add(new BatchEntryOutcome(count, true, null));
        }
        return result;
    }

    private static List<BatchEntryOutcome> failedBatchEntryOutcomes(
            int batchSize, long[] actualCounts, Throwable error) {
        var failureIndex = batchFailureIndex(batchSize, actualCounts);
        var result = new ArrayList<BatchEntryOutcome>();
        for (var i = 0; i <= failureIndex; i++) {
            if (i == failureIndex) {
                result.add(new BatchEntryOutcome(Statement.EXECUTE_FAILED, false, error));
            } else {
                var count = actualCounts != null && i < actualCounts.length ? actualCounts[i] : 0L;
                result.add(new BatchEntryOutcome(count, true, null));
            }
        }
        return result;
    }

    private static int batchFailureIndex(int batchSize, long[] actualCounts) {
        var failureIndex = 0;
        if (actualCounts != null) {
            failureIndex = actualCounts.length < batchSize ? actualCounts.length : batchSize - 1;
            for (var i = 0; i < Math.min(actualCounts.length, batchSize); i++) {
                if (actualCounts[i] == Statement.EXECUTE_FAILED) {
                    failureIndex = i;
                    break;
                }
            }
        }
        return failureIndex;
    }

    private record BatchEntryOutcome(long updateCount, boolean success, Throwable error) {}

    /**
     * Wraps a raw ResultSet with capturing logic. The {@link SerializedResultSet} is emitted to
     * {@link #captureSelect} when the ResultSet is exhausted or closed, including when its
     * Statement closes.
     *
     * @param sql original SQL for the SELECT
     * @param params bound parameters
     * @param rawRs real ResultSet from the JDBC driver
     * @param startMs wall-clock time when the statement execution began
     * @return a capturing ResultSet proxy
     * @throws java.sql.SQLException if the wrapper proxy cannot be created
     */
    java.sql.ResultSet wrapResultSet(
            String sql, List<Object> params, java.sql.ResultSet rawRs, long startMs)
            throws java.sql.SQLException {
        return resultSetWrapperFactory.wrap(
                rawRs,
                serialized ->
                        captureSelect(
                                sql,
                                params,
                                serialized,
                                System.currentTimeMillis() - startMs,
                                true));
    }

    public List<JdbcQueryInterceptedEvent> events() {
        return List.copyOf(events);
    }

    public void clear() {
        events.clear();
    }

    String datasourceId() {
        return datasourceId;
    }

    @Override
    public void close() {
        dispatcher.close();
    }

    // ── Proto event building ────────────────────────────────────────────────────

    MockedQuery buildMockedQuery(
            String sql,
            List<ParameterMetadata> parameters,
            SerializedResultSet serializedResultSet,
            Throwable error,
            long elapsedTimeMillis,
            boolean success,
            String datasourceId,
            long updateCount,
            long rowCount,
            SerializedResultSet generatedKeys) {
        var builder =
                MockedQuery.newBuilder()
                        .setResultSet(serializedResultSet)
                        .setDatasourceId(datasourceId)
                        .setElapsedTimeMillis(elapsedTimeMillis)
                        .setStatus(
                                success
                                        ? QueryExecutionStatus.QUERY_EXECUTION_STATUS_SUCCESS
                                        : QueryExecutionStatus.QUERY_EXECUTION_STATUS_ERROR)
                        .setRowCount(rowCount)
                        .setUpdateCount(updateCount)
                        .setEventId(UUID.randomUUID().toString())
                        .setObservedAt(nowTimestamp());
        if (generatedKeys != null) {
            builder.setGeneratedKeys(generatedKeys);
        }

        var eventSql = SqlDialectNormalizer.normalizeBindMarkers(sql, sqlDialect);
        var normalizedSql = eventSql == null ? "" : eventSql.trim();

        addQueryError(builder, error);
        addStatementPayload(builder, eventSql, parameters, normalizedSql);

        return builder.build();
    }

    private static void addQueryError(MockedQuery.Builder builder, Throwable error) {
        if (error == null) {
            return;
        }
        builder.setError(
                io.github.rroyoo.mockjdbc.mock.QueryError.newBuilder()
                        .setType(error.getClass().getName())
                        .setMessage(error.getMessage() == null ? "" : error.getMessage())
                        .build());
    }

    private static void addStatementPayload(
            MockedQuery.Builder builder,
            String sql,
            List<ParameterMetadata> parameters,
            String normalizedSql) {
        if (normalizedSql.startsWith("{") || normalizedSql.toLowerCase().startsWith("call")) {
            builder.setCallableStatement(
                    CallableStatement.newBuilder()
                            .setCallSql(sql == null ? "" : sql)
                            .addAllParameters(parameters)
                            .build());
        } else if (parameters.isEmpty()) {
            builder.setSimpleStatement(
                    PlainStatement.newBuilder().setSql(sql == null ? "" : sql).build());
        } else {
            builder.setPreparedStatement(
                    PreparedStatement.newBuilder()
                            .setSql(sql == null ? "" : sql)
                            .addAllParameters(parameters)
                            .build());
        }
    }

    static List<ParameterMetadata> toParameterMetadata(List<Object> params) {
        if (params == null || params.isEmpty()) {
            return List.of();
        }
        List<ParameterMetadata> result = new ArrayList<>(params.size());
        for (var index = 0; index < params.size(); index++) {
            var value = params.get(index);
            result.add(
                    ParameterMetadata.newBuilder()
                            .setIndex(index + 1)
                            .setMode(ParameterMetaData.parameterModeIn)
                            .setSqlType(inferSqlType(value))
                            .setTypeName(value == null ? "NULL" : value.getClass().getSimpleName())
                            .setValue(ByteBuddyResultSetWrapperFactory.toJdbcValue(value))
                            .build());
        }
        return Collections.unmodifiableList(result);
    }

    static List<ParameterMetadata> toParameterMetadataFromCaptured(List<CapturedParameter> params) {
        if (params == null || params.isEmpty()) {
            return List.of();
        }
        List<ParameterMetadata> result = new ArrayList<>(params.size());
        for (var param : params) {
            var value = param.value();
            result.add(
                    ParameterMetadata.newBuilder()
                            .setIndex(param.index())
                            .setMode(param.mode())
                            .setSqlType(inferSqlType(value))
                            .setTypeName(value == null ? "NULL" : value.getClass().getSimpleName())
                            .setValue(ByteBuddyResultSetWrapperFactory.toJdbcValue(value))
                            .build());
        }
        return Collections.unmodifiableList(result);
    }

    static int inferSqlType(Object value) {
        if (value == null) return Types.NULL;
        if (value instanceof String) return Types.VARCHAR;
        if (isIntegralValue(value)) return Types.BIGINT;
        if (value instanceof Boolean) return Types.BOOLEAN;
        if (isFloatingPointValue(value)) return Types.DOUBLE;
        if (value instanceof byte[]) return Types.BINARY;
        return Types.JAVA_OBJECT;
    }

    private static boolean isIntegralValue(Object value) {
        return value instanceof Integer
                || value instanceof Long
                || value instanceof Short
                || value instanceof Byte;
    }

    private static boolean isFloatingPointValue(Object value) {
        return value instanceof Float || value instanceof Double;
    }

    private static com.google.protobuf.Timestamp nowTimestamp() {
        var millis = System.currentTimeMillis();
        var seconds = millis / 1000;
        var nanos = (int) ((millis % 1000) * 1_000_000);
        return com.google.protobuf.Timestamp.newBuilder()
                .setSeconds(seconds)
                .setNanos(nanos)
                .build();
    }

    private static String normalizeDatasourceId(String datasourceId) {
        if (datasourceId == null) {
            return "default-datasource";
        }
        var trimmed = datasourceId.trim();
        return trimmed.isEmpty() ? "default-datasource" : trimmed;
    }
}
