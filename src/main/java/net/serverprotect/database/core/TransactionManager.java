package net.serverprotect.database.core;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicReference;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.ConsumerBatch;
import net.serverprotect.consumer.process.Process;
import net.serverprotect.database.Database;
import net.serverprotect.database.DatabaseType;

/**
 * JDBC transaction lifecycle for relational database backends.
 */
public final class TransactionManager {

    private TransactionManager() {
        throw new IllegalStateException("Database class");
    }
    private static final ThreadLocal<Boolean> TRANSACTION_ROLLBACK_ONLY = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Boolean> TRANSACTION_ROLLBACK_ACKNOWLEDGED = ThreadLocal.withInitial(() -> false);

    @Deprecated
    public static void beginTransaction(Statement statement, boolean isMySQL) throws SQLException {
        beginTransaction(statement, isMySQL ? DatabaseType.MYSQL : DatabaseType.SQLITE);
    }

    public static void beginTransaction(Statement statement, DatabaseType databaseType) throws SQLException {
        rejectClickHouseTransaction(databaseType);
        Consumer.transacting = true;
        TRANSACTION_ROLLBACK_ONLY.set(false);
        TRANSACTION_ROLLBACK_ACKNOWLEDGED.set(false);
        boolean started = false;
        try {
            if (databaseType.isDuckDB()) {
                statement.getConnection().setAutoCommit(false);
                try (ResultSet ignored = statement.executeQuery("SELECT 1")) {
                    // DuckDB starts JDBC transactions lazily.
                }
            }
            else if (databaseType.isMySQL()) {
                statement.executeUpdate("START TRANSACTION");
            }
            else {
                statement.executeUpdate("BEGIN TRANSACTION");
            }
            started = true;
        }
        finally {
            if (!started) {
                clearTransactionState();
            }
        }
    }

    @Deprecated
    public static void commitTransaction(Statement statement, boolean isMySQL) throws Database.TransactionCommitException {
        commitTransaction(statement, isMySQL ? DatabaseType.MYSQL : DatabaseType.SQLITE);
    }

