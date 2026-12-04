---
id: replaying-with-the-mock-driver
title: Replaying with the mock driver
sidebar_position: 3
---

`mockjdbc-mock` is a real `java.sql.Driver`. It self-registers via `META-INF/services`, so `DriverManager` discovers it automatically once it's on the classpath — no manual `Class.forName(...)` call is required.

## Connection URL

```
jdbc:mock://<host>:<port>/?grpcTimeoutMillis=<milliseconds>
```

```java
Connection connection = DriverManager.getConnection(
        "jdbc:mock://localhost:50051/?grpcTimeoutMillis=30000");
```

| URL component | Type | Required | Default | Notes |
|---|---|---|---|---|
| `<host>` | hostname | yes | — | gRPC server host (the WireMock gRPC extension endpoint) |
| `<port>` | integer | yes | — | gRPC server port |
| `grpcTimeoutMillis` | positive integer | no | `30000` | Per-query gRPC deadline in milliseconds; also accepted through JDBC connection properties. |

## How a query is resolved

1. Your application executes a `Statement`/`PreparedStatement`/`CallableStatement` as usual.
2. The ByteBuddy-generated statement implementation calls `GrpcMockQueryClient`, which invokes `MockQueryService.FindMock` over gRPC against the configured WireMock gRPC endpoint.
3. `ResultSetFactory` converts the returned payload into a JDBC `ResultSet` (or update count / generated keys), coercing values to their declared SQL type.

Because the mock driver runs against WireMock stubs rather than a real database, replay is **stateless**: `commit`/`rollback` are tracked but are no-ops, and there is no transactional persistence between statements. See [Known limitations](../reference/known-limitations.md).

## Minimal example

```java
import java.sql.*;

try (Connection connection =
        DriverManager.getConnection("jdbc:mock://localhost:50051")) {
    try (PreparedStatement statement =
            connection.prepareStatement("SELECT id, name FROM users WHERE id = ?")) {
        statement.setLong(1, 42L);
        try (ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                System.out.println(resultSet.getLong("id") + " " + resultSet.getString("name"));
            }
        }
    }
}
```

This returns whatever row(s) the WireMock gRPC backend has registered as a stub for that normalized SQL — see the [WireMock bridge guide](../guides/wiremock-bridge.md) for how those stubs get created from captured traffic.

## Spring Boot example

The sample app's `mockjdbc` profile configures a plain `DataSource` with the mock driver:

```yaml
spring:
  datasource:
    url: jdbc:mock://${MOCKJDBC_GRPC_HOST:localhost}:${MOCKJDBC_GRPC_PORT:8088}
```

From the sample project root, after following the [source installation instructions](installation.md#build-from-source), stage the bridge before starting Compose:

```bash
mvn -B -ntp dependency:copy@stage-wiremock-bridge-for-compose
docker compose up -d wiremock-grpc
mvn spring-boot:run -Dspring-boot.run.profiles=mockjdbc
```

The sample defaults to `0.1.0-SNAPSHOT`. To use the published beta without installing the reactor, add `-Dmockjdbc.version=0.1.0-beta.1` to both Maven commands.

Next: see the [supported JDBC surface](../reference/supported-jdbc-surface.md) for exactly which `Connection`/`Statement` methods are implemented, or follow the [end-to-end tutorial](../guides/end-to-end-tutorial.md) to capture real traffic and replay it with this driver.
