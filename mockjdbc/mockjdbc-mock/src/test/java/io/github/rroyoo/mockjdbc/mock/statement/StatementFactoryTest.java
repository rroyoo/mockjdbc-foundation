package io.github.rroyoo.mockjdbc.mock.statement;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.rroyoo.mockjdbc.mock.ColumnMetadata;
import io.github.rroyoo.mockjdbc.mock.JdbcValue;
import io.github.rroyoo.mockjdbc.mock.MockQueryServiceGrpc;
import io.github.rroyoo.mockjdbc.mock.MockedQuery;
import io.github.rroyoo.mockjdbc.mock.QueryLookupRequest;
import io.github.rroyoo.mockjdbc.mock.Row;
import io.github.rroyoo.mockjdbc.mock.SerializedResultSet;
import io.github.rroyoo.mockjdbc.mock.connection.ConnectionFactory;
import io.github.rroyoo.mockjdbc.mock.driver.MockConfig;
import io.grpc.Server;
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder;
import io.grpc.stub.StreamObserver;
import java.math.BigDecimal;
import java.sql.CallableStatement;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.sql.Wrapper;
import java.util.Calendar;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class StatementFactoryTest {

    private final TestMockQueryService service = new TestMockQueryService();
    private Server server;
    private StatementFactory statementFactory;

    @BeforeEach
    void setUp() throws Exception {
        server = NettyServerBuilder.forPort(0).addService(service).build().start();

        service.reset();
        statementFactory = new StatementFactory(mockConfig(server.getPort()));
    }

    @AfterEach
    void tearDown() throws Exception {
        if (statementFactory != null) {
            statementFactory.close();
        }
        if (server != null) {
            server.shutdownNow();
            server.awaitTermination();
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when executeQuery is called, then it materializes the ResultSet returned by grpc")
    void shouldMaterializeResultSetFromGrpcQuery() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var statement = statementFactory.createStatement();
                var resultSet = statement.executeQuery("SELECT greeting")) {
            assertTrue(resultSet.next());
            assertEquals("hello", resultSet.getString(1));
            assertEquals("hello", resultSet.getString("greeting"));
            assertEquals("hello", resultSet.getObject(1));
            assertFalse(resultSet.next());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when parameters are bound and executeQuery is called, then it sends them to grpc in the lookup request")
    void shouldSendPreparedStatementParametersToGrpc() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "name",
                                        "name",
                                        JdbcValue.newBuilder().setStringVal("bob").build()));

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setString(1, "bob");

            try (var resultSet = statement.executeQuery()) {
                assertTrue(resultSet.next());
                assertEquals("bob", resultSet.getString(1));
            }
        }

        assertNotNull(service.lastRequest.get());
        assertEquals("select ?", service.lastRequest.get().getSql());
        assertEquals(1, service.lastRequest.get().getParametersCount());
        assertEquals(1, service.lastRequest.get().getParameters(0).getIndex());
        assertEquals("bob", service.lastRequest.get().getParameters(0).getValue().getStringVal());
    }

    @Test
    @DisplayName("Given a statement, when it is closed, then isClosed returns true")
    void shouldExposeStatementLifecycleState() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            assertFalse(statement.isClosed());
            statement.close();
            assertTrue(statement.isClosed());
        }
    }

    @Test
    @DisplayName(
            "Given statement-family proxies, when wrapper methods are called, then they expose their implemented JDBC interfaces")
    void shouldExposeStatementFamilyWrapperInterfaces() throws Exception {
        try (var statement = statementFactory.createStatement();
                var prepared = statementFactory.prepareStatement("SELECT 1");
                var callable = statementFactory.prepareCall("{call test()}")) {
            assertStatementWrapperContract(statement, Statement.class);
            assertStatementWrapperContract(prepared, PreparedStatement.class);
            assertStatementWrapperContract(callable, CallableStatement.class);
        }
    }

    @Test
    @DisplayName(
            "Given statement-family proxies, when modern SQL convenience methods are called, then they throw SQLFeatureNotSupportedException")
    void shouldRejectUnsupportedStatementConvenienceMethods() throws Exception {
        try (var statement = statementFactory.createStatement();
                var prepared = statementFactory.prepareStatement("SELECT 1");
                var callable = statementFactory.prepareCall("{call test()}")) {
            assertStatementConvenienceMethodsUnsupported(statement);
            assertStatementConvenienceMethodsUnsupported(prepared);
            assertStatementConvenienceMethodsUnsupported(callable);
        }
    }

    private static void assertStatementConvenienceMethodsUnsupported(Statement statement)
            throws SQLException {
        assertEquals(
                "enquoteLiteral is not supported",
                assertThrows(
                                SQLFeatureNotSupportedException.class,
                                () -> statement.enquoteLiteral("value"))
                        .getMessage());
        assertEquals(
                "enquoteIdentifier is not supported",
                assertThrows(
                                SQLFeatureNotSupportedException.class,
                                () -> statement.enquoteIdentifier("column", true))
                        .getMessage());
        assertEquals(
                "isSimpleIdentifier is not supported",
                assertThrows(
                                SQLFeatureNotSupportedException.class,
                                () -> statement.isSimpleIdentifier("column"))
                        .getMessage());
        assertEquals(
                "enquoteNCharLiteral is not supported",
                assertThrows(
                                SQLFeatureNotSupportedException.class,
                                () -> statement.enquoteNCharLiteral("value"))
                        .getMessage());
    }

    private static void assertStatementWrapperContract(Statement statement, Class<?> specificType)
            throws SQLException {
        assertTrue(statement.isWrapperFor(specificType));
        assertTrue(statement.isWrapperFor(Statement.class));
        assertTrue(statement.isWrapperFor(Wrapper.class));
        assertTrue(statement.isWrapperFor(AutoCloseable.class));
        assertSame(statement, statement.unwrap(specificType));
        assertSame(statement, statement.unwrap(Wrapper.class));
        assertFalse(statement.isWrapperFor(String.class));
        assertThrows(SQLException.class, () -> statement.unwrap(String.class));
        assertThrows(SQLException.class, () -> statement.unwrap(null));
        assertThrows(SQLException.class, () -> statement.isWrapperFor(null));
    }

    @Test
    @DisplayName(
            "Given a statement, when execute is called, then it returns true and exposes the current ResultSet")
    void shouldExposeCurrentResultSetAfterStatementExecute() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var statement = statementFactory.createStatement()) {
            assertTrue(statement.execute("SELECT greeting"));
            assertEquals(-1, statement.getUpdateCount());
            assertNotNull(statement.getResultSet());
            assertTrue(statement.getResultSet().next());
            assertEquals("hello", statement.getResultSet().getString(1));
            assertFalse(statement.getMoreResults());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when execute is called, then it returns true and exposes the current ResultSet")
    void shouldExposeCurrentResultSetAfterPreparedStatementExecute() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "name",
                                        "name",
                                        JdbcValue.newBuilder().setStringVal("bob").build()));

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setString(1, "bob");

            assertTrue(statement.execute());
            assertEquals(-1, statement.getUpdateCount());
            assertNotNull(statement.getResultSet());
            assertTrue(statement.getResultSet().next());
            assertEquals("bob", statement.getResultSet().getString(1));
            assertFalse(statement.getMoreResults());
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when executeUpdate is called, then it returns update count and clears current ResultSet")
    void shouldReturnUpdateCountAndClearResultSetAfterStatementExecuteUpdate() throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        try (var statement = statementFactory.createStatement()) {
            var updatedRows = statement.executeUpdate("UPDATE users SET active=true");
            assertEquals(2, updatedRows);
            assertEquals(2, statement.getUpdateCount());
            assertNull(statement.getResultSet());
            assertFalse(statement.getMoreResults());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when executeUpdate is called, then it returns update count and clears current ResultSet")
    void shouldReturnUpdateCountAndClearResultSetAfterPreparedStatementExecuteUpdate()
            throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        try (var statement =
                statementFactory.prepareStatement("UPDATE users SET active=? WHERE id=?")) {
            statement.setBoolean(1, true);
            statement.setInt(2, 10);

            var updatedRows = statement.executeUpdate();
            assertEquals(2, updatedRows);
            assertEquals(2, statement.getUpdateCount());
            assertNull(statement.getResultSet());
            assertFalse(statement.getMoreResults());
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when executeLargeUpdate is called, then it returns large update count and clears current ResultSet")
    void shouldReturnLargeUpdateCountAndClearResultSetAfterStatementExecuteLargeUpdate()
            throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        try (var statement = statementFactory.createStatement()) {
            var updatedRows = statement.executeLargeUpdate("UPDATE users SET active=true");
            assertEquals(2L, updatedRows);
            assertEquals(2L, statement.getLargeUpdateCount());
            assertEquals(2, statement.getUpdateCount());
            assertNull(statement.getResultSet());
            assertFalse(statement.getMoreResults());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when executeLargeUpdate is called, then it returns large update count and clears current ResultSet")
    void shouldReturnLargeUpdateCountAndClearResultSetAfterPreparedStatementExecuteLargeUpdate()
            throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        try (var statement =
                statementFactory.prepareStatement("UPDATE users SET active=? WHERE id=?")) {
            statement.setBoolean(1, true);
            statement.setInt(2, 10);

            var updatedRows = statement.executeLargeUpdate();
            assertEquals(2L, updatedRows);
            assertEquals(2L, statement.getLargeUpdateCount());
            assertEquals(2, statement.getUpdateCount());
            assertNull(statement.getResultSet());
            assertFalse(statement.getMoreResults());
        }
    }

    @Test
    @DisplayName(
            "Given a statement with current ResultSet, when getMoreResults CLOSE_CURRENT_RESULT is called, then it returns false and clears current ResultSet")
    void shouldClearCurrentResultSetWhenGetMoreResultsCloseCurrentResultIsCalled()
            throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var statement = statementFactory.createStatement()) {
            statement.execute("SELECT greeting");
            assertNotNull(statement.getResultSet());

            assertFalse(statement.getMoreResults(java.sql.Statement.CLOSE_CURRENT_RESULT));
            assertNull(statement.getResultSet());
        }
    }

    @Test
    @DisplayName(
            "Given a statement with current ResultSet, when getMoreResults KEEP_CURRENT_RESULT is called, then it keeps current ResultSet")
    void shouldKeepCurrentResultSetWhenGetMoreResultsKeepCurrentResultIsCalled() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var statement = statementFactory.createStatement()) {
            statement.execute("SELECT greeting");
            assertNotNull(statement.getResultSet());

            assertFalse(statement.getMoreResults(java.sql.Statement.KEEP_CURRENT_RESULT));
            assertNotNull(statement.getResultSet());
            assertTrue(statement.getResultSet().next());
            assertEquals("hello", statement.getResultSet().getString(1));
        }
    }

    @Test
    @DisplayName(
            "Given a new statement, when closeOnCompletion is called, then isCloseOnCompletion returns true")
    void shouldEnableCloseOnCompletionFlag() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            assertFalse(statement.isCloseOnCompletion());
            statement.closeOnCompletion();
            assertTrue(statement.isCloseOnCompletion());
        }
    }

    @Test
    @DisplayName(
            "Given a new statement, when reading config defaults, then JDBC-like defaults are returned")
    void shouldReturnStatementConfigDefaults() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            assertEquals(0, statement.getMaxRows());
            assertEquals(0L, statement.getLargeMaxRows());
            assertEquals(0, statement.getQueryTimeout());
            assertEquals(0, statement.getFetchSize());
            assertEquals(java.sql.ResultSet.FETCH_FORWARD, statement.getFetchDirection());
            assertEquals(java.sql.ResultSet.TYPE_FORWARD_ONLY, statement.getResultSetType());
            assertEquals(java.sql.ResultSet.CONCUR_READ_ONLY, statement.getResultSetConcurrency());
            assertEquals(
                    java.sql.ResultSet.CLOSE_CURSORS_AT_COMMIT,
                    statement.getResultSetHoldability());
        }
    }

    @Test
    @DisplayName(
            "Given statement-family creation overloads, when the supported ResultSet modes are requested, then they are accepted")
    void shouldAcceptSupportedResultSetModesForAllStatementFamilies() throws Exception {
        var type = java.sql.ResultSet.TYPE_FORWARD_ONLY;
        var concurrency = java.sql.ResultSet.CONCUR_READ_ONLY;
        var holdability = java.sql.ResultSet.CLOSE_CURSORS_AT_COMMIT;

        try (var statement = statementFactory.createStatement(type, concurrency);
                var statementWithHoldability =
                        statementFactory.createStatement(type, concurrency, holdability);
                var prepared = statementFactory.prepareStatement("SELECT 1", type, concurrency);
                var preparedWithHoldability =
                        statementFactory.prepareStatement(
                                "SELECT 1", type, concurrency, holdability);
                var callable = statementFactory.prepareCall("{ call demo() }", type, concurrency);
                var callableWithHoldability =
                        statementFactory.prepareCall(
                                "{ call demo() }", type, concurrency, holdability)) {
            assertEquals(type, statement.getResultSetType());
            assertEquals(concurrency, statementWithHoldability.getResultSetConcurrency());
            assertEquals(holdability, preparedWithHoldability.getResultSetHoldability());
            assertEquals(type, prepared.getResultSetType());
            assertEquals(concurrency, callable.getResultSetConcurrency());
            assertEquals(holdability, callableWithHoldability.getResultSetHoldability());
        }
    }

    @Test
    @DisplayName(
            "Given statement-family creation overloads, when unsupported or invalid ResultSet modes are requested, then they are rejected explicitly")
    void shouldRejectUnsupportedAndInvalidResultSetModes() {
        var forwardOnly = java.sql.ResultSet.TYPE_FORWARD_ONLY;
        var readOnly = java.sql.ResultSet.CONCUR_READ_ONLY;

        assertThrows(
                SQLFeatureNotSupportedException.class,
                () ->
                        statementFactory.createStatement(
                                java.sql.ResultSet.TYPE_SCROLL_INSENSITIVE, readOnly));
        assertThrows(
                SQLFeatureNotSupportedException.class,
                () ->
                        statementFactory.prepareStatement(
                                "SELECT 1", forwardOnly, java.sql.ResultSet.CONCUR_UPDATABLE));
        assertThrows(
                SQLFeatureNotSupportedException.class,
                () ->
                        statementFactory.prepareCall(
                                "{ call demo() }",
                                forwardOnly,
                                readOnly,
                                java.sql.ResultSet.HOLD_CURSORS_OVER_COMMIT));
        assertThrows(SQLException.class, () -> statementFactory.createStatement(0, readOnly));
        assertThrows(
                SQLException.class,
                () -> statementFactory.prepareStatement("SELECT 1", forwardOnly, 0));
        assertThrows(
                SQLException.class,
                () -> statementFactory.prepareCall("{ call demo() }", forwardOnly, readOnly, 0));
    }

    @Test
    @DisplayName(
            "Given a connection with open ResultSets, when commit or auto-commit re-enable occurs, then the ResultSets are closed")
    void shouldCloseOpenResultSetsAtCommitAndAutoCommitTransition() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var connection = ConnectionFactory.create(mockConfig(server.getPort()));
                var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            var committedResultSet = statement.executeQuery("SELECT greeting");
            connection.commit();
            assertTrue(committedResultSet.isClosed());

            var autoCommittedResultSet = statement.executeQuery("SELECT greeting");
            connection.setAutoCommit(true);
            assertTrue(autoCommittedResultSet.isClosed());

            service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));
            connection.setAutoCommit(false);
            statement.executeUpdate(
                    "UPDATE users SET active=true", java.sql.Statement.RETURN_GENERATED_KEYS);
            var generatedKeys = statement.getGeneratedKeys();
            connection.commit();
            assertTrue(generatedKeys.isClosed());
        }
    }

    @Test
    @DisplayName(
            "Given a connection with auto-commit enabled, when commit is called, then it throws SQLException without closing ResultSets")
    void shouldRejectCommitWithAutoCommitEnabledWithoutClosingResultSets() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var connection = ConnectionFactory.create(mockConfig(server.getPort()));
                var statement = connection.createStatement()) {
            var resultSet = statement.executeQuery("SELECT greeting");

            assertThrows(SQLException.class, connection::commit);
            assertFalse(resultSet.isClosed());
        }
    }

    @Test
    @DisplayName(
            "Given a statement with an open ResultSet, when the statement is closed, then the ResultSet is closed")
    void shouldCloseCurrentResultSetWhenStatementCloses() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var statement = statementFactory.createStatement()) {
            var resultSet = statement.executeQuery("SELECT greeting");

            statement.close();

            assertTrue(resultSet.isClosed());
        }
    }

    @Test
    @DisplayName(
            "Given in-flight queries from each statement family, when the statement closes, then late ResultSets are rejected")
    void shouldRejectInFlightQueriesAfterStatementCloses() throws Exception {
        var response =
                mockedQuery(
                        singleColumnResultSet(
                                "greeting",
                                "greeting",
                                JdbcValue.newBuilder().setStringVal("hello").build()));
        var statement = statementFactory.createStatement();
        assertInFlightResultIsRejectedAfterStatementClose(
                statement, () -> statement.executeQuery("SELECT greeting"), response);

        var preparedStatement = statementFactory.prepareStatement("SELECT greeting");
        assertInFlightResultIsRejectedAfterStatementClose(
                preparedStatement, preparedStatement::executeQuery, response);

        var callableStatement = statementFactory.prepareCall("{ call greeting() }");
        assertInFlightResultIsRejectedAfterStatementClose(
                callableStatement, callableStatement::executeQuery, response);
    }

    @Test
    @DisplayName(
            "Given in-flight generated keys, when a Statement or PreparedStatement closes, then late keys are rejected")
    void shouldRejectInFlightGeneratedKeysAfterStatementCloses() throws Exception {
        var response =
                MockedQuery.newBuilder()
                        .setUpdateCount(1)
                        .setGeneratedKeys(twoRowResultSet("id", "id"))
                        .build();
        var statement = statementFactory.createStatement();
        assertInFlightResultIsRejectedAfterStatementClose(
                statement,
                () ->
                        statement.executeUpdate(
                                "UPDATE users SET active=true",
                                java.sql.Statement.RETURN_GENERATED_KEYS),
                response);

        var preparedStatement =
                statementFactory.prepareStatement(
                        "UPDATE users SET active=?", java.sql.Statement.RETURN_GENERATED_KEYS);
        assertInFlightResultIsRejectedAfterStatementClose(
                preparedStatement, preparedStatement::executeUpdate, response);
    }

    @Test
    @DisplayName(
            "Given a connection with an open ResultSet, when the connection is closed, then the ResultSet is closed")
    void shouldCloseOpenResultSetsWhenConnectionCloses() throws Exception {
        service.responder =
                request ->
                        mockedQuery(
                                singleColumnResultSet(
                                        "greeting",
                                        "greeting",
                                        JdbcValue.newBuilder().setStringVal("hello").build()));

        try (var connection = ConnectionFactory.create(mockConfig(server.getPort()));
                var statement = connection.createStatement()) {
            var resultSet = statement.executeQuery("SELECT greeting");

            connection.close();

            assertTrue(resultSet.isClosed());
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when setting config values, then getters return updated values")
    void shouldStoreAndReturnStatementConfigValues() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            statement.setMaxRows(50);
            statement.setLargeMaxRows(500L);
            statement.setQueryTimeout(12);
            statement.setFetchSize(25);
            statement.setFetchDirection(java.sql.ResultSet.FETCH_REVERSE);

            assertEquals(50, statement.getMaxRows());
            assertEquals(500L, statement.getLargeMaxRows());
            assertEquals(12, statement.getQueryTimeout());
            assertEquals(25, statement.getFetchSize());
            assertEquals(java.sql.ResultSet.FETCH_REVERSE, statement.getFetchDirection());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setting config values, then getters return updated values")
    void shouldStoreAndReturnPreparedStatementConfigValues() throws Exception {
        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setMaxRows(7);
            statement.setLargeMaxRows(70L);
            statement.setQueryTimeout(3);
            statement.setFetchSize(5);
            statement.setFetchDirection(java.sql.ResultSet.FETCH_UNKNOWN);

            assertEquals(7, statement.getMaxRows());
            assertEquals(70L, statement.getLargeMaxRows());
            assertEquals(3, statement.getQueryTimeout());
            assertEquals(5, statement.getFetchSize());
            assertEquals(java.sql.ResultSet.FETCH_UNKNOWN, statement.getFetchDirection());
        }
    }

    @Test
    @DisplayName(
            "Given statement executeUpdate with RETURN_GENERATED_KEYS, when getGeneratedKeys is called, then it returns keys from grpc result")
    void shouldReturnGeneratedKeysAfterStatementExecuteUpdateWithGeneratedKeysFlag()
            throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        try (var statement = statementFactory.createStatement()) {
            statement.executeUpdate(
                    "UPDATE users SET active=true", java.sql.Statement.RETURN_GENERATED_KEYS);

            try (var generatedKeys = statement.getGeneratedKeys()) {
                assertTrue(generatedKeys.next());
                assertEquals(1, generatedKeys.getObject(1));
            }
        }
    }

    @Test
    @DisplayName(
            "Given generated keys, when their statement is closed, then the generated-key ResultSet is closed")
    void shouldCloseGeneratedKeysWhenStatementCloses() throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        var statement = statementFactory.createStatement();
        statement.executeUpdate(
                "UPDATE users SET active=true", java.sql.Statement.RETURN_GENERATED_KEYS);
        var generatedKeys = statement.getGeneratedKeys();

        assertEquals(java.sql.ResultSet.TYPE_FORWARD_ONLY, generatedKeys.getType());
        assertEquals(java.sql.ResultSet.CONCUR_READ_ONLY, generatedKeys.getConcurrency());
        assertEquals(java.sql.ResultSet.CLOSE_CURSORS_AT_COMMIT, generatedKeys.getHoldability());
        assertFalse(generatedKeys.isClosed());

        statement.close();

        assertTrue(generatedKeys.isClosed());
    }

    @Test
    @DisplayName(
            "Given no generated keys, when the statement is closed, then the empty generated-key ResultSet is closed")
    void shouldCloseEmptyGeneratedKeysWhenStatementCloses() throws Exception {
        var statement = statementFactory.createStatement();
        var generatedKeys = statement.getGeneratedKeys();

        assertEquals(java.sql.ResultSet.TYPE_FORWARD_ONLY, generatedKeys.getType());
        assertEquals(java.sql.ResultSet.CONCUR_READ_ONLY, generatedKeys.getConcurrency());
        assertEquals(java.sql.ResultSet.CLOSE_CURSORS_AT_COMMIT, generatedKeys.getHoldability());

        statement.close();

        assertTrue(generatedKeys.isClosed());
    }

    @Test
    @DisplayName(
            "Given prepared statement created with generated keys mode, when executeUpdate is called, then getGeneratedKeys returns keys")
    void shouldReturnGeneratedKeysAfterPreparedStatementExecuteUpdateWhenConfigured()
            throws Exception {
        service.responder = request -> mockedQuery(twoRowResultSet("id", "id"));

        try (var statement =
                statementFactory.prepareStatement(
                        "UPDATE users SET active=?", java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setBoolean(1, true);
            statement.executeUpdate();

            try (var generatedKeys = statement.getGeneratedKeys()) {
                assertTrue(generatedKeys.next());
                assertEquals(1, generatedKeys.getObject(1));
            }
        }
    }

    @Test
    @DisplayName(
            "Given an update with separate generated keys, when replayed, then update count and keys are preserved")
    void shouldReplayUpdateCountSeparatelyFromGeneratedKeys() throws Exception {
        var generatedKeys = twoRowResultSet("id", "id");
        var updateResult =
                singleColumnResultSet(
                        "update_count",
                        "update_count",
                        JdbcValue.newBuilder().setLongVal(1).build());
        service.responder =
                request ->
                        MockedQuery.newBuilder()
                                .setResultSet(updateResult)
                                .setUpdateCount(1)
                                .setGeneratedKeys(generatedKeys)
                                .build();

        try (var statement =
                statementFactory.prepareStatement(
                        "INSERT INTO users(name) VALUES (?)",
                        java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, "Ada");
            assertEquals(1, statement.executeUpdate());

            try (var keys = statement.getGeneratedKeys()) {
                assertTrue(keys.next());
                assertEquals(1, keys.getInt("id"));
                assertTrue(keys.next());
                assertEquals(2, keys.getInt("id"));
                assertFalse(keys.next());
            }
        }
    }

    @Test
    @DisplayName(
            "Given an update with no generated keys, when requested, then an empty generated-keys result is returned")
    void shouldReturnEmptyGeneratedKeysWhenUpdateResponseHasNone() throws Exception {
        var updateResult =
                singleColumnResultSet(
                        "update_count",
                        "update_count",
                        JdbcValue.newBuilder().setLongVal(1).build());
        service.responder =
                request ->
                        MockedQuery.newBuilder()
                                .setResultSet(updateResult)
                                .setUpdateCount(1)
                                .build();

        try (var statement =
                statementFactory.prepareStatement(
                        "UPDATE users SET active=?", java.sql.Statement.RETURN_GENERATED_KEYS)) {
            statement.setBoolean(1, true);
            assertEquals(1, statement.executeUpdate());

            try (var keys = statement.getGeneratedKeys()) {
                assertEquals(1, keys.getMetaData().getColumnCount());
                assertFalse(keys.next());
            }
        }
    }

    @Test
    @DisplayName(
            "Given a statement batch, when executeBatch is called, then it returns each captured update count")
    void shouldReplayStatementBatchUpdateCounts() throws Exception {
        service.responder = request -> updateCountQuery(request.getSql().endsWith("id=1") ? 3 : 7);

        try (var statement = statementFactory.createStatement()) {
            statement.addBatch("UPDATE users SET active=true WHERE id=1");
            statement.addBatch("UPDATE users SET active=true WHERE id=2");

            var result = statement.executeBatch();

            assertEquals(2, result.length);
            assertEquals(3, result[0]);
            assertEquals(7, result[1]);
            assertEquals(2, service.callCount.get());
            assertEquals(-1, statement.getUpdateCount());
        }
    }

    @Test
    @DisplayName(
            "Given identical statement batch entries with different results, when replayed, then batch indices select each count")
    void shouldReplayIdenticalStatementBatchEntriesByIndex() throws Exception {
        service.responder = request -> updateCountQuery(request.getBatchIndex() == 0 ? 1 : 0);

        try (var statement = statementFactory.createStatement()) {
            statement.addBatch("DELETE FROM users WHERE id=7");
            statement.addBatch("DELETE FROM users WHERE id=7");

            var result = statement.executeBatch();

            assertEquals(1, result[0]);
            assertEquals(0, result[1]);
            assertTrue(service.lastRequest.get().hasBatchIndex());
            assertEquals(1, service.lastRequest.get().getBatchIndex());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement batch, when executeBatch is called, then it returns each captured update count")
    void shouldReplayPreparedStatementBatchUpdateCounts() throws Exception {
        service.responder =
                request ->
                        updateCountQuery(
                                request.getParameters(1).getValue().getLongVal() == 1 ? 3 : 7);

        try (var statement =
                statementFactory.prepareStatement("UPDATE users SET active=? WHERE id=?")) {
            statement.setBoolean(1, true);
            statement.setInt(2, 1);
            statement.addBatch();

            statement.setBoolean(1, false);
            statement.setInt(2, 2);
            statement.addBatch();

            var result = statement.executeBatch();

            assertEquals(2, result.length);
            assertEquals(3, result[0]);
            assertEquals(7, result[1]);
            assertEquals(2, service.callCount.get());
            assertEquals(-1, statement.getUpdateCount());
        }
    }

    @Test
    @DisplayName(
            "Given identical prepared batch entries with different results, when replayed, then batch indices select each count")
    void shouldReplayIdenticalPreparedBatchEntriesByIndex() throws Exception {
        service.responder = request -> updateCountQuery(request.getBatchIndex() == 0 ? 1 : 0);

        try (var statement = statementFactory.prepareStatement("DELETE FROM users WHERE id=?")) {
            statement.setInt(1, 7);
            statement.addBatch();
            statement.setInt(1, 7);
            statement.addBatch();

            var result = statement.executeBatch();

            assertEquals(1, result[0]);
            assertEquals(0, result[1]);
            assertTrue(service.lastRequest.get().hasBatchIndex());
            assertEquals(1, service.lastRequest.get().getBatchIndex());
        }
    }

    @Test
    @DisplayName(
            "Given a failed prepared batch lookup, when replayed, then BatchUpdateException preserves completed counts")
    void shouldPreserveCompletedCountsWhenPreparedBatchReplayFails() throws Exception {
        service.responder =
                request ->
                        request.getBatchIndex() == 0
                                ? updateCountQuery(5)
                                : MockedQuery.newBuilder()
                                        .setError(
                                                io.github.rroyoo.mockjdbc.mock.QueryError
                                                        .newBuilder()
                                                        .setType(
                                                                java.sql.SQLException.class
                                                                        .getName())
                                                        .setMessage("batch failure")
                                                        .build())
                                        .build();

        try (var statement =
                statementFactory.prepareStatement("UPDATE users SET active=? WHERE id=?")) {
            statement.setBoolean(1, true);
            statement.setInt(2, 1);
            statement.addBatch();
            statement.setBoolean(1, false);
            statement.setInt(2, 2);
            statement.addBatch();

            var error = assertThrows(java.sql.BatchUpdateException.class, statement::executeBatch);

            assertEquals("batch failure", error.getMessage());
            assertEquals(1, error.getUpdateCounts().length);
            assertEquals(5, error.getUpdateCounts()[0]);
            assertEquals(0, statement.executeBatch().length, "The failed batch should be cleared");
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement batch with large update counts, when executeLargeBatch is called, then it preserves each count")
    void shouldReplayPreparedStatementLargeBatchUpdateCounts() throws Exception {
        service.responder =
                request ->
                        updateCountQuery(
                                request.getParameters(1).getValue().getLongVal() == 1
                                        ? Integer.MAX_VALUE + 10L
                                        : Integer.MAX_VALUE + 20L);

        try (var statement =
                statementFactory.prepareStatement("UPDATE users SET active=? WHERE id=?")) {
            statement.setBoolean(1, true);
            statement.setInt(2, 1);
            statement.addBatch();
            statement.setBoolean(1, false);
            statement.setInt(2, 2);
            statement.addBatch();

            var result = statement.executeLargeBatch();

            assertEquals(Integer.MAX_VALUE + 10L, result[0]);
            assertEquals(Integer.MAX_VALUE + 20L, result[1]);
            assertEquals(2, service.callCount.get());
            assertEquals(-1L, statement.getLargeUpdateCount());
        }
    }

    @Test
    @DisplayName(
            "Given a new statement, when isPoolable is called, then it returns true by default")
    void shouldReturnTrueByDefaultForPoolable() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            assertTrue(statement.isPoolable());
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when setPoolable false is called, then isPoolable returns false")
    void shouldStorePoolableFlag() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            statement.setPoolable(false);
            assertFalse(statement.isPoolable());

            statement.setPoolable(true);
            assertTrue(statement.isPoolable());
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when setEscapeProcessing and setCursorName are called, then they do not throw")
    void shouldAcceptEscapeProcessingAndCursorNameWithoutThrowing() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            assertDoesNotThrow(() -> statement.setEscapeProcessing(false));
            assertDoesNotThrow(() -> statement.setEscapeProcessing(true));
            assertDoesNotThrow(() -> statement.setCursorName("my_cursor"));
        }
    }

    @Test
    @DisplayName("Given a statement, when cancel is called, then it does not throw")
    void shouldCancelWithoutThrowing() throws Exception {
        try (var statement = statementFactory.createStatement()) {
            assertDoesNotThrow(statement::cancel);
        }
    }

    @Test
    @DisplayName(
            "Given a statement, when getConnection is called, then it returns a non-null open connection")
    void shouldReturnOpenConnectionFromStatement() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.createStatement();
                var connection = statement.getConnection()) {
            assertNotNull(connection);
            assertFalse(connection.isClosed());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when numeric type setters are called, then they are sent in the lookup request")
    void shouldSendNumericTypeParametersToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?,?,?,?,?")) {
            statement.setDouble(1, 3.14);
            statement.setFloat(2, 2.72f);
            statement.setShort(3, (short) 42);
            statement.setByte(4, (byte) 7);
            statement.setBigDecimal(5, new BigDecimal("123.456"));
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(5, req.getParametersCount());
        assertEquals(3.14, req.getParameters(0).getValue().getDoubleVal(), 0.001);
        assertEquals(2.72f, (float) req.getParameters(1).getValue().getDoubleVal(), 0.001f);
        assertEquals(42L, req.getParameters(2).getValue().getLongVal());
        assertEquals(7L, req.getParameters(3).getValue().getLongVal());
        assertEquals("123.456", req.getParameters(4).getValue().getDecimalVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when temporal setters are called, then they are sent as strings in the lookup request")
    void shouldSendTemporalParametersToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var date = Date.valueOf("2026-03-13");
        var time = Time.valueOf("12:00:00");
        var timestamp = Timestamp.valueOf("2026-03-13 12:00:00");

        try (var statement = statementFactory.prepareStatement("SELECT ?,?,?")) {
            statement.setDate(1, date);
            statement.setTime(2, time);
            statement.setTimestamp(3, timestamp);
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(3, req.getParametersCount());
        assertEquals(date.toString(), req.getParameters(0).getValue().getStringVal());
        assertEquals(time.toString(), req.getParameters(1).getValue().getStringVal());
        assertEquals(timestamp.toString(), req.getParameters(2).getValue().getStringVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setBytes is called with a non-null value, then it is sent in the lookup request")
    void shouldSendBytesParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var data = new byte[] {1, 2, 3, 4};

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setBytes(1, data);
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(1, req.getParametersCount());
        assertEquals(
                com.google.protobuf.ByteString.copyFrom(data),
                req.getParameters(0).getValue().getBytesVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setNull(int,int,String) is called, then a null parameter is sent with the given type name")
    void shouldSendNullParameterWithTypeName() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setNull(1, Types.VARCHAR, "VARCHAR");
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(1, req.getParametersCount());
        assertTrue(req.getParameters(0).getValue().getIsNull());
        assertEquals("VARCHAR", req.getParameters(0).getTypeName());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setObject(int,Object,int) is called, then the value is sent")
    void shouldSendObjectParameterWithTargetType() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setObject(1, "hello", Types.VARCHAR);
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(1, req.getParametersCount());
        assertEquals("hello", req.getParameters(0).getValue().getStringVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when temporal Calendar overloads are called, then they do not throw")
    void shouldAcceptCalendarOverloadsWithoutThrowing() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var cal = Calendar.getInstance();
        var date = Date.valueOf("2026-03-13");
        var time = Time.valueOf("10:00:00");
        var timestamp = Timestamp.valueOf("2026-03-13 10:00:00");

        try (var statement = statementFactory.prepareStatement("SELECT ?,?,?")) {
            assertDoesNotThrow(() -> statement.setDate(1, date, cal));
            assertDoesNotThrow(() -> statement.setTime(2, time, cal));
            assertDoesNotThrow(() -> statement.setTimestamp(3, timestamp, cal));
            statement.executeUpdate();
        }

        assertEquals(3, service.lastRequest.get().getParametersCount());
    }

    @Test
    @DisplayName(
            "Given a prepared statement with bound parameters, when getParameterMetaData is called, then it returns count and types")
    void shouldReturnParameterMetaDataWithCorrectCountAndTypes() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?,?")) {
            statement.setString(1, "hello");
            statement.setInt(2, 42);

            var meta = statement.getParameterMetaData();
            assertNotNull(meta);
            assertEquals(2, meta.getParameterCount());
            assertEquals(Types.VARCHAR, meta.getParameterType(1));
            assertEquals(Types.INTEGER, meta.getParameterType(2));
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when getMetaData is called before execution, then it returns null")
    void shouldReturnNullForGetMetaDataBeforeExecution() throws Exception {
        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            assertNull(statement.getMetaData());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setURL is called, then the URL string is sent in the lookup request")
    void shouldSendUrlParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var url = new java.net.URL("https://example.com");

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setURL(1, url);
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(1, req.getParametersCount());
        assertEquals("https://example.com", req.getParameters(0).getValue().getStringVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setNString is called, then the value is sent as NVARCHAR")
    void shouldSendNStringParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setNString(1, "hélo");
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(1, req.getParametersCount());
        assertEquals("hélo", req.getParameters(0).getValue().getStringVal());
        assertEquals(java.sql.Types.NVARCHAR, req.getParameters(0).getSqlType());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setBinaryStream is called, then the bytes are sent in the lookup request")
    void shouldSendBinaryStreamParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var data = new byte[] {10, 20, 30};

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setBinaryStream(1, new java.io.ByteArrayInputStream(data));
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(
                com.google.protobuf.ByteString.copyFrom(data),
                req.getParameters(0).getValue().getBytesVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setCharacterStream is called, then the string content is sent as CLOB")
    void shouldSendCharacterStreamParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setCharacterStream(1, new java.io.StringReader("stream content"));
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals("stream content", req.getParameters(0).getValue().getStringVal());
        assertEquals(java.sql.Types.CLOB, req.getParameters(0).getSqlType());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setAsciiStream is called, then the ASCII string is sent in the lookup request")
    void shouldSendAsciiStreamParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var data = "ascii text".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setAsciiStream(1, new java.io.ByteArrayInputStream(data));
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals("ascii text", req.getParameters(0).getValue().getStringVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setBlob with InputStream is called, then the bytes are sent in the lookup request")
    void shouldSendBlobInputStreamParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var data = new byte[] {1, 2, 3};

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setBlob(1, new java.io.ByteArrayInputStream(data));
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(
                com.google.protobuf.ByteString.copyFrom(data),
                req.getParameters(0).getValue().getBytesVal());
        assertEquals(java.sql.Types.BLOB, req.getParameters(0).getSqlType());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setClob with Reader is called, then the text is sent in the lookup request")
    void shouldSendClobReaderParameterToGrpc() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?")) {
            statement.setClob(1, new java.io.StringReader("clob text"));
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals("clob text", req.getParameters(0).getValue().getStringVal());
        assertEquals(java.sql.Types.CLOB, req.getParameters(0).getSqlType());
    }

    @Test
    @DisplayName(
            "Given a callable statement, when OUT parameter is registered by index, then typed getters return default values")
    void shouldReturnDefaultOutValuesForRegisteredIndexParameter() throws Exception {
        try (var callable = statementFactory.prepareCall("{ call demo(?) }")) {
            callable.registerOutParameter(1, Types.INTEGER);

            assertEquals(0, callable.getInt(1));
            assertNull(callable.getObject(1));
            assertTrue(callable.wasNull());
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement, when the mock server returns OUT values, then getters expose them and request carries only IN parameters")
    void shouldExposeOutValuesReturnedByMockServer() throws Exception {
        service.responder =
                request ->
                        MockedQuery.newBuilder()
                                .setCallableStatement(
                                        io.github.rroyoo.mockjdbc.mock.CallableStatement
                                                .newBuilder()
                                                .setCallSql("{ ? = call add_numbers(?, ?) }")
                                                .addParameters(
                                                        outParameter(
                                                                1,
                                                                Types.INTEGER,
                                                                JdbcValue.newBuilder()
                                                                        .setLongVal(42)
                                                                        .build()))
                                                .addParameters(
                                                        outParameter(
                                                                2,
                                                                Types.INTEGER,
                                                                JdbcValue.newBuilder()
                                                                        .setLongVal(19)
                                                                        .build(),
                                                                java.sql.ParameterMetaData
                                                                        .parameterModeIn)))
                                .build();

        try (var callable = statementFactory.prepareCall("{ ? = call add_numbers(?, ?) }")) {
            callable.registerOutParameter(1, Types.INTEGER);
            callable.setInt(2, 19);
            callable.setInt(3, 23);
            callable.execute();

            assertEquals(42, callable.getInt(1));
            assertFalse(callable.wasNull());
            assertEquals(42L, callable.getLong(1));
            assertEquals("42", callable.getString(1));
            assertEquals(42, callable.getObject(1));
        }

        var request = service.lastRequest.get();
        assertEquals(2, request.getParametersCount());
        assertEquals(2, request.getParameters(0).getIndex());
        assertEquals(3, request.getParameters(1).getIndex());
    }

    @Test
    @DisplayName(
            "Given a callable statement executed twice, when the second response has no OUT values, then stale values are cleared and wasNull is true")
    void shouldClearOutValuesBetweenExecutions() throws Exception {
        service.responder =
                request ->
                        MockedQuery.newBuilder()
                                .setCallableStatement(
                                        io.github.rroyoo.mockjdbc.mock.CallableStatement
                                                .newBuilder()
                                                .addParameters(
                                                        outParameter(
                                                                1,
                                                                Types.VARCHAR,
                                                                JdbcValue.newBuilder()
                                                                        .setStringVal("done")
                                                                        .build())))
                                .build();

        try (var callable = statementFactory.prepareCall("{ ? = call status() }")) {
            callable.registerOutParameter(1, Types.VARCHAR);
            callable.execute();
            assertEquals("done", callable.getString(1));

            service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());
            callable.execute();

            assertNull(callable.getString(1));
            assertTrue(callable.wasNull());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when execute is called and the response has no columns, then it returns false and exposes the update count")
    void shouldReturnFalseFromExecuteWhenResponseHasNoResultSet() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("UPDATE users SET name = ?")) {
            statement.setString(1, "bob");

            assertFalse(statement.execute());
            assertEquals(0, statement.getUpdateCount());
            assertNull(statement.getResultSet());
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement, when the mock server returns a SQL NULL OUT value, then getters return defaults and wasNull is true")
    void shouldReportNullOutValueFromMockServer() throws Exception {
        service.responder =
                request ->
                        MockedQuery.newBuilder()
                                .setCallableStatement(
                                        io.github.rroyoo.mockjdbc.mock.CallableStatement
                                                .newBuilder()
                                                .addParameters(
                                                        outParameter(
                                                                1,
                                                                Types.INTEGER,
                                                                JdbcValue.newBuilder()
                                                                        .setIsNull(true)
                                                                        .build())))
                                .build();

        try (var callable = statementFactory.prepareCall("{ ? = call maybe() }")) {
            callable.registerOutParameter(1, Types.INTEGER);
            callable.execute();

            assertEquals(0, callable.getInt(1));
            assertTrue(callable.wasNull());
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement, when the mock server returns an unconvertible OUT value, then getter throws SQLException")
    void shouldFailWhenOutValueCannotBeConverted() throws Exception {
        service.responder =
                request ->
                        MockedQuery.newBuilder()
                                .setCallableStatement(
                                        io.github.rroyoo.mockjdbc.mock.CallableStatement
                                                .newBuilder()
                                                .addParameters(
                                                        outParameter(
                                                                1,
                                                                Types.VARCHAR,
                                                                JdbcValue.newBuilder()
                                                                        .setStringVal("abc")
                                                                        .build())))
                                .build();

        try (var callable = statementFactory.prepareCall("{ ? = call name() }")) {
            callable.registerOutParameter(1, Types.VARCHAR);
            callable.execute();

            assertThrows(java.sql.SQLException.class, () -> callable.getInt(1));
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement, when OUT parameter is registered by name, then typed getters return default values")
    void shouldReturnDefaultOutValuesForRegisteredNamedParameter() throws Exception {
        try (var callable = statementFactory.prepareCall("{ call demo(?) }")) {
            callable.registerOutParameter("out_status", Types.VARCHAR);

            assertNull(callable.getString("out_status"));
            assertEquals(0, callable.getInt("out_status"));
            assertTrue(callable.wasNull());
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement, when OUT parameter is not registered, then getter throws SQLException")
    void shouldFailWhenReadingUnregisteredOutParameter() throws Exception {
        try (var callable = statementFactory.prepareCall("{ call demo(?) }")) {
            assertThrows(java.sql.SQLException.class, () -> callable.getInt(1));
            assertThrows(java.sql.SQLException.class, () -> callable.getString("missing_out"));
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement with registered OUT index, when Calendar and typed getObject overloads are used, then they return default values")
    void shouldSupportCalendarAndTypedObjectOutGettersByIndex() throws Exception {
        try (var callable = statementFactory.prepareCall("{ call demo(?) }")) {
            callable.registerOutParameter(1, Types.TIMESTAMP);

            assertNull(callable.getTimestamp(1, Calendar.getInstance()));
            assertNull(callable.getObject(1, String.class));
            assertTrue(callable.wasNull());
        }
    }

    @Test
    @DisplayName(
            "Given a callable statement with registered OUT name, when Calendar and typed getObject overloads are used, then they return default values")
    void shouldSupportCalendarAndTypedObjectOutGettersByName() throws Exception {
        try (var callable = statementFactory.prepareCall("{ call demo(?) }")) {
            callable.registerOutParameter("out_created", Types.DATE);

            assertNull(callable.getDate("out_created", Calendar.getInstance()));
            assertNull(callable.getObject("out_created", String.class));
            assertTrue(callable.wasNull());
        }
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setObject receives Float/Date/Timestamp, then values are encoded with expected JDBC types")
    void shouldEncodeAdditionalSetObjectJavaTypes() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        var date = Date.valueOf("2026-03-13");
        var ts = Timestamp.valueOf("2026-03-13 11:22:33");

        try (var statement = statementFactory.prepareStatement("SELECT ?,?,?")) {
            statement.setObject(1, 1.5f);
            statement.setObject(2, date);
            statement.setObject(3, ts);
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(3, req.getParametersCount());
        assertEquals(Types.FLOAT, req.getParameters(0).getSqlType());
        assertEquals(1.5d, req.getParameters(0).getValue().getDoubleVal(), 0.0001d);
        assertEquals(Types.DATE, req.getParameters(1).getSqlType());
        assertEquals(date.toString(), req.getParameters(1).getValue().getStringVal());
        assertEquals(Types.TIMESTAMP, req.getParameters(2).getSqlType());
        assertEquals(ts.toString(), req.getParameters(2).getValue().getStringVal());
    }

    @Test
    @DisplayName(
            "Given a prepared statement, when setObject uses targetSqlType, then parameter type follows targetSqlType")
    void shouldHonorTargetSqlTypeInSetObject() throws Exception {
        service.responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        try (var statement = statementFactory.prepareStatement("SELECT ?,?")) {
            statement.setObject(1, 123, Types.BIGINT);
            statement.setObject(2, "42", Types.VARCHAR);
            statement.executeUpdate();
        }

        var req = service.lastRequest.get();
        assertNotNull(req);
        assertEquals(2, req.getParametersCount());
        assertEquals(Types.BIGINT, req.getParameters(0).getSqlType());
        assertEquals(123L, req.getParameters(0).getValue().getLongVal());
        assertEquals(Types.VARCHAR, req.getParameters(1).getSqlType());
        assertEquals("42", req.getParameters(1).getValue().getStringVal());
    }

    private void assertInFlightResultIsRejectedAfterStatementClose(
            Statement statement, Callable<?> operation, MockedQuery response) throws Exception {
        var requestReceived = new CountDownLatch(1);
        var releaseResponse = new CountDownLatch(1);
        service.responder =
                request -> {
                    requestReceived.countDown();
                    awaitResponseRelease(releaseResponse);
                    return response;
                };
        var executor = Executors.newSingleThreadExecutor();

        try {
            var execution = executor.submit(operation);
            assertTrue(requestReceived.await(10, TimeUnit.SECONDS));

            statement.close();
            releaseResponse.countDown();

            var failure =
                    assertThrows(
                            ExecutionException.class, () -> execution.get(10, TimeUnit.SECONDS));
            assertInstanceOf(SQLException.class, failure.getCause());
        } finally {
            releaseResponse.countDown();
            executor.shutdownNow();
            statement.close();
        }
    }

    private static void awaitResponseRelease(CountDownLatch releaseResponse) {
        try {
            if (!releaseResponse.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for statement closure");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for statement closure", e);
        }
    }

    private static MockConfig mockConfig(int port) {
        return new MockConfig(new MockConfig.MockServer("127.0.0.1", port), new Properties());
    }

    private static io.github.rroyoo.mockjdbc.mock.ParameterMetadata outParameter(
            int index, int sqlType, JdbcValue value) {
        return outParameter(index, sqlType, value, java.sql.ParameterMetaData.parameterModeOut);
    }

    private static io.github.rroyoo.mockjdbc.mock.ParameterMetadata outParameter(
            int index, int sqlType, JdbcValue value, int mode) {
        return io.github.rroyoo.mockjdbc.mock.ParameterMetadata.newBuilder()
                .setIndex(index)
                .setSqlType(sqlType)
                .setMode(mode)
                .setValue(value)
                .build();
    }

    private static MockedQuery mockedQuery(SerializedResultSet resultSet) {
        return MockedQuery.newBuilder().setResultSet(resultSet).build();
    }

    private static MockedQuery updateCountQuery(long updateCount) {
        return MockedQuery.newBuilder()
                .setResultSet(
                        singleColumnResultSet(
                                "update_count",
                                "update_count",
                                JdbcValue.newBuilder().setLongVal(updateCount).build()))
                .setUpdateCount(updateCount)
                .build();
    }

    private static SerializedResultSet singleColumnResultSet(
            String name, String label, JdbcValue value) {
        return SerializedResultSet.newBuilder()
                .addMetadata(
                        ColumnMetadata.newBuilder()
                                .setName(name)
                                .setLabel(label)
                                .setSqlType(Types.VARCHAR)
                                .setTypeName("VARCHAR")
                                .build())
                .addRows(Row.newBuilder().addValues(value).build())
                .build();
    }

    private static SerializedResultSet twoRowResultSet(String name, String label) {
        return SerializedResultSet.newBuilder()
                .addMetadata(
                        ColumnMetadata.newBuilder()
                                .setName(name)
                                .setLabel(label)
                                .setSqlType(Types.INTEGER)
                                .setTypeName("INTEGER")
                                .build())
                .addRows(
                        Row.newBuilder()
                                .addValues(JdbcValue.newBuilder().setLongVal(1).build())
                                .build())
                .addRows(
                        Row.newBuilder()
                                .addValues(JdbcValue.newBuilder().setLongVal(2).build())
                                .build())
                .build();
    }

    private static final class TestMockQueryService
            extends MockQueryServiceGrpc.MockQueryServiceImplBase {

        private final AtomicReference<QueryLookupRequest> lastRequest = new AtomicReference<>();
        private final AtomicInteger callCount = new AtomicInteger(0);
        private volatile Function<QueryLookupRequest, MockedQuery> responder =
                request -> mockedQuery(SerializedResultSet.getDefaultInstance());

        void reset() {
            lastRequest.set(null);
            callCount.set(0);
            responder = request -> mockedQuery(SerializedResultSet.getDefaultInstance());
        }

        @Override
        public void findMock(
                QueryLookupRequest request, StreamObserver<MockedQuery> responseObserver) {
            callCount.incrementAndGet();
            lastRequest.set(request);
            responseObserver.onNext(responder.apply(request));
            responseObserver.onCompleted();
        }
    }
}
