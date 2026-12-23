package net.serverprotect.database.core;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Objects;
import java.sql.SQLException;
import java.util.Properties;
import java.util.function.BooleanSupplier;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.database.Database;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.database.DuckDBDatabase;
import net.serverprotect.database.RelationalDatabaseLock;
import net.serverprotect.database.clickhouse.ClickHouseDatabase;
import net.serverprotect.utility.Throwables;

/**
 * Holds the active relational database lock lease and thread-bound lock connections.
 */
public final class LockManager {

    private LockManager() {
        throw new IllegalStateException("Database class");
    }
    private static final ThreadLocal<Connection> BOUND_LOCK_CONNECTION = new ThreadLocal<>();
    private static volatile RelationalDatabaseLock activeRelationalLock;
    private static volatile boolean migrationLeaseActive;

    public static Connection openRelationalLockConnection() throws SQLException {
        if (ConfigHandler.databaseType == null || ConfigHandler.databaseType.isClickHouse()) {
            return null;
        }
        if (ConfigHandler.databaseType.isMySQL()) {
            Properties properties = ConfigHandler.mysqlConnectionProperties();
            if (ConfigHandler.username != null) {
                properties.setProperty("user", ConfigHandler.username);
            }
            if (ConfigHandler.password != null) {
                properties.setProperty("password", ConfigHandler.password);
            }
            properties.setProperty("connectTimeout", "5000");
            properties.setProperty("socketTimeout", "5000");
            properties.setProperty("sessionVariables", "innodb_lock_wait_timeout=4,lock_wait_timeout=4");
            return DriverManager.getConnection(ConfigHandler.mysqlJdbcUrl(), properties);
        }
        if (ConfigHandler.databaseType.isDuckDB()) {
            try {
                return DuckDBDatabase.getConnection();
            }
            catch (SQLException exception) {
                throw exception;
            }
            catch (Exception exception) {
                throw new SQLException("Unable to open DuckDB database lock connection", exception);
            }
        }
        Properties properties = new Properties();
        properties.setProperty("busy_timeout", "5000");
        return DriverManager.getConnection("jdbc:sqlite:" + ConfigHandler.path + ConfigHandler.sqlite, properties);
    }

    public static Database.LockClaimOutcome claimRelationalDatabaseLock(boolean enabled, Long retainedTime, boolean wait) throws SQLException {
        if (ConfigHandler.databaseType == null || ConfigHandler.databaseType.isClickHouse()) {
            return null;
        }
        releaseRelationalLock(retainedTime == null);

        int configuredPoolSize = Math.max(1, ConfigHandler.maximumPoolSize);
        boolean mysql = ConfigHandler.databaseType.isMySQL();
        boolean usePoolForClaim = mysql && (!enabled || configuredPoolSize <= 1) && ConfigHandler.hikariDataSource != null;
        RelationalDatabaseLock.ConnectionFactory factory = usePoolForClaim
                ? () -> ConfigHandler.hikariDataSource.getConnection()
                : LockManager::openRelationalLockConnection;
        boolean pooledConnection = usePoolForClaim && enabled;
        BooleanSupplier connectionBusyCheck = pooledConnection ? ConnectionManager::hasActiveConnectionsForLock : null;
        BooleanSupplier sqliteBusyDeferral = ConfigHandler.databaseType.isSQLite()
                ? () -> {
                    Config global = Config.getGlobal();
                    return global != null && global.DISABLE_WAL && ConnectionManager.hasActiveConnectionsForLock();
                }
                : null;

        RelationalDatabaseLock lock = RelationalDatabaseLock.claim(
                factory, ConfigHandler.prefix, enabled, retainedTime, wait, Consumer::haltPersistence,
                pooledConnection, connectionBusyCheck, sqliteBusyDeferral);
        if (!enabled) {
            return Database.LockClaimOutcome.DISABLED;
        }
        if (lock == null) {
            return null;
        }
        activeRelationalLock = lock;
        return Database.LockClaimOutcome.CLAIMED;
    }

    public static RelationalDatabaseLock.LeaseScope beginInProcessLeaseWork() {
        RelationalDatabaseLock lock = activeRelationalLock;
        if (lock == null || (!lock.isPooledConnection()
                && (ConfigHandler.databaseType == null || !ConfigHandler.databaseType.isSQLite()))) {
            return null;
        }
        return lock.beginInProcessWork();
    }

    public static void renewRelationalLockOnConnection(Connection connection) {
        RelationalDatabaseLock lock = activeRelationalLock;
        if (lock == null) {
            return;
        }
        if (lock.isPooledConnection() || (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isSQLite())) {
            lock.renewOnConnection(connection);
        }
    }

    public static boolean hasActiveRelationalLock() {
        return activeRelationalLock != null;
    }

    public static boolean isRelationalLockLost() {
        RelationalDatabaseLock lock = activeRelationalLock;
        return Config.getGlobal().DATABASE_LOCK && lock != null && !lock.isOwned();
    }

    public static void revalidateRelationalDatabaseLock() {
        RelationalDatabaseLock lock = activeRelationalLock;
        if (lock != null) {
            Connection bound = BOUND_LOCK_CONNECTION.get();
            if (bound != null) {
                lock.renewOnConnection(bound);
            }
            else {
                lock.revalidate();
            }
        }
    }

    public static void runSchemaChange(Connection connection, Database.SchemaChangeAction work) throws SQLException {
        Objects.requireNonNull(work, "work");
        runSchemaChange(connection, target -> {
            work.execute(target);
            return null;
        });
    }

    public static <T> T runSchemaChange(Connection connection, RelationalDatabaseLock.SchemaChangeWork<T> work) throws SQLException {
        Objects.requireNonNull(work, "work");
        RelationalDatabaseLock lock = activeRelationalLock;
        if (lock != null && DatabaseStatements.resolveDatabaseType(connection).isSQLite()) {
            return lock.runSqliteSchemaChange(connection, work);
        }
        return work.execute(connection);
    }

    public static void suspendRelationalLock() {
        releaseRelationalLock(false);
    }

    public static void setMigrationLeaseActive(boolean active) {
        migrationLeaseActive = active;
    }

    public static boolean isMigrationLeaseActive() {
        return migrationLeaseActive;
    }

    public static boolean isLockOwnershipFailure(Throwable failure) {
        return Throwables.anyMatch(failure, RelationalDatabaseLock.DatabaseLockOwnershipException.class)
                || ClickHouseDatabase.isOwnershipFailure(failure);
    }

    public static void releaseRelationalLock(boolean releaseOwnership) {
        RelationalDatabaseLock lock = activeRelationalLock;
        activeRelationalLock = null;
        if (lock != null) {
            try {
                lock.close(releaseOwnership);
            }
            catch (Exception e) {
                DatabaseFailures.reportDatabaseFailure(e);
            }
        }
    }

    public static Connection swapBoundLockConnection(Connection connection) {
        Connection previous = BOUND_LOCK_CONNECTION.get();
        BOUND_LOCK_CONNECTION.set(connection);
        return previous;
    }

    public static void restoreBoundLockConnection(Connection previous) {
        if (previous == null) {
            BOUND_LOCK_CONNECTION.remove();
        }
        else {
            BOUND_LOCK_CONNECTION.set(previous);
        }
    }

    public static Connection getBoundLockConnection() {
        return BOUND_LOCK_CONNECTION.get();
    }

    public static RelationalDatabaseLock activeLock() {
        return activeRelationalLock;
    }
}