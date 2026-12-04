# mockjdbc-spring-users

Independent Maven Spring Boot project at the repository root with a basic users API.

## Profiles

- `h2`: uses in-memory H2 datasource.
- `mockjdbc`: uses `io.github.rroyoo.mockjdbc.mock.driver.MockDriver` and an external WireMock gRPC server.
- `proxy`: registers a local datasource with the `mockjdbc-proxy` Java agent and publishes captured `MockedQuery` events to Kafka.

## Endpoints

- `GET /users`
- `GET /users/{id}`
- `POST /users`
- `PUT /users/{id}`
- `DELETE /users/{id}`

## Build and test

The `mockjdbc` profile tests and the record/replay E2E test use Testcontainers to start
the WireMock gRPC/Kafka stack from `docker-compose.yml`. The E2E test captures an H2
query, waits for the bridge-generated WireMock mapping, then replays it through the mock
driver without a hand-written mapping. Docker must be available; there is no need to
start the stack manually before running the tests. Testcontainers uses the local Docker
Compose v2 plugin to support the stack's relative mounts. The sibling MockJDBC reactor
artifacts must be installed first as described below.

The mock JDBC profile replays query responses but does not maintain mutable database
state. `commit` and `rollback` are no-ops; update and delete endpoints demonstrate their
JDBC operation results, not changes visible to later queries.

```bash
mvn test
```

Every build also checks Java formatting with Spotless (Google Java Format, AOSP style)
and cyclomatic complexity with PMD (method/constructor threshold 10). Java 21 or newer is
required to run the formatter. Both checks run during `validate` and fail the build on
violations. Apply the formatter with:

```bash
mvn spotless:apply
```

## Run with h2 profile

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=h2
```

## Run with mockjdbc profile

From the sample project root, stage the bridge and start WireMock gRPC:

```bash
mvn -B -ntp dependency:copy@stage-wiremock-bridge-for-compose
docker compose up -d wiremock-grpc
```

Then run the service:

```bash
mvn spring-boot:run -Dspring-boot.run.profiles=mockjdbc
```

The staging goal uses `mockjdbc.version` (default `0.1.0-SNAPSHOT`), so install the reactor first as described under [Local bootstrap](#local-bootstrap-install-the-reactor-first). To use the published beta instead, add `-Dmockjdbc.version=0.1.0-beta.1` to both Maven commands.

## Run with proxy profile

The `proxy` profile uses the Java agent and emits captured SQL and ResultSet data to Kafka.
Start the JVM with the built agent JAR:

```bash
mvn spring-boot:run \
  -Dspring-boot.run.profiles=proxy \
  -Dspring-boot.run.jvmArguments="-javaagent:../mockjdbc/mockjdbc-proxy/target/mockjdbc-proxy-0.1.0-SNAPSHOT.jar"
```

Optional environment overrides:

```bash
export MOCKJDBC_PROXY_KAFKA_BOOTSTRAP=localhost:9092
export MOCKJDBC_PROXY_KAFKA_TOPIC=mockjdbc.query.events
mvn spring-boot:run \
  -Dspring-boot.run.profiles=proxy \
  -Dspring-boot.run.jvmArguments="-javaagent:../mockjdbc/mockjdbc-proxy/target/mockjdbc-proxy-0.1.0-SNAPSHOT.jar"
```

## Local bootstrap (install the reactor first)

This project consumes the reusable modules through regular Maven coordinates, so install them into your local repository (`~/.m2`) before running `mockjdbc-spring-users`.

From the repository root (`mockjdbc-foundation`):

```bash
cd mockjdbc
mvn clean install -DskipTests
cd ../mockjdbc-spring-users
mvn test
```

To run the application manually with the mock profile, start its backend first:

```bash
# From the repository root:
cd mockjdbc-spring-users
mvn -B -ntp dependency:copy@stage-wiremock-bridge-for-compose
docker compose up -d wiremock-grpc
mvn spring-boot:run -Dspring-boot.run.profiles=mockjdbc
```

If the proxy profile is needed, ensure the sibling proxy jar exists first:

```bash
# From the repository root:
cd mockjdbc
mvn -pl mockjdbc-proxy -am package -DskipTests
```

## WireMock assets

- `docker-compose.yml`
- `docker/wiremock/mappings/` contains gRPC stubs for `MockQueryService/FindMock`; SQL matchers use the same normalized form as proxy-generated mappings (trimmed, lowercase, collapsed whitespace, no trailing semicolon)
- descriptors are generated at startup from `../mockjdbc/mockjdbc-proto/src/main/protobuf`
- the WireMock bridge JAR is copied from `target/wiremock-bridge`, staged by Maven from the `mockjdbc.version` coordinate. Test goals stage it automatically; manual Compose startup requires the staging command shown above.

## Notes

The application resolves `mockjdbc-mock`, `mockjdbc-proto`, and `mockjdbc-proxy` through regular Maven coordinates after the reactor is installed. The E2E test also resolves `mockjdbc-wiremock` from Maven using the same `mockjdbc.version` and stages it under `target/` before starting Compose. To exercise the published beta without reactor-installed artifacts, run:

```bash
mvn -B -ntp -Dmockjdbc.version=0.1.0-beta.1 verify
```

The descriptor is generated from the sibling `mockjdbc-proto` source tree; no reactor build output is needed for the E2E test. The `proxy` profile still attaches the reactor-built proxy JAR as a Java agent, so build the reactor first when using that profile:

```bash
cd mockjdbc
mvn -pl mockjdbc-proxy -am package -DskipTests
```
