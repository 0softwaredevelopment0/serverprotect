package net.serverprotect.database.core;

import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.*;
import net.serverprotect.database.clickhouse.ClickHouseConsumerWriteBatch;
import net.serverprotect.database.clickhouse.ClickHouseDatabase;
import net.serverprotect.database.clickhouse.ClickHouseJdbcConfig;
import net.serverprotect.database.statement.UserStatement;
import net.serverprotect.patch.Patch;
import net.serverprotect.utility.ErrorReporter;

/**
 * Owns the active ClickHouse database handle and ClickHouse-specific bridge operations.
 */
public final class ClickHouseManager {

    private ClickHouseManager() {
        throw new IllegalStateException("Database class");
    }
    private static final long CLICKHOUSE_CONNECTION_ERROR_INTERVAL_NANOS = 30_000_000_000L;
    private static volatile ClickHouseDatabase clickHouseDatabase;
    private static long nextClickHouseConnectionErrorReport;

    public static synchronized void initializeClickHouse(ClickHouseJdbcConfig config, String prefix) throws SQLException {
        closeClickHouseChecked();
        boolean sharedAccess = !Config.getGlobal().DATABASE_LOCK;
        ClickHouseDatabase initialized = ClickHouseDatabase.initialize(config, prefix, Paths.get(ConfigHandler.path), sharedAccess);
        try {
            initialized.ensureCoreData(Patch.currentPluginBuildVersion().display());
            if (!sharedAccess && !LockManager.isMigrationLeaseActive()) {
                initialized.updateDatabaseLockStatus(Database.DATABASE_LOCK_ACTIVE);
            }
        }
        catch (SQLException | RuntimeException exception) {
            try {
                initialized.close();
            }
            catch (SQLException closeException) {
                exception.addSuppressed(closeException);
            }
            throw exception;
        }
        clickHouseDatabase = initialized;
        ConfigHandler.databaseTables.clear();
        ConfigHandler.databaseTables.addAll(DatabaseSchema.DATABASE_TABLES);
    }

    public static boolean isClickHouseLockLost() {
        ClickHouseDatabase database = clickHouseDatabase;
        return ConfigHandler.databaseType != null
                && ConfigHandler.databaseType.isClickHouse()
                && database != null
                && database.hasLostWriteOwnership();
    }

    public static boolean hasActiveClickHouseLock() {
        ClickHouseDatabase database = clickHouseDatabase;
        return ConfigHandler.databaseType != null
                && ConfigHandler.databaseType.isClickHouse()
                && database != null
                && database.ownsDatabaseLock();
    }

    public static ClickHouseDatabase getActiveClickHouseDatabase() throws SQLException {
        return requireClickHouseDatabase();
    }

    public static synchronized ClickHouseDatabase detachClickHouseDatabase() throws SQLException {
        ClickHouseDatabase database = clickHouseDatabase;
        if (database == null) {
            throw new SQLException("ClickHouse is not initialized");
        }
        clickHouseDatabase = null;
        return database;
    }

    public static synchronized void installClickHouseDatabase(ClickHouseDatabase database) throws SQLException {
        if (database == null) {
            throw new IllegalArgumentException("ClickHouse database cannot be null");
        }
        if (clickHouseDatabase != database) {
            closeClickHouseChecked();
            clickHouseDatabase = database;
        }
        ConfigHandler.databaseTables.clear();
        ConfigHandler.databaseTables.addAll(DatabaseSchema.DATABASE_TABLES);
    }

    public static boolean hasIncompleteMigrationMarker() throws SQLException {
        try (Connection connection = ConnectionManager.openRegisteredConnection(true, false, false)) {
            if (connection == null) {
                throw new SQLException("Unable to open the database to inspect its migration marker");
            }
            String sql = "SELECT 1 FROM " + ConfigHandler.prefix + "database_lock WHERE rowid=1 AND status=" + Database.DATABASE_LOCK_MIGRATION_INCOMPLETE + " LIMIT 1";
            try (Statement statement = connection.createStatement(); ResultSet resultSet = statement.executeQuery(sql)) {
                return resultSet.next();
            }
        }
        catch (SQLException exception) {
            throw exception;
        }
        catch (Exception exception) {
            throw new SQLException("Unable to inspect the ServerProtect database migration marker", exception);
        }
    }

