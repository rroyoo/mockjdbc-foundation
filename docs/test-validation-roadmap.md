# Test Validation Roadmap

Canonical checklist for the integration-test work that validates the `mockjdbc-mock` and `mockjdbc-proxy` libraries through `mockjdbc-spring-users` (and the reactor integration tests). Update it in the same change as each slice so work can resume from here.

Related: `docs/next-steps.md` (general backlog), `docs/jdbc-supported-surface.md`, `docs/module-status-matrix.md`.

Statuses: `done`, `partial`, `open`, `deferred`, `blocked`.

## How to run the integration tests

```bash
cd mockjdbc && mvn -B -ntp install -DskipTests   # once, or after reactor changes
cd ../mockjdbc-spring-users && mvn -B -ntp test  # Docker + Compose v2 required
mvn -Dtest=UserControllerH2ProfileTest test        # record flow (H2 + proxy capture), no Docker
mvn -Dtest=UserControllerMockJdbcProfileTest test  # mock flow (WireMock stack via Testcontainers)
```

Conventions: JUnit 5, `@DisplayName` in Given-When-Then, `should...` method names. The `mockjdbc` profile tests start `docker-compose.yml` through Testcontainers `ComposeContainer` with `withLocalCompose(true)` (the stack bind-mounts sibling paths). WireMock stubs live in `mockjdbc-spring-users/docker/wiremock/mappings/`.

## Baseline (done)

