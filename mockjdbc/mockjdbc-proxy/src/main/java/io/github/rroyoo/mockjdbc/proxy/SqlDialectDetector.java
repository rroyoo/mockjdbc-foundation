package io.github.rroyoo.mockjdbc.proxy;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

final class SqlDialectDetector {

    private static final Logger LOGGER = Logger.getLogger(SqlDialectDetector.class.getName());

    private SqlDialectDetector() {}

    static SqlDialect detect(Connection connection) {
        try {
            var metaData = connection.getMetaData();
            return metaData == null
                    ? SqlDialect.UNKNOWN
                    : SqlDialect.fromDatabaseProductName(metaData.getDatabaseProductName());
        } catch (SQLException failure) {
            LOGGER.log(
                    Level.WARNING,
                    "Unable to detect database dialect; dialect-specific bind markers will be preserved",
                    failure);
            return SqlDialect.UNKNOWN;
        }
    }
}
