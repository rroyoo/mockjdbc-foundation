package io.github.rroyoo.mockjdbc.mock.statement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class ResultSetRegistry {

    private final Set<ResultSet> openResultSets = ConcurrentHashMap.newKeySet();
    private final Object lock = new Object();
    private boolean shutdown;

    ResultSet track(ResultSet resultSet) throws SQLException {
        if (resultSet == null) {
            throw new IllegalArgumentException("ResultSet cannot be null");
        }
        var tracked = ResultSetPolicyHandler.wrap(resultSet, this);
        synchronized (lock) {
            if (!shutdown) {
                openResultSets.add(tracked);
                return tracked;
            }
        }
        tracked.close();
        throw new SQLException("ResultSet registry is closed");
    }

    void unregister(ResultSet resultSet) {
        openResultSets.remove(resultSet);
    }

    void closeAll() throws SQLException {
        closeResultSets(snapshot());
    }

    void close() throws SQLException {
        ResultSet[] resultSets;
        synchronized (lock) {
            shutdown = true;
            resultSets = openResultSets.toArray(ResultSet[]::new);
        }
        closeResultSets(resultSets);
    }

    private ResultSet[] snapshot() {
        synchronized (lock) {
            return openResultSets.toArray(ResultSet[]::new);
        }
    }

    private static void closeResultSets(ResultSet[] resultSets) throws SQLException {
        SQLException failure = null;
        for (var resultSet : resultSets) {
            try {
                resultSet.close();
            } catch (SQLException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
    }
}
