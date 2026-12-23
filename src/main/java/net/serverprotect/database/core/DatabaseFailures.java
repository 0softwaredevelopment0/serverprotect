package net.serverprotect.database.core;

import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.Locale;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.process.Process;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.Throwables;

/**
 * Database failure reporting and write-failure classification.
 */
public final class DatabaseFailures {

    private DatabaseFailures() {
        throw new IllegalStateException("Database class");
    }
    public static void handleWriteFailure(Exception exception) {
        boolean columnar = ConfigHandler.databaseType != null && ConfigHandler.databaseType.isColumnar();
        if (columnar || Process.isConsumerWriteFailurePropagationActive()) {
            if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isDuckDB()) {
                DuckDBRecovery.request(exception);
            }
            if (exception instanceof DatabaseWriteException) {
                throw (DatabaseWriteException) exception;
            }
            throw new DatabaseWriteException(exception);
        }
        ErrorReporter.report(exception);
    }

    public static void reportDatabaseFailure(Throwable failure) {
        if (!DuckDBRecovery.request(failure)) {
            ErrorReporter.report(failure);
        }
    }

    public static boolean isUniqueConstraintViolation(Throwable failure) {
        return Throwables.anyMatch(failure, current -> {
            if (current instanceof SQLIntegrityConstraintViolationException) {
                return true;
            }
            if (!(current instanceof SQLException)) {
                return false;
            }
            SQLException sqlException = (SQLException) current;
            String sqlState = sqlException.getSQLState();
            if (sqlState != null && sqlState.startsWith("23")) {
                return true;
            }
            int errorCode = sqlException.getErrorCode();
            if (errorCode == 1062 || errorCode == 1586) {
                return true;
            }
            String message = sqlException.getMessage();
            String lower = message == null ? "" : message.toLowerCase(Locale.ROOT);
            if ((errorCode == 19 || errorCode == 2067) && (lower.contains("unique") || lower.contains("constraint"))) {
                return true;
            }
            return lower.contains("violates unique constraint")
                    || lower.contains("unique constraint failed")
                    || lower.contains("duplicate key")
                    || lower.contains("duplicate entry");
        });
    }

    private static final class DatabaseWriteException extends IllegalStateException {

        private static final long serialVersionUID = 1L;

        private DatabaseWriteException(Exception cause) {
            super("Unable to map or bind database write data", cause);
        }
    }
}
