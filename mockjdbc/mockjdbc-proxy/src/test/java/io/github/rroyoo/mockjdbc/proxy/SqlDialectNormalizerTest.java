package io.github.rroyoo.mockjdbc.proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.rroyoo.mockjdbc.mock.SqlNormalizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class SqlDialectNormalizerTest {

    @Test
    @DisplayName(
            "Given Oracle SQL, normalizer converts Oracle bind markers but leaves dollar syntax")
    void shouldNormalizeOracleBindMarkersOnly() {
        var sql =
                "SELECT * FROM orders WHERE id = :1 AND name = :customer "
                        + "AND note = 'it''s :2' AND value = $2 AND expr = column::type "
                        + "/* :3 */ -- :4\n";

        assertEquals(
                "SELECT * FROM orders WHERE id = ? AND name = ? "
                        + "AND note = 'it''s :2' AND value = $2 AND expr = column::type "
                        + "/* :3 */ -- :4\n",
                SqlDialectNormalizer.normalizeBindMarkers(sql, SqlDialect.ORACLE));
    }

    @Test
    @DisplayName(
            "Given PostgreSQL SQL, normalizer converts positional markers outside literals and comments")
    void shouldNormalizePostgresqlBindMarkersOnly() {
        var sql =
                "SELECT * FROM orders WHERE id = $1 AND note = '$2' "
                        + "AND code = price$3 AND content = $$ $4 $$ -- $5\n"
                        + "AND category::text = :category";

        assertEquals(
                "SELECT * FROM orders WHERE id = ? AND note = '$2' "
                        + "AND code = price$3 AND content = $$ $4 $$ -- $5\n"
                        + "AND category::text = :category",
                SqlDialectNormalizer.normalizeBindMarkers(sql, SqlDialect.POSTGRESQL));
    }

    @Test
    @DisplayName("Given an unknown dialect, normalizers leave vendor bind markers unchanged")
    void shouldNotNormalizeVendorBindMarkersWithoutDialect() {
        var sql = "SELECT :1, $1";

        assertEquals(sql, SqlDialectNormalizer.normalizeBindMarkers(sql, SqlDialect.UNKNOWN));
        assertEquals("select :1, $1", SqlNormalizer.normalize(sql));
    }

    @ParameterizedTest(name = "Given database product {0}, detect dialect {1}")
    @CsvSource({
        "Oracle Database 23c, ORACLE",
        "PostgreSQL 16, POSTGRESQL",
        "MySQL, MYSQL",
        "MariaDB, MARIADB",
        "Microsoft SQL Server, SQL_SERVER",
        "DB2/LINUXX8664, DB2",
        "H2, H2",
        "SQLite, SQLITE",
        "Unknown Database, UNKNOWN"
    })
    @DisplayName("Given common JDBC database product names, detect the matching dialect")
    void shouldDetectCommonDialectsFromDatabaseProductName(
            String productName, SqlDialect expectedDialect) {
        assertEquals(expectedDialect, SqlDialect.fromDatabaseProductName(productName));
    }

    @Test
    @DisplayName("Given missing database product metadata, detect an unknown dialect")
    void shouldTreatMissingProductNameAsUnknown() {
        assertEquals(SqlDialect.UNKNOWN, SqlDialect.fromDatabaseProductName(null));
        assertEquals(SqlDialect.UNKNOWN, SqlDialect.fromDatabaseProductName("  "));
    }

    @ParameterizedTest(name = "Given dialect {0}, leave JDBC question-mark SQL unchanged")
    @EnumSource(
            value = SqlDialect.class,
            names = {"MYSQL", "MARIADB", "SQL_SERVER", "DB2", "H2", "SQLITE"})
    @DisplayName("Given a question-mark JDBC dialect, leave SQL unchanged")
    void shouldLeaveQuestionMarkDialectsUnchanged(SqlDialect dialect) {
        var sql = "SELECT '$1 :name' FROM orders WHERE id = ? /* $2 :2 */ -- $3 :3\n";

        assertEquals(sql, SqlDialectNormalizer.normalizeBindMarkers(sql, dialect));
    }
}
