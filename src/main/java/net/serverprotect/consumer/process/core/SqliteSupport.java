package net.serverprotect.consumer.process.core;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.Database;
import net.serverprotect.database.RelationalDatabaseLock;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.Throwables;

public class SqliteSupport {

    private static final int SQLITE_ERROR_BUSY = 5;
    private static final int SQLITE_ERROR_LOCKED = 6;
    private static final Object SQLITE_CHECKPOINT_LOCK = new Object();
    private static volatile long lastSqliteCheckpointNanos = 0L;
    private static volatile boolean sqliteCheckpointTimerInitialized = false;

    public static void resetSqliteCheckpointTimer() {
        synchronized (SQLITE_CHECKPOINT_LOCK) {
            sqliteCheckpointTimerInitialized = false;
            lastSqliteCheckpointNanos = 0L;
        }
    }

    public static void maybeCheckpointSqliteWal(Statement statement, boolean lastRun) {
        maybeCheckpointSqliteWal(statement, lastRun, System.nanoTime());
    }

    public static void maybeCheckpointSqliteWal(Statement statement, boolean lastRun, long nowNanos) {
        if (lastRun || statement == null || ConfigHandler.databaseType == null || !ConfigHandler.databaseType.isSQLite()) {
            return;
        }
        Config global = Config.getGlobal();
        if (global == null || global.DISABLE_WAL) {
            return;
        }
        int intervalSeconds = ConfigHandler.sqliteCheckpointIntervalSeconds;
        if (intervalSeconds <= 0) {
            return;
        }
        long intervalNanos = TimeUnit.SECONDS.toNanos(intervalSeconds);
        synchronized (SQLITE_CHECKPOINT_LOCK) {
            if (sqliteCheckpointTimerInitialized && (nowNanos - lastSqliteCheckpointNanos) < intervalNanos) {
                return;
            }
            lastSqliteCheckpointNanos = nowNanos;
            sqliteCheckpointTimerInitialized = true;
        }

        int previousBusyTimeout = 0;
        boolean busyTimeoutZeroed = false;
        Connection connection = null;
        RelationalDatabaseLock.LeaseScope leaseScope = null;
        try {
            leaseScope = Database.beginInProcessLeaseWork();
            connection = statement.getConnection();
            try (ResultSet resultSet = statement.executeQuery("PRAGMA busy_timeout")) {
                if (resultSet != null && resultSet.next()) {
                    previousBusyTimeout = Math.max(0, resultSet.getInt(1));
                }
            }
            if (previousBusyTimeout > 0) {
                statement.executeUpdate("PRAGMA busy_timeout = 0");
                busyTimeoutZeroed = true;
            }
            Database.performCheckpoint(statement, ConfigHandler.databaseType);
        }
        catch (SQLException e) {
            if (!isSqliteBusy(e)) {
                ErrorReporter.report(e);
            }
        }
        finally {
            try {
                if (busyTimeoutZeroed) {
                    try {
                        statement.executeUpdate("PRAGMA busy_timeout = " + previousBusyTimeout);
                    }
                    catch (SQLException restoreException) {
                        if (!isSqliteBusy(restoreException)) {
                            ErrorReporter.report(restoreException);
                        }
                    }
                }
            }
            finally {
                if (leaseScope != null) {
                    leaseScope.close(connection);
                }
            }
        }
    }

    public static boolean isSqliteBusy(Throwable failure) {
        return Throwables.anyMatch(failure, SqliteSupport::isSqliteBusyException);
    }

    public static boolean isSqliteBusyException(Throwable failure) {
        if (!(failure instanceof SQLException)) {
            return false;
        }
        SQLException sqlException = (SQLException) failure;
        int primaryCode = sqlException.getErrorCode() & 0xff;
        if (primaryCode == SQLITE_ERROR_BUSY || primaryCode == SQLITE_ERROR_LOCKED) {
            return true;
        }
        String message = sqlException.getMessage();
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("sqlite_busy") || lower.contains("sqlite_locked")
                || lower.contains("database is locked") || lower.contains("database is busy");
    }

}
