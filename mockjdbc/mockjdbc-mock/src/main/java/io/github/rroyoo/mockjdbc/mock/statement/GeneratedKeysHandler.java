package io.github.rroyoo.mockjdbc.mock.statement;

import io.github.rroyoo.mockjdbc.mock.ColumnMetadata;
import io.github.rroyoo.mockjdbc.mock.SerializedResultSet;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.concurrent.atomic.AtomicReference;

final class GeneratedKeysHandler {

    private final AtomicReference<ResultSet> generatedKeys = new AtomicReference<>(null);
    private final ResultSetRegistry resultSets;

    GeneratedKeysHandler() {
        this(new ResultSetRegistry());
    }

    GeneratedKeysHandler(ResultSetRegistry resultSets) {
        this.resultSets = resultSets;
    }

    public synchronized void clearGeneratedKeys() throws SQLException {
        closeCurrent();
    }

    public synchronized void storeGeneratedKeys(SerializedResultSet serializedResultSet)
            throws SQLException {
        closeCurrent();
        generatedKeys.set(ResultSetFactory.create(serializedResultSet, resultSets));
    }

    public synchronized ResultSet getGeneratedKeys() throws SQLException {
        var current = generatedKeys.get();
        if (current == null) {
            current = ResultSetFactory.create(emptyGeneratedKeysResultSet(), resultSets);
            generatedKeys.set(current);
        }
        return current;
    }

    private static SerializedResultSet emptyGeneratedKeysResultSet() {
        return SerializedResultSet.newBuilder()
                .addMetadata(
                        ColumnMetadata.newBuilder()
                                .setName("GENERATED_KEY")
                                .setLabel("GENERATED_KEY")
                                .setSqlType(Types.BIGINT)
                                .setTypeName("BIGINT")
                                .build())
                .build();
    }

    private void closeCurrent() throws SQLException {
        var current = generatedKeys.get();
        if (current != null) {
            current.close();
            generatedKeys.set(null);
        }
    }

    synchronized void clearClosedReference() {
        generatedKeys.set(null);
    }
}
