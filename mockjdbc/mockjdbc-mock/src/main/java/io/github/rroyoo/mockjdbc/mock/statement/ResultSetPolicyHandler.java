package io.github.rroyoo.mockjdbc.mock.statement;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

final class ResultSetPolicyHandler implements InvocationHandler {

    private static final Set<String> RESULT_SET_MODE_METHODS =
            Set.of("getType", "getConcurrency", "getHoldability", "getFetchDirection");
    private static final Set<String> UNSUPPORTED_NAVIGATION =
            Set.of("absolute", "afterLast", "beforeFirst", "first", "last", "previous", "relative");
    private static final Set<String> UNSUPPORTED_UPDATES =
            Set.of(
                    "cancelRowUpdates",
                    "deleteRow",
                    "insertRow",
                    "moveToCurrentRow",
                    "moveToInsertRow",
                    "refreshRow",
                    "updateRow");

    private final ResultSet delegate;
    private final ResultSetRegistry registry;
    private final AtomicBoolean closed = new AtomicBoolean();

    private ResultSetPolicyHandler(ResultSet delegate, ResultSetRegistry registry) {
        if (delegate == null || registry == null) {
            throw new IllegalArgumentException("ResultSet delegate and registry are required");
        }
        this.delegate = delegate;
        this.registry = registry;
    }

    static ResultSet wrap(ResultSet delegate, ResultSetRegistry registry) {
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        new ResultSetPolicyHandler(delegate, registry));
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return invokeObjectMethod(proxy, method.getName(), args);
        }

        return invokeJdbcMethod(proxy, method, args);
    }

    private Object invokeJdbcMethod(Object proxy, Method method, Object[] args) throws Throwable {
        var name = method.getName();
        if (name.equals("isClosed")) {
            return closed.get();
        }
        if (name.equals("close")) {
            return close(proxy);
        }
        if (closed.get()) {
            throw new SQLException("ResultSet is closed");
        }
        if (RESULT_SET_MODE_METHODS.contains(name)) {
            return resultSetMode(name);
        }
        if (name.equals("setFetchDirection")) {
            return setFetchDirection((int) args[0]);
        }
        if (name.equals("isWrapperFor") || name.equals("unwrap")) {
            return invokeWrapperMethod(proxy, name, args);
        }
        return invokeSupportedMethod(method, args);
    }

    private static Object resultSetMode(String name) {
        return switch (name) {
            case "getType" -> ResultSet.TYPE_FORWARD_ONLY;
            case "getConcurrency" -> ResultSet.CONCUR_READ_ONLY;
            case "getHoldability" -> ResultSet.CLOSE_CURSORS_AT_COMMIT;
            case "getFetchDirection" -> ResultSet.FETCH_FORWARD;
            default -> throw new IllegalStateException("Unexpected ResultSet mode: " + name);
        };
    }

    private static Object invokeWrapperMethod(Object proxy, String name, Object[] args)
            throws SQLException {
        var type = (Class<?>) args[0];
        return name.equals("isWrapperFor") ? isWrapperFor(proxy, type) : unwrap(proxy, type);
    }

    private static Object invokeObjectMethod(Object proxy, String name, Object[] args) {
        return switch (name) {
            case "equals" -> proxy == (args != null ? args[0] : null);
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> "MockResultSet";
            default -> throw new IllegalStateException("Unexpected Object method: " + name);
        };
    }

    private Object setFetchDirection(int direction) throws SQLException {
        if (direction != ResultSet.FETCH_FORWARD
                && direction != ResultSet.FETCH_REVERSE
                && direction != ResultSet.FETCH_UNKNOWN) {
            throw new SQLException("Invalid fetch direction: " + direction);
        }
        if (direction != ResultSet.FETCH_FORWARD) {
            throw new SQLFeatureNotSupportedException(
                    "Fetch direction is not supported: " + direction);
        }
        return null;
    }

    private static boolean isWrapperFor(Object proxy, Class<?> type) throws SQLException {
        requireInterface(type);
        return type.isInstance(proxy);
    }

    private static Object unwrap(Object proxy, Class<?> type) throws SQLException {
        requireInterface(type);
        if (type.isInstance(proxy)) {
            return proxy;
        }
        throw new SQLException("Not a wrapper for " + type.getName());
    }

    private static void requireInterface(Class<?> type) throws SQLException {
        if (type == null) {
            throw new SQLException("Interface must not be null");
        }
    }

    private synchronized Object close(Object proxy) throws SQLException {
        if (closed.get()) {
            return null;
        }
        delegate.close();
        closed.set(true);
        registry.unregister((ResultSet) proxy);
        return null;
    }

    private Object invokeSupportedMethod(Method method, Object[] args) throws Throwable {
        var name = method.getName();
        if (UNSUPPORTED_NAVIGATION.contains(name)) {
            throw new SQLFeatureNotSupportedException(
                    "Navigation is not supported for forward-only ResultSet");
        }
        if (name.startsWith("update") || UNSUPPORTED_UPDATES.contains(name)) {
            throw new SQLFeatureNotSupportedException(
                    "Updates are not supported for read-only ResultSet");
        }
        try {
            return method.invoke(delegate, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
