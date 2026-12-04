package io.github.rroyoo.mockjdbc.mock.statement;

import io.github.rroyoo.mockjdbc.mock.JdbcValue;
import io.github.rroyoo.mockjdbc.mock.MockedQuery;
import io.github.rroyoo.mockjdbc.mock.ParameterMetadata;
import io.github.rroyoo.mockjdbc.mock.SerializedResultSet;
import io.github.rroyoo.mockjdbc.mock.driver.MockConfig;
import java.io.InputStream;
import java.io.Reader;
import java.math.BigDecimal;
import java.net.URL;
import java.sql.Array;
import java.sql.BatchUpdateException;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Date;
import java.sql.NClob;
import java.sql.ParameterMetaData;
import java.sql.Ref;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.RowId;
import java.sql.SQLException;
import java.sql.SQLXML;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

final class PreparedStatementQueryHandler {

    private final StatementLifecycleHandler lifecycle;
    private final StatementExecutionStateHandler executionState;
    private final GrpcMockQueryClient client;
    private final String sql;
    private final GeneratedKeysHandler generatedKeys;
    private final ResultSetRegistry resultSets;
    private final boolean returnGeneratedKeys;
    private final Map<Integer, ParameterMetadata> parameters = new TreeMap<>();
    private final List<List<ParameterMetadata>> parameterBatches = new ArrayList<>();
    private Consumer<List<ParameterMetadata>> outParametersListener = outParameters -> {};

    PreparedStatementQueryHandler(
            MockConfig mockConfig,
            StatementLifecycleHandler lifecycle,
            StatementExecutionStateHandler executionState,
            GeneratedKeysHandler generatedKeys,
            boolean returnGeneratedKeys,
            String sql) {
        this(
                mockConfig,
                lifecycle,
                executionState,
                generatedKeys,
                returnGeneratedKeys,
                sql,
                new ResultSetRegistry());
    }

    PreparedStatementQueryHandler(
            MockConfig mockConfig,
            StatementLifecycleHandler lifecycle,
            StatementExecutionStateHandler executionState,
            GeneratedKeysHandler generatedKeys,
            boolean returnGeneratedKeys,
            String sql,
            ResultSetRegistry resultSets) {
        this(
                new GrpcMockQueryClient(mockConfig),
                lifecycle,
                executionState,
                generatedKeys,
                returnGeneratedKeys,
                sql,
                resultSets);
    }

    PreparedStatementQueryHandler(
            GrpcMockQueryClient client,
            StatementLifecycleHandler lifecycle,
            StatementExecutionStateHandler executionState,
            GeneratedKeysHandler generatedKeys,
            boolean returnGeneratedKeys,
            String sql) {
        this(
                client,
                lifecycle,
                executionState,
                generatedKeys,
                returnGeneratedKeys,
                sql,
                new ResultSetRegistry());
    }

    PreparedStatementQueryHandler(
            GrpcMockQueryClient client,
            StatementLifecycleHandler lifecycle,
            StatementExecutionStateHandler executionState,
            GeneratedKeysHandler generatedKeys,
            boolean returnGeneratedKeys,
            String sql,
            ResultSetRegistry resultSets) {
        this.lifecycle = lifecycle;
        this.executionState = executionState;
        this.generatedKeys = generatedKeys;
        this.resultSets = resultSets;
        this.returnGeneratedKeys = returnGeneratedKeys;
        this.client = client;
        this.sql = sql;
    }

    /**
     * Receives the OUT/INOUT parameters returned by the mock backend after each callable execution.
     */
    void onOutParameters(Consumer<List<ParameterMetadata>> listener) {
        this.outParametersListener = listener;
    }

    private MockedQuery executeResponse(List<ParameterMetadata> requestParameters)
            throws SQLException {
        var response = client.findMock(sql, requestParameters);
        outParametersListener.accept(response.getCallableStatement().getParametersList());
        return response;
    }

    private SerializedResultSet execute(List<ParameterMetadata> requestParameters)
            throws SQLException {
        return executeResponse(requestParameters).getResultSet();
    }

