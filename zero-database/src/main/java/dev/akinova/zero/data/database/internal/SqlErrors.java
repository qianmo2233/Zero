package dev.akinova.zero.data.database.internal;

import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.sql.SQLException;

/** Maps JDBC failures to stable Zero diagnostics without exposing credentials or row values. */
final class SqlErrors {

    private SqlErrors() {}

    static ZeroException failure(String operation, SQLException failure) {
        String state = failure.getSQLState();
        int vendorCode = failure.getErrorCode();
        ErrorCode code;
        if ((state != null && state.startsWith("23"))
                || vendorCode == 19
                || vendorCode == 1062
                || vendorCode == 23505) {
            code = ErrorCode.DATA_CONSTRAINT_VIOLATION;
        } else if ((state != null && state.startsWith("42"))
                || vendorCode == 1
                || vendorCode == 42) {
            code = ErrorCode.DATABASE_SCHEMA_MISMATCH;
        } else {
            code = ErrorCode.DATABASE_FAILED;
        }
        String suffix = state == null || state.isBlank() ? "" : " [SQLSTATE " + state + "]";
        return new ZeroException(
                code,
                operation + " failed" + suffix + "; check the database schema and connection",
                failure);
    }
}
