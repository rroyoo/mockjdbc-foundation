package io.github.rroyoo.mockjdbc.mock.statement;

import java.sql.SQLFeatureNotSupportedException;

final class StatementConvenienceHandler {

    String enquoteLiteral(String value) throws SQLFeatureNotSupportedException {
        throw unsupported("enquoteLiteral");
    }

    String enquoteIdentifier(String identifier, boolean alwaysQuote)
            throws SQLFeatureNotSupportedException {
        throw unsupported("enquoteIdentifier");
    }

    boolean isSimpleIdentifier(String identifier) throws SQLFeatureNotSupportedException {
        throw unsupported("isSimpleIdentifier");
    }

    String enquoteNCharLiteral(String value) throws SQLFeatureNotSupportedException {
        throw unsupported("enquoteNCharLiteral");
    }

    private static SQLFeatureNotSupportedException unsupported(String methodName) {
        return new SQLFeatureNotSupportedException(methodName + " is not supported");
    }
}
