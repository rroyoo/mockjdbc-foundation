package io.github.rroyoo.mockjdbc.mock.statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ResultSetRegistryTest {

    @Test
    @DisplayName(
            "Given connection shutdown during cursor closure, when a ResultSet registers, then it is closed and rejected")
    void shouldCloseAndRejectResultSetsRegisteredDuringShutdown() throws Exception {
        var connectionRegistry = new ResultSetRegistry();
        assertClosesAndRejectsLateRegistration(
                connectionRegistry, connectionRegistry.createChild());
    }

    @Test
    @DisplayName(
            "Given statement shutdown during cursor closure, when a ResultSet registers, then it is closed and rejected")
    void shouldCloseAndRejectResultSetsRegisteredDuringStatementShutdown() throws Exception {
        var statementRegistry = new ResultSetRegistry().createChild();
        assertClosesAndRejectsLateRegistration(statementRegistry, statementRegistry);
    }

    @Test
    @DisplayName(
            "Given multiple cursor close failures, when shutdown runs, then failures are suppressed and late registrations are rejected")
    void shouldAggregateCloseFailuresAndRejectRegistrationAfterShutdown() throws Exception {
        var registry = new ResultSetRegistry();
        var firstFailure = new SQLException("first close failure");
        var secondFailure = new SQLException("second close failure");
        var firstClosed = new AtomicBoolean();
        var secondClosed = new AtomicBoolean();
        var firstCloseAttempts = new AtomicInteger();
        var secondCloseAttempts = new AtomicInteger();
        var first =
                registry.track(
                        resultSetThatFailsOnce(firstClosed, firstCloseAttempts, firstFailure));
        var second =
                registry.track(
                        resultSetThatFailsOnce(secondClosed, secondCloseAttempts, secondFailure));

        var failure = assertThrows(SQLException.class, registry::close);

        assertEquals(1, firstCloseAttempts.get());
        assertEquals(1, secondCloseAttempts.get());
        assertTrue(failure == firstFailure || failure == secondFailure);
        assertEquals(1, failure.getSuppressed().length);
        assertSame(
                failure == firstFailure ? secondFailure : firstFailure, failure.getSuppressed()[0]);

        var lateClosed = new AtomicBoolean();
        var rejection =
                assertThrows(
                        SQLException.class,
                        () -> registry.track(resultSet(lateClosed, null, null)));
        assertEquals("ResultSet registry is closed", rejection.getMessage());
        assertTrue(lateClosed.get());

        registry.close();
        assertEquals(2, firstCloseAttempts.get());
        assertEquals(2, secondCloseAttempts.get());
        assertTrue(first.isClosed());
        assertTrue(second.isClosed());
        assertTrue(firstClosed.get());
        assertTrue(secondClosed.get());
    }

    private void assertClosesAndRejectsLateRegistration(
            ResultSetRegistry shutdownRegistry, ResultSetRegistry registrationRegistry)
            throws Exception {
        var closeStarted = new CountDownLatch(1);
        var releaseClose = new CountDownLatch(1);
        var existingDelegateClosed = new AtomicBoolean();
        var existing =
                registrationRegistry.track(
                        resultSet(existingDelegateClosed, closeStarted, releaseClose));
        var executor = Executors.newSingleThreadExecutor();

        try {
            var shutdown =
                    executor.submit(
                            () -> {
                                shutdownRegistry.close();
                                return null;
                            });
            assertTrue(closeStarted.await(5, TimeUnit.SECONDS));

            var lateDelegateClosed = new AtomicBoolean();
            assertThrows(
                    SQLException.class,
                    () -> registrationRegistry.track(resultSet(lateDelegateClosed, null, null)));
            assertTrue(lateDelegateClosed.get());

            releaseClose.countDown();
            shutdown.get(5, TimeUnit.SECONDS);
            assertTrue(existing.isClosed());
            assertTrue(existingDelegateClosed.get());
        } finally {
            releaseClose.countDown();
            executor.shutdownNow();
        }
    }

    private static ResultSet resultSetThatFailsOnce(
            AtomicBoolean closed, AtomicInteger closeAttempts, SQLException firstFailure) {
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("close")) {
                                if (closeAttempts.incrementAndGet() == 1) {
                                    throw firstFailure;
                                }
                                closed.set(true);
                                return null;
                            }
                            throw new SQLFeatureNotSupportedException(
                                    "Unexpected ResultSet method: " + method.getName());
                        });
    }

    private static ResultSet resultSet(
            AtomicBoolean closed, CountDownLatch closeStarted, CountDownLatch releaseClose) {
        return (ResultSet)
                Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[] {ResultSet.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("close")) {
                                if (closeStarted != null) {
                                    closeStarted.countDown();
                                    awaitRelease(releaseClose);
                                }
                                closed.set(true);
                                return null;
                            }
                            throw new SQLFeatureNotSupportedException(
                                    "Unexpected ResultSet method: " + method.getName());
                        });
    }

    private static void awaitRelease(CountDownLatch releaseClose) throws SQLException {
        try {
            if (!releaseClose.await(5, TimeUnit.SECONDS)) {
                throw new SQLException("Timed out waiting for ResultSet close release");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Interrupted while closing ResultSet", e);
        }
    }
}