    public static void commitTransaction(Statement statement, DatabaseType databaseType) throws Database.TransactionCommitException {
        boolean rollbackOnly = isTransactionRollbackOnly();
        Exception failure = null;
        try {
            if (commitTransactionChecked(statement, databaseType)) {
                return;
            }
        }
        catch (SQLException | InterruptedException exception) {
            failure = exception;
        }
        try {
            if (!rollbackOnly && !databaseType.isClickHouse()) {
                rollbackTransaction(statement, databaseType);
            }
        }
        finally {
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
        throw new Database.TransactionCommitException(failure);
    }

    @Deprecated
    public static boolean commitTransactionChecked(Statement statement, boolean isMySQL) throws SQLException, InterruptedException {
        return commitTransactionChecked(statement, isMySQL ? DatabaseType.MYSQL : DatabaseType.SQLITE);
    }

    public static boolean commitTransactionChecked(Statement statement, DatabaseType databaseType) throws SQLException, InterruptedException {
        return commitTransactionChecked(statement, databaseType, null);
    }

    public static boolean commitTransactionChecked(Statement statement, DatabaseType databaseType, Runnable onCommitAttempt) throws SQLException, InterruptedException {
        return commitTransactionChecked(statement, databaseType, onCommitAttempt, null);
    }

    public static boolean commitTransactionChecked(Statement statement, DatabaseType databaseType, Runnable onCommitAttempt, AtomicReference<Exception> failureOut) throws SQLException, InterruptedException {
        rejectClickHouseTransaction(databaseType);
        if (failureOut != null) {
            failureOut.set(null);
        }
        if (TRANSACTION_ROLLBACK_ONLY.get()) {
            boolean acknowledged = databaseType.isDuckDB() && TRANSACTION_ROLLBACK_ACKNOWLEDGED.get();
            boolean rolledBack = rollbackTransaction(statement, databaseType);
            return acknowledged && rolledBack;
        }

        int attempt = 0;

        try {
            while (true) {
                try {
                    if (databaseType.isDuckDB()) {
                        Connection connection = statement.getConnection();
                        if (onCommitAttempt != null) {
                            onCommitAttempt.run();
                        }
                        connection.commit();
                        try {
                            connection.setAutoCommit(true);
                        }
                        catch (Exception cleanupException) {
                            DatabaseFailures.reportDatabaseFailure(cleanupException);
                            try {
                                connection.close();
                            }
                            catch (Exception closeException) {
                                DatabaseFailures.reportDatabaseFailure(closeException);
                            }
                        }
                    }
                    else {
                        if (onCommitAttempt != null) {
                            onCommitAttempt.run();
                        }
                        statement.executeUpdate(databaseType.isMySQL() ? "COMMIT" : "COMMIT TRANSACTION");
                    }
                    return true;
                }
                catch (Exception e) {
                    if (databaseType != null && databaseType.isSQLite() && Process.isSqliteBusy(e)) {
                        attempt++;
                        if (attempt < ConsumerBatch.SQLITE_BUSY_MAX_ATTEMPTS
                                && !Consumer.isShutdownDrainStopped()
                                && !Thread.currentThread().isInterrupted()) {
                            long sleepMillis = ConsumerBatch.computeBusyBackoffMillis(attempt, 0L, 0L);
                            if (sleepMillis > 0L) {
                                try {
                                    Thread.sleep(sleepMillis);
                                }
                                catch (InterruptedException ie) {
                                    if (ie.getCause() == null) {
                                        ie.initCause(e);
                                    }
                                    else {
                                        ie.addSuppressed(e);
                                    }
                                    throw ie;
                                }
                            }
                            continue;
                        }
                    }
                    if (failureOut != null) {
                        failureOut.set(e);
                    }
                    DatabaseFailures.reportDatabaseFailure(e);
                    return false;
                }
            }
        }
        finally {
            clearTransactionState();
        }
    }

    @Deprecated
    public static boolean rollbackTransaction(Statement statement, boolean isMySQL) {
        return rollbackTransaction(statement, isMySQL ? DatabaseType.MYSQL : DatabaseType.SQLITE);
    }

    public static boolean rollbackTransaction(Statement statement, DatabaseType databaseType) {
        if (databaseType.isClickHouse()) {
            throw new UnsupportedOperationException("ClickHouse writes use immutable consumer batches, not JDBC transactions");
        }
        boolean rolledBack = false;
        try {
            if (databaseType.isDuckDB()) {
                Connection connection = statement.getConnection();
                connection.rollback();
                rolledBack = true;
                try {
                    connection.setAutoCommit(true);
                }
                catch (Exception cleanupException) {
                    DatabaseFailures.reportDatabaseFailure(cleanupException);
                    try {
                        connection.close();
                    }
                    catch (Exception closeException) {
                        DatabaseFailures.reportDatabaseFailure(closeException);
                    }
                }
            }
            else {
                statement.executeUpdate(databaseType.isMySQL() ? "ROLLBACK" : "ROLLBACK TRANSACTION");
                rolledBack = true;
            }
        }
        catch (Exception e) {
            DatabaseFailures.reportDatabaseFailure(e);
        }
        finally {
            clearTransactionState();
        }
        return rolledBack;
    }

    private static void clearTransactionState() {
        Consumer.transacting = false;
        Consumer.interrupt = false;
        TRANSACTION_ROLLBACK_ONLY.remove();
        TRANSACTION_ROLLBACK_ACKNOWLEDGED.remove();
    }

    public static void acknowledgeRollbackOnlyTransaction() {
        if (TRANSACTION_ROLLBACK_ONLY.get()) {
            TRANSACTION_ROLLBACK_ACKNOWLEDGED.set(true);
        }
    }

    public static boolean isTransactionRollbackOnly() {
        return TRANSACTION_ROLLBACK_ONLY.get();
    }

    public static boolean isRollbackOnlyTransactionAcknowledged() {
        return TRANSACTION_ROLLBACK_ONLY.get() && TRANSACTION_ROLLBACK_ACKNOWLEDGED.get();
    }

    public static void executeSavepoint(Statement statement, String name, Database.SavepointOperation operation) throws Exception {
        rejectClickHouseTransaction(ConfigHandler.databaseType);
        if (ConfigHandler.databaseType.isDuckDB()) {
            try {
                operation.execute();
            }
            catch (Exception e) {
                TRANSACTION_ROLLBACK_ONLY.set(true);
                throw e;
            }
            return;
        }

        statement.execute("SAVEPOINT " + name);
        try {
            operation.execute();
            statement.execute("RELEASE SAVEPOINT " + name);
        }
        catch (Exception e) {
            try {
                statement.execute("ROLLBACK TO SAVEPOINT " + name);
            }
            catch (Exception rollbackException) {
                TRANSACTION_ROLLBACK_ONLY.set(true);
                e.addSuppressed(rollbackException);
            }
            try {
                statement.execute("RELEASE SAVEPOINT " + name);
            }
            catch (Exception releaseException) {
                TRANSACTION_ROLLBACK_ONLY.set(true);
                e.addSuppressed(releaseException);
            }
            throw e;
        }
    }

    @Deprecated
    public static void performCheckpoint(Statement statement, boolean isMySQL) throws SQLException {
        performCheckpoint(statement, isMySQL ? DatabaseType.MYSQL : DatabaseType.SQLITE);
    }

    public static void performCheckpoint(Statement statement, DatabaseType databaseType) throws SQLException {
        if (databaseType.isSQLite()) {
            statement.executeUpdate("PRAGMA wal_checkpoint(TRUNCATE)");
        }
    }

    private static void rejectClickHouseTransaction(DatabaseType databaseType) throws SQLException {
        if (databaseType.isClickHouse()) {
            throw new SQLException("ClickHouse writes use immutable consumer batches, not JDBC transactions");
        }
    }
}
