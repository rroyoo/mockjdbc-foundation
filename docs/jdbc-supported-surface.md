# Supported JDBC Surface

## 1. Purpose and Scope

This document tracks the currently supported JDBC behavior for:
- `Connection`
- `Statement`
- `PreparedStatement`
- `CallableStatement`

Source of truth:
- `mockjdbc/mockjdbc-mock/src/main/java/io/github/rroyoo/mockjdbc/mock/connection/ConnectionFactory.java`
- `mockjdbc/mockjdbc-mock/src/main/java/io/github/rroyoo/mockjdbc/mock/statement/StatementFactory.java`

## 2. Status Legend

- `implemented`: wired in factory and behavior covered by tests.
- `partial`: wired, but semantics/overloads/tests are not complete.
- `open`: not wired yet, or placeholder behavior remains.
- `deferred`: intentionally postponed with explicit rationale.

## 3. Snapshot Matrix

| Interface | Status | Primary Evidence | Notes |
|---|---|---|---|
| `Connection` | `partial` | `ConnectionFactory`, `ConnectionFactoryTest`, `ConnectionJdbcSurfaceTest` | Lifecycle/config/client-info/warnings/statement creation, validity, wrappers, metadata, type map and LOB/array/struct factories are covered; request/sharding and `createSQLXML` are explicitly unsupported |
| `Statement` | `partial` | `StatementFactory`, `StatementFactoryTest` | Broad execution/batch/config coverage; wrappers are implemented, result-set overload semantics remain partial, and SQL quoting/identifier helpers are explicitly unsupported |
| `PreparedStatement` | `partial` | `StatementFactory` prepared interceptors, `StatementFactoryTest` | Many bind/execute methods covered; full contract matrix still pending |
| `CallableStatement` | `partial` | `StatementFactory` callable interceptors, `StatementFactoryTest` | Core OUT param behavior present; full callable surface still pending |

## 4. Interface Surfaces

### 4.1 Connection

**Implemented groups**
- Lifecycle: `close`, `isClosed`, `isValid`, `abort`
- Transaction hooks: `setAutoCommit`, `getAutoCommit`, `commit`, `rollback`
  - Replay tracks `autoCommit` per connection; a successful `commit` requires auto-commit to be disabled and closes open ResultSets. Re-enabling auto-commit also closes them, while `rollback` remains a no-op. Neither operation provides transactional persistence.
- Savepoint basic hooks: `setSavepoint`, `releaseSavepoint`, `rollback(savepoint)`
- Config/state: read-only, isolation, holdability, catalog, schema, network timeout
  - Holdability is fixed at `CLOSE_CURSORS_AT_COMMIT`; `HOLD_CURSORS_OVER_COMMIT` is explicitly unsupported and invalid values raise `SQLException`.
- Warnings and client info
- `nativeSQL` (identity; `null` is rejected with `SQLException`)
- Type map: `getTypeMap`, `setTypeMap` (per-connection state, defensive copies)
- Wrapper methods: `unwrap`, `isWrapperFor` (the connection proxy itself)
- `getMetaData`: product, driver, JDBC version, URL and `getConnection`; every catalog query throws `SQLFeatureNotSupportedException`
- LOB factories: `createBlob`, `createClob`, `createNClob` (in-memory, writable)
- `createArrayOf`, `createStruct` (in-memory values; `Array.getResultSet` is unsupported)
- Statement creation delegation: `createStatement`, `prepareStatement`, `prepareCall` overloads
- Operations that need an open connection (`getMetaData`, type map, `nativeSQL`, LOB/array/struct factories) throw `SQLException` after `close`

**Partial groups**
- Savepoint semantics are intentionally simplified

**Explicitly unsupported (throw `SQLFeatureNotSupportedException`)**
- `createSQLXML`
- Request and sharding methods: `beginRequest`, `endRequest`, `setShardingKey`, `setShardingKeyIfValid`
- Any other `Connection` method that is not wired

### 4.2 Statement

**Implemented groups**
- Query/update/large-update execution families
- Generated keys for `executeUpdate` calls that request them
- Batch capture/replay for `Statement` and `PreparedStatement`; each command preserves its index and update count, including `executeLargeBatch` counts, JDBC count sentinels, partial `BatchUpdateException` counts, and duplicate entries with distinct outcomes.
- Result-state APIs (`executeBatch`, `executeLargeBatch`, `getResultSet`, `getGeneratedKeys`, `getUpdateCount`, `getMoreResults`)
- Wrapper methods: `unwrap` and `isWrapperFor` report the interfaces implemented by the statement proxy; unwrapping unsupported or null interfaces throws `SQLException`.
- Lifecycle and warnings
- Config (`maxRows`, `largeMaxRows`, timeout, fetch direction/size, result-set config getters)
- Misc (`setPoolable`, `cancel`, `getConnection`, cursor/escape hooks)

**Result-set modes**
- Statement-family creation overloads accept only `TYPE_FORWARD_ONLY`, `CONCUR_READ_ONLY`, and `CLOSE_CURSORS_AT_COMMIT`. Other valid modes throw `SQLFeatureNotSupportedException`; invalid constants throw `SQLException`.
- Returned ResultSets, including generated keys and empty results, report the same modes. Backward navigation, non-forward fetch directions, and row updates are explicitly unsupported.
- Open ResultSets are closed when their statement or connection closes, on `commit`, and when auto-commit is re-enabled.
- After closure, ResultSet operations throw `SQLException`, except for `isClosed()` and idempotent `close()`.

**Explicitly unsupported (throw `SQLFeatureNotSupportedException`)**
- SQL quoting and identifier helpers: `enquoteLiteral`, `enquoteIdentifier`, `isSimpleIdentifier`, `enquoteNCharLiteral`

