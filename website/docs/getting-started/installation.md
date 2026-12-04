---
id: installation
title: Installation
sidebar_position: 1
---

## Requirements

- Java 17+ (CI builds and tests on Java 21)
- Maven 3.9.6 or newer (required by the Protobuf build plugin)
- Docker, only if you want to run the Kafka/WireMock integration tests

## Maven Central

Version `0.1.0-beta.1` is published to Maven Central. The published artifacts are:

| Artifact | Use it for |
|---|---|
| `mockjdbc-proto` | Protobuf/gRPC contracts (transitive dependency of the other modules). |
| `mockjdbc-proxy` | The capture agent, attached as a Java agent to the application you want to record. |
| `mockjdbc-wiremock` | The Kafka-to-WireMock bridge extension. |
| `mockjdbc-mock` | The replay-side JDBC driver (`jdbc:mock://...`). |

To use the replay driver, add this dependency:

```xml
<dependency>
    <groupId>io.github.rroyoo.mockjdbc</groupId>
    <artifactId>mockjdbc-mock</artifactId>
    <version>0.1.0-beta.1</version>
</dependency>
```

The capture agent and WireMock bridge use the same version. `mockjdbc-proto` is normally a transitive dependency. See the [WireMock bridge guide](../guides/wiremock-bridge.md) for its packaging and runtime requirements.

:::caution
This is a beta release, not a stable `1.0.0` release. JDBC coverage is partial, and MockJDBC is intended for debugging and testing, not production deployment.
:::

## Build from source

Use the source build when developing MockJDBC or running the repository's sample against local reactor artifacts:

```bash
git clone https://github.com/rroyoo/mockjdbc-foundation.git
cd mockjdbc-foundation/mockjdbc
mvn -B -ntp clean install
```

This installs `mockjdbc-proto`, `mockjdbc-mock`, `mockjdbc-proxy`, and `mockjdbc-wiremock` into your local Maven repository (`~/.m2`) at the development version `0.1.0-SNAPSHOT`, so local projects, including the sample app, can resolve them.

For example, after the reactor install, a local project can depend on the snapshot driver:

```xml
<dependency>
    <groupId>io.github.rroyoo.mockjdbc</groupId>
    <artifactId>mockjdbc-mock</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## Run the sample application

The repository ships a runnable Spring Boot sample, [`mockjdbc-spring-users`](https://github.com/rroyoo/mockjdbc-foundation/tree/main/mockjdbc-spring-users), demonstrating all three profiles (H2, proxy capture, mock replay):

```bash
cd ../mockjdbc-spring-users
mvn -B -ntp verify
```

Continue with [capturing SQL with the proxy agent](capturing-with-the-proxy-agent.md) or jump straight to the [end-to-end tutorial](../guides/end-to-end-tutorial.md).
