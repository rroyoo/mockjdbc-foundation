package io.github.rroyoo.mockjdbc.mock.statement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class ResultSetRegistry {

    private final Set<ResultSet> openResultSets = ConcurrentHashMap.newKeySet();

    ResultSet track(ResultSet resultSet) {
        if (resultSet == null) {
            throw new IllegalArgumentException("ResultSet cannot be null");
        }
        var tracked = ResultSetPolicyHandler.wrap(resultSet, this);
        openResultSets.add(tracked);
        return tracked;
    }

    void unregister(ResultSet resultSet) {
        openResultSets.remove(resultSet);
    }

    void closeAll() throws SQLException {
        SQLException failure = null;
        for (var resultSet : openResultSets.toArray(ResultSet[]::new)) {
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
