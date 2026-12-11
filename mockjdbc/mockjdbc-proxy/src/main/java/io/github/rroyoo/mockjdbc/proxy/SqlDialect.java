package io.github.rroyoo.mockjdbc.proxy;

import java.util.Locale;
import java.util.Map;

enum SqlDialect {
    UNKNOWN,
    ORACLE,
    POSTGRESQL,
    MYSQL,
    MARIADB,
    SQL_SERVER,
    DB2,
    H2,
    SQLITE;

    private static final Map<String, SqlDialect> PRODUCT_NAME_MARKERS =
            Map.of(
                    "oracle", ORACLE,
                    "postgres", POSTGRESQL,
                    "mariadb", MARIADB,
                    "mysql", MYSQL,
                    "sql server", SQL_SERVER,
                    "db2", DB2,
                    "sqlite", SQLITE);

    static SqlDialect fromDatabaseProductName(String productName) {
        if (productName == null || productName.isBlank()) {
            return UNKNOWN;
        }

        var normalizedName = productName.strip().toLowerCase(Locale.ROOT);
        if (normalizedName.startsWith("h2")) {
            return H2;
        }
        return PRODUCT_NAME_MARKERS.entrySet().stream()
                .filter(entry -> normalizedName.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(UNKNOWN);
    }

    boolean requiresBindMarkerNormalization() {
        return this == ORACLE || this == POSTGRESQL;
    }
}