    public void setString(int index, String value) throws SQLException {
        parameters.put(index, parameter(index, Types.VARCHAR, "VARCHAR", jdbcValue(value)));
    }

    public void setInt(int index, int value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.INTEGER,
                        "INTEGER",
                        JdbcValue.newBuilder().setLongVal(value).build()));
    }

    public void setLong(int index, long value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.BIGINT,
                        "BIGINT",
                        JdbcValue.newBuilder().setLongVal(value).build()));
    }

    public void setBoolean(int index, boolean value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.BOOLEAN,
                        "BOOLEAN",
                        JdbcValue.newBuilder().setBoolVal(value).build()));
    }

    public void setDouble(int index, double value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.DOUBLE,
                        "DOUBLE",
                        JdbcValue.newBuilder().setDoubleVal(value).build()));
    }

    public void setFloat(int index, float value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.FLOAT,
                        "FLOAT",
                        JdbcValue.newBuilder().setDoubleVal(value).build()));
    }

    public void setShort(int index, short value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.SMALLINT,
                        "SMALLINT",
                        JdbcValue.newBuilder().setLongVal(value).build()));
    }

    public void setByte(int index, byte value) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        Types.TINYINT,
                        "TINYINT",
                        JdbcValue.newBuilder().setLongVal(value).build()));
    }

    public void setBytes(int index, byte[] value) throws SQLException {
        if (value == null) {
            setNull(index, Types.BINARY);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.BINARY,
                            "BINARY",
                            JdbcValue.newBuilder()
                                    .setBytesVal(com.google.protobuf.ByteString.copyFrom(value))
                                    .build()));
        }
    }

    public void setBigDecimal(int index, BigDecimal value) throws SQLException {
        if (value == null) {
            setNull(index, Types.DECIMAL);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.DECIMAL,
                            "DECIMAL",
                            JdbcValue.newBuilder().setDecimalVal(value.toPlainString()).build()));
        }
    }

    public void setDate(int index, Date value) throws SQLException {
        if (value == null) {
            setNull(index, Types.DATE);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.DATE,
                            "DATE",
                            JdbcValue.newBuilder().setStringVal(value.toString()).build()));
        }
    }

    public void setTime(int index, Time value) throws SQLException {
        if (value == null) {
            setNull(index, Types.TIME);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.TIME,
                            "TIME",
                            JdbcValue.newBuilder().setStringVal(value.toString()).build()));
        }
    }

    public void setTimestamp(int index, Timestamp value) throws SQLException {
        if (value == null) {
            setNull(index, Types.TIMESTAMP);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.TIMESTAMP,
                            "TIMESTAMP",
                            JdbcValue.newBuilder().setStringVal(value.toString()).build()));
        }
    }

    public void setObject(int index, Object value) throws SQLException {
        if (value == null) {
            setNull(index, Types.NULL);
            return;
        }
        if (value instanceof String stringValue) {
            setString(index, stringValue);
            return;
        }
        if (setNumericOrBooleanObject(index, value)) {
            return;
        }
        if (value instanceof byte[] bytesValue) {
            setBytes(index, bytesValue);
            return;
        }
        if (value instanceof BigDecimal decimalValue) {
            setBigDecimal(index, decimalValue);
            return;
        }
        if (setTemporalObject(index, value)) {
            return;
        }
        if (value instanceof URL urlValue) {
            setURL(index, urlValue);
            return;
        }
        parameters.put(
                index,
                parameter(
                        index,
                        Types.JAVA_OBJECT,
                        value.getClass().getSimpleName(),
                        jdbcValue(value.toString())));
    }

    public void setNull(int index, int sqlType) throws SQLException {
        parameters.put(
                index,
                parameter(index, sqlType, "NULL", JdbcValue.newBuilder().setIsNull(true).build()));
    }

    public void setNull(int index, int sqlType, String typeName) throws SQLException {
        parameters.put(
                index,
                parameter(
                        index,
                        sqlType,
                        typeName != null ? typeName : "NULL",
                        JdbcValue.newBuilder().setIsNull(true).build()));
    }

    public void setObject(int index, Object value, int targetSqlType) throws SQLException {
        if (value == null) {
            setNull(index, targetSqlType);
            return;
        }
        if (!setObjectBySqlType(index, value, targetSqlType)) {
            setObject(index, value);
        }
    }

    private boolean setNumericOrBooleanObject(int index, Object value) throws SQLException {
        if (value instanceof Integer integerValue) setInt(index, integerValue);
        else if (value instanceof Long longValue) setLong(index, longValue);
        else if (value instanceof Boolean booleanValue) setBoolean(index, booleanValue);
        else if (value instanceof Double doubleValue) setDouble(index, doubleValue);
        else if (value instanceof Float floatValue) setFloat(index, floatValue);
        else if (value instanceof Short shortValue) setShort(index, shortValue);
        else if (value instanceof Byte byteValue) setByte(index, byteValue);
        else return false;
        return true;
    }

    private boolean setTemporalObject(int index, Object value) throws SQLException {
        if (value instanceof Date dateValue) setDate(index, dateValue);
        else if (value instanceof Time timeValue) setTime(index, timeValue);
        else if (value instanceof Timestamp timestampValue) setTimestamp(index, timestampValue);
        else return false;
        return true;
    }

    private boolean setObjectBySqlType(int index, Object value, int targetSqlType)
            throws SQLException {
        if (isTextType(targetSqlType)) {
            storeTypedParameter(index, targetSqlType, "VARCHAR", jdbcValue(String.valueOf(value)));
        } else if (isIntegralType(targetSqlType)) {
            setIntegralObject(index, value, targetSqlType);
        } else if (isFloatingType(targetSqlType)) {
            storeTypedParameter(
                    index,
                    targetSqlType,
                    "DOUBLE",
                    JdbcValue.newBuilder().setDoubleVal(((Number) value).doubleValue()).build());
        } else if (isDecimalType(targetSqlType)) {
            storeTypedParameter(
                    index,
                    targetSqlType,
                    "DECIMAL",
                    JdbcValue.newBuilder().setDecimalVal(String.valueOf(value)).build());
        } else if (isBooleanType(targetSqlType)) {
            storeTypedParameter(
                    index,
                    targetSqlType,
                    "BOOLEAN",
                    JdbcValue.newBuilder().setBoolVal((Boolean) value).build());
        } else if (isBinaryType(targetSqlType)) {
            setBinaryObject(index, value, targetSqlType);
        } else if (isTemporalType(targetSqlType)) {
            setTemporalSqlObject(index, value, targetSqlType);
        } else {
            return false;
        }
        return true;
    }

    private void setIntegralObject(int index, Object value, int targetSqlType) {
        var number = (Number) value;
        switch (targetSqlType) {
            case Types.INTEGER ->
                    storeTypedParameter(
                            index,
                            Types.INTEGER,
                            "INTEGER",
                            JdbcValue.newBuilder().setLongVal(number.intValue()).build());
            case Types.BIGINT ->
                    storeTypedParameter(
                            index,
                            Types.BIGINT,
                            "BIGINT",
                            JdbcValue.newBuilder().setLongVal(number.longValue()).build());
            case Types.SMALLINT ->
                    storeTypedParameter(
                            index,
                            Types.SMALLINT,
                            "SMALLINT",
                            JdbcValue.newBuilder().setLongVal(number.shortValue()).build());
            case Types.TINYINT ->
                    storeTypedParameter(
                            index,
                            Types.TINYINT,
                            "TINYINT",
                            JdbcValue.newBuilder().setLongVal(number.byteValue()).build());
            default -> throw new IllegalArgumentException("Unsupported integral SQL type");
        }
    }

    private void setBinaryObject(int index, Object value, int targetSqlType) {
        var bytes =
                value instanceof byte[] byteValue ? byteValue : String.valueOf(value).getBytes();
        storeTypedParameter(
                index,
                targetSqlType,
                "BINARY",
                JdbcValue.newBuilder()
                        .setBytesVal(com.google.protobuf.ByteString.copyFrom(bytes))
                        .build());
    }

    private void setTemporalSqlObject(int index, Object value, int targetSqlType) {
        var typeName =
                switch (targetSqlType) {
                    case Types.DATE -> "DATE";
                    case Types.TIME -> "TIME";
                    default -> "TIMESTAMP";
                };
        storeTypedParameter(
                index,
                targetSqlType,
                typeName,
                JdbcValue.newBuilder().setStringVal(String.valueOf(value)).build());
    }

    private static boolean isTextType(int sqlType) {
        return sqlType == Types.VARCHAR
                || sqlType == Types.CHAR
                || sqlType == Types.LONGVARCHAR
                || sqlType == Types.NVARCHAR
                || sqlType == Types.NCHAR
                || sqlType == Types.LONGNVARCHAR;
    }

    private static boolean isIntegralType(int sqlType) {
        return sqlType == Types.INTEGER
                || sqlType == Types.BIGINT
                || sqlType == Types.SMALLINT
                || sqlType == Types.TINYINT;
    }

    private static boolean isFloatingType(int sqlType) {
        return sqlType == Types.FLOAT || sqlType == Types.REAL || sqlType == Types.DOUBLE;
    }

    private static boolean isDecimalType(int sqlType) {
        return sqlType == Types.DECIMAL || sqlType == Types.NUMERIC;
    }

    private static boolean isBooleanType(int sqlType) {
        return sqlType == Types.BOOLEAN || sqlType == Types.BIT;
    }

    private static boolean isBinaryType(int sqlType) {
        return sqlType == Types.BINARY
                || sqlType == Types.VARBINARY
                || sqlType == Types.LONGVARBINARY;
    }

    private static boolean isTemporalType(int sqlType) {
        return sqlType == Types.DATE || sqlType == Types.TIME || sqlType == Types.TIMESTAMP;
    }

    private void storeTypedParameter(int index, int sqlType, String typeName, JdbcValue value) {
        parameters.put(index, parameter(index, sqlType, typeName, value));
    }

    public void setObject(int index, Object value, int targetSqlType, int scaleOrLength)
            throws SQLException {
        setObject(index, value, targetSqlType);
    }

    public void setDate(int index, Date value, Calendar cal) throws SQLException {
        setDate(index, value);
    }

    public void setTime(int index, Time value, Calendar cal) throws SQLException {
        setTime(index, value);
    }

    public void setTimestamp(int index, Timestamp value, Calendar cal) throws SQLException {
        setTimestamp(index, value);
    }

    public ParameterMetaData getParameterMetaData() throws SQLException {
        lifecycle.assertOpen();
        return new MockParameterMetaData(sortedParameters());
    }

    public ResultSetMetaData getMetaData() throws SQLException {
        lifecycle.assertOpen();
        // Metadata is only known at runtime after execution; return null as per JDBC spec.
        return null;
    }

    public void clearParameters() throws SQLException {
        parameters.clear();
    }

    // --- Advanced types ---

    public void setURL(int index, URL value) throws SQLException {
        if (value == null) {
            setNull(index, Types.DATALINK);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.DATALINK,
                            "DATALINK",
                            JdbcValue.newBuilder().setStringVal(value.toString()).build()));
        }
    }

    public void setBlob(int index, Blob value) throws SQLException {
        if (value == null) {
            setNull(index, Types.BLOB);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.BLOB,
                                "BLOB",
                                JdbcValue.newBuilder()
                                        .setBytesVal(
                                                com.google.protobuf.ByteString.copyFrom(
                                                        value.getBytes(1L, (int) value.length())))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Blob value", e);
            }
        }
    }

    public void setBlob(int index, InputStream inputStream) throws SQLException {
        if (inputStream == null) {
            setNull(index, Types.BLOB);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.BLOB,
                                "BLOB",
                                JdbcValue.newBuilder()
                                        .setBytesVal(
                                                com.google.protobuf.ByteString.readFrom(
                                                        inputStream))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Blob InputStream", e);
            }
        }
    }

    public void setBlob(int index, InputStream inputStream, long length) throws SQLException {
        setBlob(index, inputStream);
    }

    public void setClob(int index, Clob value) throws SQLException {
        if (value == null) {
            setNull(index, Types.CLOB);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.CLOB,
                                "CLOB",
                                JdbcValue.newBuilder()
                                        .setStringVal(value.getSubString(1L, (int) value.length()))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Clob value", e);
            }
        }
    }

    public void setClob(int index, Reader reader) throws SQLException {
        if (reader == null) {
            setNull(index, Types.CLOB);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.CLOB,
                                "CLOB",
                                JdbcValue.newBuilder()
                                        .setStringVal(
                                                new java.io.BufferedReader(reader)
                                                        .lines()
                                                        .collect(
                                                                java.util.stream.Collectors.joining(
                                                                        "\n")))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Clob Reader", e);
            }
        }
    }

    public void setClob(int index, Reader reader, long length) throws SQLException {
        setClob(index, reader);
    }

    public void setNClob(int index, NClob value) throws SQLException {
        if (value == null) {
            setNull(index, Types.NCLOB);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.NCLOB,
                                "NCLOB",
                                JdbcValue.newBuilder()
                                        .setStringVal(value.getSubString(1L, (int) value.length()))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read NClob value", e);
            }
        }
    }

    public void setNClob(int index, Reader reader) throws SQLException {
        if (reader == null) {
            setNull(index, Types.NCLOB);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.NCLOB,
                                "NCLOB",
                                JdbcValue.newBuilder()
                                        .setStringVal(
                                                new java.io.BufferedReader(reader)
                                                        .lines()
                                                        .collect(
                                                                java.util.stream.Collectors.joining(
                                                                        "\n")))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read NClob Reader", e);
            }
        }
    }

    public void setNClob(int index, Reader reader, long length) throws SQLException {
        setNClob(index, reader);
    }

    public void setArray(int index, Array value) throws SQLException {
        if (value == null) {
            setNull(index, Types.ARRAY);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.ARRAY,
                                value.getBaseTypeName(),
                                JdbcValue.newBuilder().setStringVal(value.toString()).build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Array value", e);
            }
        }
    }

    public void setRef(int index, Ref value) throws SQLException {
        if (value == null) {
            setNull(index, Types.REF);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.REF,
                                value.getBaseTypeName(),
                                JdbcValue.newBuilder().setStringVal(value.toString()).build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Ref value", e);
            }
        }
    }

    public void setRowId(int index, RowId value) throws SQLException {
        if (value == null) {
            setNull(index, Types.ROWID);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.ROWID,
                            "ROWID",
                            JdbcValue.newBuilder()
                                    .setBytesVal(
                                            com.google.protobuf.ByteString.copyFrom(
                                                    value.getBytes()))
                                    .build()));
        }
    }

    public void setSQLXML(int index, SQLXML value) throws SQLException {
        if (value == null) {
            setNull(index, Types.SQLXML);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.SQLXML,
                                "SQLXML",
                                JdbcValue.newBuilder().setStringVal(value.getString()).build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read SQLXML value", e);
            }
        }
    }

    public void setNString(int index, String value) throws SQLException {
        if (value == null) {
            setNull(index, Types.NVARCHAR);
        } else {
            parameters.put(
                    index,
                    parameter(
                            index,
                            Types.NVARCHAR,
                            "NVARCHAR",
                            JdbcValue.newBuilder().setStringVal(value).build()));
        }
    }

    public void setNCharacterStream(int index, Reader reader) throws SQLException {
        setNClob(index, reader);
    }

    public void setNCharacterStream(int index, Reader reader, long length) throws SQLException {
        setNClob(index, reader);
    }

    public void setCharacterStream(int index, Reader reader) throws SQLException {
        setClob(index, reader);
    }

    public void setCharacterStream(int index, Reader reader, int length) throws SQLException {
        setClob(index, reader);
    }

    public void setCharacterStream(int index, Reader reader, long length) throws SQLException {
        setClob(index, reader);
    }

    public void setBinaryStream(int index, InputStream inputStream) throws SQLException {
        setBlob(index, inputStream);
    }

    public void setBinaryStream(int index, InputStream inputStream, int length)
            throws SQLException {
        setBlob(index, inputStream);
    }

    public void setBinaryStream(int index, InputStream inputStream, long length)
            throws SQLException {
        setBlob(index, inputStream);
    }

    public void setAsciiStream(int index, InputStream inputStream) throws SQLException {
        if (inputStream == null) {
            setNull(index, Types.LONGVARCHAR);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.LONGVARCHAR,
                                "LONGVARCHAR",
                                JdbcValue.newBuilder()
                                        .setStringVal(
                                                new String(
                                                        inputStream.readAllBytes(),
                                                        java.nio.charset.StandardCharsets.US_ASCII))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read ASCII stream", e);
            }
        }
    }

    public void setAsciiStream(int index, InputStream inputStream, int length) throws SQLException {
        setAsciiStream(index, inputStream);
    }

    public void setAsciiStream(int index, InputStream inputStream, long length)
            throws SQLException {
        setAsciiStream(index, inputStream);
    }

    @SuppressWarnings("deprecation")
    public void setUnicodeStream(int index, InputStream inputStream, int length)
            throws SQLException {
        if (inputStream == null) {
            setNull(index, Types.LONGVARCHAR);
        } else {
            try {
                parameters.put(
                        index,
                        parameter(
                                index,
                                Types.LONGVARCHAR,
                                "LONGVARCHAR",
                                JdbcValue.newBuilder()
                                        .setStringVal(
                                                new String(
                                                        inputStream.readAllBytes(),
                                                        java.nio.charset.StandardCharsets.UTF_8))
                                        .build()));
            } catch (Exception e) {
                throw new SQLException("Failed to read Unicode stream", e);
            }
        }
    }

    public ResultSet executeQuery() throws SQLException {
        lifecycle.assertOpen();
        generatedKeys.clearGeneratedKeys();
        var resultSet = ResultSetFactory.create(execute(sortedParameters()), resultSets);
        executionState.storeResultSet(resultSet);
        return resultSet;
    }

    public boolean execute() throws SQLException {
        lifecycle.assertOpen();
        generatedKeys.clearGeneratedKeys();
        var serialized = execute(sortedParameters());
        if (serialized.getMetadataCount() == 0) {
            // No columns means no result set (update or callable without result), as in real JDBC
            // drivers
            executionState.storeUpdateCount(serialized.getRowsCount());
            return false;
        }
        executionState.storeResultSet(ResultSetFactory.create(serialized, resultSets));
        return true;
    }

    public int executeUpdate() throws SQLException {
        lifecycle.assertOpen();
        var response = executeResponse(sortedParameters());
        var resultSet = response.getResultSet();
        var count = GrpcMockQueryClient.updateCountAsInt(response);
        executionState.storeUpdateCount(count);
        if (returnGeneratedKeys) {
            storeGeneratedKeys(response);
        } else {
            generatedKeys.clearGeneratedKeys();
        }
        return count;
    }

    public long executeLargeUpdate() throws SQLException {
        lifecycle.assertOpen();
        var response = executeResponse(sortedParameters());
        var resultSet = response.getResultSet();
        var count = GrpcMockQueryClient.updateCount(response);
        executionState.storeLargeUpdateCount(count);
        if (returnGeneratedKeys) {
            storeGeneratedKeys(response);
        } else {
            generatedKeys.clearGeneratedKeys();
        }
        return count;
    }

    public ResultSet getResultSet() throws SQLException {
        lifecycle.assertOpen();
        return executionState.getResultSet();
    }

    private void storeGeneratedKeys(MockedQuery response) throws SQLException {
        if (GrpcMockQueryClient.hasGeneratedKeys(response)) {
            generatedKeys.storeGeneratedKeys(GrpcMockQueryClient.generatedKeys(response));
        } else {
            generatedKeys.clearGeneratedKeys();
        }
    }

    public int getUpdateCount() throws SQLException {
        lifecycle.assertOpen();
        return executionState.getUpdateCount();
    }

    public long getLargeUpdateCount() throws SQLException {
        lifecycle.assertOpen();
        return executionState.getLargeUpdateCount();
    }

    public boolean getMoreResults() throws SQLException {
        lifecycle.assertOpen();
        return executionState.getMoreResults();
    }

    public boolean getMoreResults(int current) throws SQLException {
        lifecycle.assertOpen();
        return executionState.getMoreResults(current);
    }

    public void closeOnCompletion() throws SQLException {
        lifecycle.assertOpen();
        executionState.closeOnCompletion();
    }

    public boolean isCloseOnCompletion() throws SQLException {
        lifecycle.assertOpen();
        return executionState.isCloseOnCompletion();
    }

    public ResultSet getGeneratedKeys() throws SQLException {
        lifecycle.assertOpen();
        return generatedKeys.getGeneratedKeys();
    }

    void closeResultSets() throws SQLException {
        SQLException failure = null;
        try {
            executionState.closeCurrentResultSet();
        } catch (SQLException e) {
            failure = e;
        }
        try {
            generatedKeys.clearGeneratedKeys();
        } catch (SQLException e) {
            if (failure == null) {
                failure = e;
            } else if (failure != e) {
                failure.addSuppressed(e);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    public void addBatch() throws SQLException {
        lifecycle.assertOpen();
        parameterBatches.add(sortedParameters());
    }

    public void clearBatch() throws SQLException {
        lifecycle.assertOpen();
        parameterBatches.clear();
    }

    public int[] executeBatch() throws SQLException {
        lifecycle.assertOpen();
        generatedKeys.clearGeneratedKeys();

        var result = new int[parameterBatches.size()];
        try {
            for (int i = 0; i < parameterBatches.size(); i++) {
                try {
                    result[i] =
                            GrpcMockQueryClient.updateCountAsInt(
                                    client.findMock(sql, parameterBatches.get(i), i));
                } catch (SQLException error) {
                    throw new BatchUpdateException(
                            error.getMessage(),
                            error.getSQLState(),
                            error.getErrorCode(),
                            java.util.Arrays.copyOf(result, i),
                            error);
                }
            }
        } finally {
            parameterBatches.clear();
            executionState.storeUpdateCount(-1);
        }
        return result;
    }

    public long[] executeLargeBatch() throws SQLException {
        lifecycle.assertOpen();
        generatedKeys.clearGeneratedKeys();

        var result = new long[parameterBatches.size()];
        try {
            for (int i = 0; i < parameterBatches.size(); i++) {
                try {
                    result[i] =
                            GrpcMockQueryClient.updateCount(
                                    client.findMock(sql, parameterBatches.get(i), i));
                } catch (SQLException error) {
                    throw new BatchUpdateException(
                            error.getMessage(),
                            error.getSQLState(),
                            error.getErrorCode(),
                            java.util.Arrays.copyOf(result, i),
                            error);
                }
            }
        } finally {
            parameterBatches.clear();
            executionState.storeLargeUpdateCount(-1L);
        }
        return result;
    }

    private List<ParameterMetadata> sortedParameters() {
        return List.copyOf(parameters.values());
    }

    private static ParameterMetadata parameter(
            int index, int sqlType, String typeName, JdbcValue value) {
        return ParameterMetadata.newBuilder()
                .setIndex(index)
                .setSqlType(sqlType)
                .setTypeName(typeName)
                .setMode(0)
                .setValue(value)
                .build();
    }

    private static JdbcValue jdbcValue(String value) {
        if (value == null) {
            return JdbcValue.newBuilder().setIsNull(true).build();
        }
        return JdbcValue.newBuilder().setStringVal(value).build();
    }
}