### 4.3 PreparedStatement

**Implemented groups**
- Core execute methods without SQL argument
- Generated keys from `executeUpdate` when the prepared statement is created with a generated-keys mode
- Batch execution with per-entry update counts for `addBatch`, `executeBatch`, and `executeLargeBatch`
- Broad parameter binding coverage (primitive, object, temporal, null, stream/blob/clob/nclob)
- Parameter metadata hooks and batching (`addBatch`, `clearParameters`)

**Partial groups**
- Full JDBC overload and strict semantics matrix is not complete

**Open groups**
- Remaining un-intercepted prepared-only methods

### 4.4 CallableStatement

**Implemented groups**
- OUT parameter registration (index/name variants)
- OUT/INOUT values returned by the mock server (`callableStatement.parameters`) via index-based getters
- Typed getters by index/name for supported types
- Inherits prepared/query/lifecycle/config behavior from statement pipeline

**Partial groups**
- Callable-specific full-surface completeness (name-based OUT getters return defaults, advanced types)

**Open groups**
- Remaining callable methods not currently intercepted

## 5. Maintenance Rules

- Update this file in the same change set as interceptor/handler changes whenever practical.
- Do not move a capability to `implemented` without test evidence.
- Use `deferred` only when rationale is explicit in ADR or issue tracking.
- Group by capability; list individual signatures only when they are exceptions.

## 6. Change Log

- 2026-03-21: Baseline created from current factory wiring and test surface.
- 2026-10-07: Closed the `Connection` gaps (validity/abort, wrappers, metadata, type map, LOB/array/struct factories); documented request/sharding and `createSQLXML` as unsupported. `ResultSetFactory` now coerces values to the declared SQL type. The `java.sql.Driver` service descriptor moved to `META-INF/services` and `MockDriver` self-registers, so `DriverManager` discovers it.
- 2026-11-05: Added record/replay support for generated-key result sets on `executeUpdate`; update counts and key rows are carried separately in the `MockedQuery` response.
- 2026-11-20: `DATE`/`TIME` values backed by protobuf timestamps now use UTC rather than the JVM default zone; temporal values and nulls are covered by record/replay tests.
- 2026-11-20: `BLOB` and `CLOB` columns now preserve their binary/text contents and materialize as JDBC `Blob` / `Clob` during replay, with unit and record/replay coverage.
- 2026-11-22: Empty mock responses without metadata now materialize as zero-column, zero-row `ResultSet` instances, so the default response for unmatched SQL can be consumed without a row-set construction failure.
- 2026-11-28: `Statement`, `PreparedStatement`, and `CallableStatement` wrapper methods now report their implemented proxy interfaces and unwrap to the proxy itself.
- 2026-12-04: Modern `Statement` SQL quoting and identifier helpers are explicitly unsupported across all statement-family proxies and throw `SQLFeatureNotSupportedException`.
- 2026-12-05: Statement-family result-set overloads now enforce forward-only/read-only/close-at-commit modes; returned cursors report and enforce those modes, and close at commit and lifecycle boundaries.


## 7. Result-set materialization (replay side)

`ResultSetFactory` materializes payloads with column metadata as a `CachedRowSet`; a metadata-free empty payload uses an empty `ResultSet` implementation. Both are returned behind a JDBC `ResultSet` policy proxy:
- Values are coerced to the declared `sqlType` (`TINYINT`/`SMALLINT`/`INTEGER`/`BIGINT`, `REAL`/`FLOAT`/`DOUBLE`, `NUMERIC`/`DECIMAL`, `BOOLEAN`/`BIT`, `DATE`, `TIME`, `TIMESTAMP`); `TINYINT`/`SMALLINT` are returned as `Integer` per the JDBC `getObject` mapping. `BLOB` requires a bytes wire value and is exposed as a JDBC `Blob`; `CLOB` requires a string wire value and is exposed as a JDBC `Clob`. Incompatible wire kinds raise `SQLDataException`. `TIME_WITH_TIMEZONE`/`TIMESTAMP_WITH_TIMEZONE` are rejected with `SQLFeatureNotSupportedException` because the offset is not transported; other types keep the wire kind (string, bytes, ...).
- Dates and times accept ISO text (`2026-03-17`, `10:15:30`), JDBC timestamp text (`2026-03-17 10:15:30.0`) or protobuf timestamps. A protobuf timestamp converted to SQL `DATE`/`TIME` is interpreted in UTC; SQL `TIMESTAMP` preserves the protobuf instant.
- Out-of-range, unparsable, or unrepresentable values raise `SQLDataException`; a `DATE` skipped by the JVM default time zone is rejected rather than silently normalized, whether carried as a protobuf timestamp or string. Nulls are preserved and reported through `wasNull`.
- Rows shorter than the metadata are padded with nulls; rows longer than the metadata raise `SQLException`.
- An empty payload without column metadata becomes a zero-column, zero-row `ResultSet`; rows without column metadata raise `SQLException`.
- Every materialized result reports `TYPE_FORWARD_ONLY`, `CONCUR_READ_ONLY`, and `CLOSE_CURSORS_AT_COMMIT`. The policy proxy rejects backward navigation, non-forward fetch directions, and updates so the delegate cannot expose scrollable or updatable behavior.
- Column metadata preserves name, label, type, type name, precision, scale, nullability, table/schema/catalog names, and auto-increment. For older events without the optional metadata fields, replay keeps the previous defaults: precision/scale zero, nullability unknown, names empty, and auto-increment false. Signedness is still derived from the SQL type.
- The proxy serializes JDBC `Blob` contents as protobuf bytes and `Clob` contents as protobuf strings; values larger than the supported `int`-sized LOB API range disable capture for that result set without interrupting JDBC iteration.