- [x] Sample suite: H2 record flow and mock flow, 6 tests, Docker-managed backend (PR #11).
- [x] Procedure call with IN parameters in both flows (`{ call ADD_NUMBERS(?, ?) }`, 19 + 23 = 42).
- [x] Record flow asserts the captured `CallableStatement` event (SQL and bound parameters).

## Milestones

### M1. Record -> mock round trip
- [x] `done` E2E test: proxy capture -> Kafka -> WireMock bridge -> WireMock gRPC -> mock driver, with the stub generated from the captured event instead of hand-written.
  - Exit criteria: a query executed against H2 through the proxy is replayed by the mock driver with identical rows and parameters, with no hand-written stub.
  - `RecordReplayEndToEndTest` verifies the generated mapping and replays the captured H2 result through the mock driver. The proxy detects the database product once per registered data source and canonicalizes Oracle (`:1`, `:name`) and PostgreSQL (`$1`) bind markers to JDBC `?` before emitting each `MockedQuery`. It also recognizes MySQL, MariaDB, SQL Server, DB2, H2, and SQLite as pass-through JDBC `?` dialects; the bridge and mock driver retain only dialect-neutral SQL normalization.

### M2. Procedures beyond IN parameters (`done`)
- [x] `done` OUT / INOUT parameters in record and mock. The wiremock mapper emits `callableStatement.parameters` (OUT/INOUT) in the stub response; the mock exposes them via index-based `getXxx(int)`.
  - Limits: name-based OUT getters still return defaults; INOUT is lossy (the captured value is the OUT value); OUT values are not part of the stub key. H2 functions called with `{? = call f()}` return a result set from `execute()`, which the proxy does not defer, so the sample uses `executeUpdate()`.
- [x] `done` Procedure returning several rows and returning none in record/H2 and mock flows; captured result row counts are asserted.
- [x] `done` Procedure error surfaces as `SQLException` in record/H2 and mock; the captured event's exception type/message and the replayed exception type/message are asserted.
  - Exit criteria: OUT/INOUT values, multiple/empty results, and SQL exception type/message are covered in both record and replay flows.

### M3. Writes and transactions
- [x] `done` `executeUpdate` with generated keys. The H2 capture → Kafka → WireMock → mock-driver round trip preserves the update count and generated-key rows.
- [x] `done` Batch (`Statement` and `PreparedStatement`, including `executeLargeBatch`). Capture/replay preserves per-command indices, update counts, JDBC `SUCCESS_NO_INFO` values, and `BatchUpdateException` partial counts, including repeated identical commands with different outcomes.
  - Exit criteria: an H2 prepared batch containing duplicate deletes replays counts `[1, 0]` through Kafka/WireMock; unit coverage verifies plain/prepared batches, large counts, count sentinels, and partial failures.
- [ ] `deferred` Transaction data effects (`commit` / `rollback`) are not captured as query results; replay remains stateless. `commit` closes open ResultSets to honor JDBC close-at-commit behavior, while `rollback` remains a no-op. Revisit only if replay needs transactional data changes.
- [x] `done` `GET /users/{id}`, `PUT /users/{id}`, `DELETE /users/{id}` covered in both flows; H2 verifies persistence, while mock verifies each captured operation response without claiming mutable database state.
  - Exit criteria: successful GET/PUT/DELETE and not-found GET responses are asserted for H2 and mockjdbc profiles; mock replay remains explicitly stateless.

### M4. Type and metadata fidelity
- [x] `done` Null and `DECIMAL` values round-trip through H2 capture -> Kafka -> WireMock -> mock driver.
  - Exit criteria: the replay preserves a `DECIMAL` value and scale, returns null for a SQL `NULL` value, and reports `wasNull()`.
- [x] `done` `DATE`, `TIME`, and nanosecond `TIMESTAMP` values round-trip through H2 capture -> Kafka -> WireMock -> mock driver, including nulls. Protobuf timestamps converted to `DATE`/`TIME` use UTC regardless of the JVM default zone; dates that cannot be represented in that zone fail instead of normalizing.
  - Exit criteria: temporal values and null state are asserted end to end; non-UTC unit tests verify UTC conversion and rejection of unrepresentable protobuf- and string-backed `DATE` values.
- [x] `done` `BLOB` / `CLOB` values round-trip through H2 capture -> Kafka -> WireMock -> mock driver, including nulls. The proxy serializes JDBC `Blob` / `Clob` contents as bytes / text, and replay exposes typed JDBC LOB values.
  - Exit criteria: binary bytes (including non-text bytes), CLOB text, SQL types, and null state are asserted in unit and end-to-end tests; incompatible wire kinds fail with `SQLDataException`.
- [x] `done` `ResultSetMetaData` precision, scale, nullability, table/schema/catalog names, and auto-increment round-trip through proxy capture -> protobuf -> WireMock stub -> mock driver. Older events retain the previous defaults.
  - Exit criteria: metadata values survive end-to-end replay; unit tests verify optional-field presence, including zero/false/empty values, and legacy defaults.

### M5. Proxy behaviour
- [x] `done` Kafka delivery failure or full queue does not change JDBC return values; both drop policies and offered/sent/dropped/failed/queued statistics are asserted.
- [x] `done` Registered DataSources retain distinct `datasourceId` values, and Kafka records use the event datasource ID as the key.
- [ ] `deferred` Masking of sensitive parameters (feature not implemented yet).

### M6. Mock robustness
- [x] `done` No matching stub (default empty result) behaviour asserted.
  - Exit criteria: a query without a specific WireMock mapping matches the default response and returns zero columns and rows.
- [x] `done` Backend unavailable and gRPC deadline exceeded surface as clear `SQLException`s. Query deadlines default to 30 seconds and can be set with `grpcTimeoutMillis`; invalid non-positive values fail explicitly.
- [x] `done` Concurrent statements across two connections preserve each statement's result and prepared parameters, while connection configuration state remains isolated.
  - Exit criteria: two connections run three statements concurrently against the same gRPC endpoint; all results are released together, and tests assert statement result-set and connection-state isolation.

### M7. CI quality
- [x] `done` Confirm both Kafka Testcontainers suites run without skips in GitHub Actions (PR #14).
- [x] `done` JaCoCo line-coverage report with a combined minimum of 50%; 90% remains the target.
- [x] `done` `mockjdbc-proto` compatibility is checked in CI with Buf `FILE` rules against `main`.
  - Exit criteria: pull requests fail when Protobuf changes break `main`; push builds exercise the same check against the main schema. The check uses a pinned Buf CLI and needs no BSR credentials.

## Next recommended slice

All active M1-M7 validation work is complete. Public beta artifacts and the sample have since been validated; technical implementation continues in `docs/next-steps.md`. Add phase-specific integration evidence here for future M1-M7 integration changes.

## Log

- 2026-10-12: Roadmap created. Baseline delivered in PR #11 (procedure IN parameters, Testcontainers-managed mock backend).
- 2026-10-12: M2 OUT/INOUT done (mock handler, `PreparedStatementQueryHandler.onOutParameters`, `MockedQueryStubMapper` OUT response, sample record+mock tests, stub `find-mock-call-add-scalar-out.json`).
- 2026-10-12: M2 closed (record tests assert multiple/empty rows and captured SQLExceptions; mock tests replay multiple/empty rows and reconstruct the SQLNonTransientException). The focused sample tests passed: 12 run, 0 failures/errors/skips.
- 2026-11-04: M1 done. Added an E2E H2 capture → Kafka → WireMock bridge → gRPC → mock-driver test that replays a generated stub without a hand-written mapping. The test exposed and fixed SQL normalization mismatch between bridge matchers and mock-driver lookup requests.
- 2026-11-04: CI quality gate implemented in ADR-0005: GitHub Actions builds both Maven projects, reports test/coverage totals, enforces 50% combined line coverage, and publishes CodeQL findings. Local verification passed 349 tests with no skips and 75.45% line coverage. Testcontainers was updated to 1.21.4 with Docker API 1.44 pinned so the Kafka integration suites run on Docker Engine 29; the CI summary fails if either is skipped. PR #14 passed both push- and PR-triggered workflows, including CodeQL and the required non-skipped Kafka checks.
- 2026-11-05: M3 generated keys done. Added an additive `MockedQuery.generated_keys` field and verified that H2-captured `PreparedStatement.executeUpdate` returns the same update count and generated key through the WireMock replay path. The next slice is prepared batch execution.
- 2026-11-07: M3 batch execution done. Added batch indices to the event and lookup contracts so identical entries can map to distinct outcomes; plain/prepared capture and replay preserve counts, including large counts and JDBC sentinels. An H2 duplicate-delete batch round-trips `[1, 0]` through Kafka → WireMock → mock driver.
- 2026-11-07: Batch review follow-up preserves partial `BatchUpdateException` counts during capture and recreates `BatchUpdateException` during replay; regression tests cover plain and large prepared batches plus replayed partial counts.
- 2026-11-07: User API GET/PUT/DELETE coverage added for H2 and mockjdbc profiles. Transaction effects remain deferred because `commit` / `rollback` return no query payload and the mock is stateless; replay validates recorded SQL method results rather than transactional database changes.
- 2026-11-20: M4 null and `DECIMAL` values verified end to end, including decimal scale and `wasNull()` behavior; next slice is date/time fidelity.
- 2026-11-20: M4 `DATE`, `TIME`, and nanosecond `TIMESTAMP` values verified end to end with null preservation; protobuf-to-`DATE`/`TIME` conversion is now explicitly UTC. The next slice is `BLOB` / `CLOB`.
- 2026-11-20: M4 `BLOB` / `CLOB` values now round-trip as JDBC LOBs, including arbitrary binary bytes, Unicode CLOB text, and nulls. Protobuf wire-kind mismatches fail with `SQLDataException`; next is the additive `ColumnMetadata` extension tracked in `docs/next-steps.md`.
- 2026-11-20: M4 extended `ColumnMetadata` with optional JDBC precision, scale, nullability, table/schema/catalog names, and auto-increment. The values now round-trip through the bridge; absent fields from older events retain the former defaults. Next integration slice: M5 proxy failure/drop behavior and dispatch statistics.
- 2026-11-20: M5 failure/drop behavior verified: asynchronous delivery failures and full queues preserve JDBC `executeUpdate` results; `DROP_OLDEST` and `DROP_NEWEST` delivery behavior is covered, with offered/sent/dropped/failed/queued counters asserted. Next slice: distinct datasource IDs and datasource-oriented Kafka keys.
- 2026-11-20: M5 datasource identity and Kafka keying verified by the existing two-DataSource registry and producer-key tests. Next integration slice: M6 no-matching-stub behavior.
- 2026-11-22: M6 no-matching-stub behavior verified through the mockjdbc profile: an unmatched SQL query receives the default WireMock response with zero columns and rows. Next slice: backend-down / timeout error handling.
- 2026-11-22: M6 backend failure handling verified: unavailable gRPC backends and expired per-query deadlines surface as `SQLException` with status, SQL, and timeout context. `grpcTimeoutMillis` defaults to 30000 and is configurable by JDBC URL or connection properties. Next slice: concurrent connections and statements.
- 2026-11-22: M6 concurrency verified with three simultaneous statement queries across two connections against the same gRPC endpoint: each statement retained its own result set and prepared parameters, and connection configuration state did not leak. Next slice: M7 Protobuf compatibility check.
- 2026-11-22: M7 Protobuf compatibility is enforced with Buf `FILE` rules against the `main` schema in CI. The active M1-M7 validation checklist is complete; next work returns to the general statement-family backlog.