    public static ConsumerWriteBatch openConsumerWriteBatch(Connection connection) throws SQLException {
        if (ConfigHandler.databaseType.isClickHouse()) {
            return new ClickHouseConsumerWriteBatch(requireClickHouseDatabase(), ConfigHandler.prefix);
        }
        return new RelationalConsumerWriteBatch(connection, ConfigHandler.databaseType, LockManager.activeLock());
    }

    public static void publishClickHouseIdentifiers(ConsumerWriteBatch.ReferenceKind kind, Map<Integer, String> identifiers) throws SQLException {
        requireClickHouseDatabase().publishIdentifiers(kind, identifiers);
    }

    public static int nextClickHouseIdentifierId(ConsumerWriteBatch.ReferenceKind kind, String value, int currentMaximum) throws SQLException {
        return requireClickHouseDatabase().nextIdentifierId(kind, value, currentMaximum);
    }

    public static String findClickHouseIdentifierValue(ConsumerWriteBatch.ReferenceKind kind, int id) throws SQLException {
        return requireClickHouseDatabase().findIdentifierValue(kind, id);
    }

    public static int findClickHouseIdentifierId(ConsumerWriteBatch.ReferenceKind kind, String value) throws SQLException {
        return requireClickHouseDatabase().findIdentifierId(kind, value);
    }

    public static void recordDatabaseVersion(Statement statement, String version) throws SQLException {
        if (ConfigHandler.databaseType.isClickHouse()) {
            requireClickHouseDatabase().updateCoreVersion(version);
            return;
        }
        int timestamp = (int) (System.currentTimeMillis() / 1000L);
        LockManager.runSchemaChange(statement.getConnection(), connection -> {
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO " + ConfigHandler.prefix + "version (time,version) VALUES (?,?)")) {
                insert.setInt(1, timestamp);
                insert.setString(2, version);
                insert.executeUpdate();
            }
        });
    }

    public static long purgeClickHouse(long startTime, long endTime, int worldId, List<Integer> blockTypes, boolean optimize) throws SQLException {
        if (!Config.getGlobal().DATABASE_LOCK) {
            throw new SQLException("ClickHouse purge requires database-lock to be enabled and every other ServerProtect installation sharing the database and prefix to be stopped");
        }
        return requireClickHouseDatabase().purgeExclusive(startTime, endTime, worldId, blockTypes, optimize);
    }

    public static void cancelClickHousePurge() {
        ClickHouseDatabase database = clickHouseDatabase;
        if (database != null) {
            database.cancelPurge();
        }
    }

    private static synchronized boolean shouldReportClickHouseConnectionError() {
        long now = System.nanoTime();
        if (now < nextClickHouseConnectionErrorReport) {
            return false;
        }
        nextClickHouseConnectionErrorReport = now + CLICKHOUSE_CONNECTION_ERROR_INTERVAL_NANOS;
        return true;
    }

    public static ClickHouseDatabase requireClickHouseDatabase() throws SQLException {
        ClickHouseDatabase database = clickHouseDatabase;
        if (database == null) {
            throw new SQLException("ClickHouse is not initialized");
        }
        return database;
    }

    public static void closeClickHouse() {
        try {
            closeClickHouseChecked();
        }
        catch (SQLException exception) {
            ErrorReporter.report(exception);
        }
    }

    private static synchronized void closeClickHouseChecked() throws SQLException {
        ClickHouseDatabase database = clickHouseDatabase;
        clickHouseDatabase = null;
        UserStatement.clearClickHouseCaches();
        ConnectionManager.clearMappingCache();
        if (database != null) {
            database.close();
        }
    }

    public static boolean hasDatabase() {
        return clickHouseDatabase != null;
    }

    public static boolean shouldReportConnectionError() {
        return shouldReportClickHouseConnectionError();
    }
}