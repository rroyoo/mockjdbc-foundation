package io.github.rroyoo.mockjdbc.mock.statement;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ResultSetRegistry {

    private final Set<ResultSet> openResultSets = new HashSet<>();
    private final Set<ResultSetRegistry> childRegistries = new HashSet<>();
    private final ResultSetRegistry parent;
    private final Object lock;
    private boolean shutdown;

    ResultSetRegistry() {
        this(null, new Object());
    }

    private ResultSetRegistry(ResultSetRegistry parent, Object lock) {
        this.parent = parent;
        this.lock = lock;
    }

    ResultSetRegistry createChild() throws SQLException {
        synchronized (lock) {
            if (isShutdownInHierarchy()) {
                throw new SQLException("ResultSet registry is closed");
            }
            var child = new ResultSetRegistry(this, lock);
            childRegistries.add(child);
            return child;
        }
    }

    ResultSet track(ResultSet resultSet) throws SQLException {
        if (resultSet == null) {
            throw new IllegalArgumentException("ResultSet cannot be null");
        }
        var tracked = ResultSetPolicyHandler.wrap(resultSet, this);
        synchronized (lock) {
            if (!isShutdownInHierarchy()) {
                openResultSets.add(tracked);
                return tracked;
            }
        }
        tracked.close();
        throw new SQLException("ResultSet registry is closed");
    }

    void unregister(ResultSet resultSet) {
        synchronized (lock) {
            openResultSets.remove(resultSet);
        }
    }

    void closeAll() throws SQLException {
        closeResultSets(snapshot());
    }

    void close() throws SQLException {
        ResultSet[] resultSets;
        synchronized (lock) {
            markShutdownRecursively();
            resultSets = snapshotRecursively();
        }
        closeResultSets(resultSets);
        synchronized (lock) {
            if (parent == null) {
                childRegistries.clear();
            } else {
                parent.childRegistries.remove(this);
            }
        }
    }

    private ResultSet[] snapshot() {
        synchronized (lock) {
            return snapshotRecursively();
        }
    }

    private boolean isShutdownInHierarchy() {
        for (var registry = this; registry != null; registry = registry.parent) {
            if (registry.shutdown) {
                return true;
            }
        }
        return false;
    }

    private void markShutdownRecursively() {
        shutdown = true;
        for (var child : childRegistries) {
            child.markShutdownRecursively();
        }
    }

    private ResultSet[] snapshotRecursively() {
        var resultSets = new ArrayList<ResultSet>();
        collectResultSets(resultSets);
        return resultSets.toArray(ResultSet[]::new);
    }

    private void collectResultSets(List<ResultSet> resultSets) {
        resultSets.addAll(openResultSets);
        for (var child : childRegistries) {
            child.collectResultSets(resultSets);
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
