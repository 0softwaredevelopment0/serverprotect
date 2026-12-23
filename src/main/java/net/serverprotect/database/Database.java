package net.serverprotect.database;

import java.io.File;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.ConsumerBatch;
import net.serverprotect.consumer.Queue;
import net.serverprotect.database.clickhouse.ClickHouseDatabase;
import net.serverprotect.database.clickhouse.ClickHouseJdbcConfig;
import net.serverprotect.database.core.ClickHouseManager;
import net.serverprotect.database.core.ConnectionManager;
import net.serverprotect.database.core.DatabaseBlockData;
import net.serverprotect.database.core.DatabaseFailures;
import net.serverprotect.database.core.DatabaseSchema;
import net.serverprotect.database.core.DatabaseStatements;
import net.serverprotect.database.core.LockManager;
import net.serverprotect.database.core.TransactionManager;
import net.serverprotect.listener.player.InventoryChangeListener;
import net.serverprotect.model.BlockGroup;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.ItemUtils;

/**
 * Public facade for database access. Transaction, connection, lock, ClickHouse, schema and statement logic lives in
 * {@code net.serverprotect.database.core}.
 */
public class Database extends Queue {

    public static final int SIGN = 0;
    public static final int BLOCK = 1;
    public static final int SKULL = 2;
    public static final int CONTAINER = 3;
    public static final int WORLD = 4;
    public static final int CHAT = 5;
    public static final int COMMAND = 6;
    public static final int SESSION = 7;
    public static final int ENTITY = 8;
    public static final int MATERIAL = 9;
    public static final int ART = 10;
    public static final int ENTITY_MAP = 11;
    public static final int BLOCKDATA = 12;
    public static final int ITEM = 13;
    public static final int ENTITY_CONTAINER = 15;
    public static final int ENTITY_INTERACTION = 16;

    public static final int DATABASE_LOCK_INACTIVE = 0;
    public static final int DATABASE_LOCK_ACTIVE = 1;
    public static final int DATABASE_LOCK_MIGRATION_INCOMPLETE = 2;
    public static final int DUCKDB_BLOCK_SIZE = 128 * 1024;
    public static final String DUCKDB_WAL_AUTOCHECKPOINT = "64MiB";
    static final List<String> DATABASE_TABLES = DatabaseSchema.DATABASE_TABLES;

    public enum LockClaimOutcome {
        CLAIMED,
        DISABLED
    }

    @Deprecated
    public static void beginTransaction(Statement statement, boolean isMySQL) throws SQLException {
        TransactionManager.beginTransaction(statement, isMySQL);
    }

    public static void beginTransaction(Statement statement, DatabaseType databaseType) throws SQLException {
        TransactionManager.beginTransaction(statement, databaseType);
    }

    @Deprecated
    public static void commitTransaction(Statement statement, boolean isMySQL) throws TransactionCommitException {
        TransactionManager.commitTransaction(statement, isMySQL);
    }

    public static void commitTransaction(Statement statement, DatabaseType databaseType) throws TransactionCommitException {
        TransactionManager.commitTransaction(statement, databaseType);
    }

    @Deprecated
    public static boolean commitTransactionChecked(Statement statement, boolean isMySQL) throws SQLException, InterruptedException {
        return TransactionManager.commitTransactionChecked(statement, isMySQL);
    }

    public static boolean commitTransactionChecked(Statement statement, DatabaseType databaseType) throws SQLException, InterruptedException {
        return TransactionManager.commitTransactionChecked(statement, databaseType);
    }

    public static boolean commitTransactionChecked(Statement statement, DatabaseType databaseType, Runnable onCommitAttempt) throws SQLException, InterruptedException {
        return TransactionManager.commitTransactionChecked(statement, databaseType, onCommitAttempt);
    }

    public static boolean commitTransactionChecked(Statement statement, DatabaseType databaseType, Runnable onCommitAttempt, AtomicReference<Exception> failureOut) throws SQLException, InterruptedException {
        return TransactionManager.commitTransactionChecked(statement, databaseType, onCommitAttempt, failureOut);
    }

    @Deprecated
    public static boolean rollbackTransaction(Statement statement, boolean isMySQL) {
        return TransactionManager.rollbackTransaction(statement, isMySQL);
    }

    public static boolean rollbackTransaction(Statement statement, DatabaseType databaseType) {
        return TransactionManager.rollbackTransaction(statement, databaseType);
    }

    public static void acknowledgeRollbackOnlyTransaction() {
        TransactionManager.acknowledgeRollbackOnlyTransaction();
    }

    static boolean isTransactionRollbackOnly() {
        return TransactionManager.isTransactionRollbackOnly();
    }

    static boolean isRollbackOnlyTransactionAcknowledged() {
        return TransactionManager.isRollbackOnlyTransactionAcknowledged();
    }

    public static void executeSavepoint(Statement statement, String name, SavepointOperation operation) throws Exception {
        TransactionManager.executeSavepoint(statement, name, operation);
    }

    @Deprecated
    public static void performCheckpoint(Statement statement, boolean isMySQL) throws SQLException {
        TransactionManager.performCheckpoint(statement, isMySQL);
    }

    public static void performCheckpoint(Statement statement, DatabaseType databaseType) throws SQLException {
        TransactionManager.performCheckpoint(statement, databaseType);
    }

    public static void setMultiInt(PreparedStatement statement, int value, int count) {
        DatabaseStatements.setMultiInt(statement, value, count);
    }

    public static boolean hasReturningKeys() {
        return DatabaseStatements.hasReturningKeys();
    }

    static boolean hasReturningKeys(DatabaseType databaseType) {
        return DatabaseStatements.hasReturningKeys(databaseType);
    }

    static DatabaseType resolveDatabaseType(Connection connection) {
        return DatabaseStatements.resolveDatabaseType(connection);
    }

    public static void handleWriteFailure(Exception exception) {
        DatabaseFailures.handleWriteFailure(exception);
    }

    public static void reportDatabaseFailure(Throwable failure) {
        DatabaseFailures.reportDatabaseFailure(failure);
    }

    public static void containerBreakCheck(String user, Material type, Object container, ItemStack[] contents, Location location) {
        if (type != null && BlockGroup.CONTAINERS.contains(type) && location != null) {
            Config config = Config.getConfig(location.getWorld());
            boolean itemTransaction = type == Material.ARMOR_STAND || ItemUtils.isItemFrame(type);
            if (config != null && (itemTransaction ? config.ITEM_TRANSACTIONS : config.CONTAINER_TRANSACTIONS)) {
                try {
                    if (contents == null) {
                        contents = ItemUtils.getContainerContents(type, container, location);
                    }
                    if (contents != null) {
                        if (BlockGroup.SHULKER_BOXES.contains(type)) {
                            InventoryChangeListener.flushPendingContainer(location, contents);
                        }
                        else {
                            InventoryChangeListener.queueContainerBreak(user, location, type, contents);
                        }
                    }
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
        }
    }

    public static Connection getConnection(boolean onlyCheckTransacting) {
        return ConnectionManager.getConnection(onlyCheckTransacting);
    }

    public static Connection getConnection(boolean force, int waitTime) {
        return ConnectionManager.getConnection(force, waitTime);
    }

    public static Connection getConnection(boolean force, boolean startup, boolean onlyCheckTransacting, int waitTime) {
        return ConnectionManager.getConnection(force, startup, onlyCheckTransacting, waitTime);
    }

    static boolean sqlitePaused(boolean force, boolean onlyCheckTransacting) {
        return ConnectionManager.sqlitePaused(force, onlyCheckTransacting);
    }

    public static void registerSqliteFunctions(Connection connection) throws SQLException {
        ConnectionManager.registerSqliteFunctions(connection);
    }

    public static boolean awaitConnectionDrain(long timeoutMillis) throws InterruptedException {
        return ConnectionManager.awaitConnectionDrain(timeoutMillis);
    }

    public static DatabaseMappingCache mappingCache() {
        return ConnectionManager.mappingCache();
    }

    public static boolean isActiveDatabaseOpen() {
        return ConnectionManager.isActiveDatabaseOpen();
    }

    public static boolean hasConnection() {
        return ConnectionManager.hasConnection();
    }

    public static Connection openRelationalLockConnection() throws SQLException {
        return LockManager.openRelationalLockConnection();
    }

    public static LockClaimOutcome claimRelationalDatabaseLock(boolean enabled, Long retainedTime, boolean wait) throws SQLException {
        return LockManager.claimRelationalDatabaseLock(enabled, retainedTime, wait);
    }

    public static final class LockBinding implements AutoCloseable {

        private final Connection previous;

        private LockBinding(Connection previous) {
            this.previous = previous;
        }

        @Override
        public void close() {
            LockManager.restoreBoundLockConnection(previous);
        }
    }

    public static LockBinding bindLockConnection(Connection connection) {
        if (connection == null) {
            return null;
        }
        return new LockBinding(LockManager.swapBoundLockConnection(connection));
    }

    public static RelationalDatabaseLock.LeaseScope beginInProcessLeaseWork() {
        return LockManager.beginInProcessLeaseWork();
    }

    public static void renewRelationalLockOnConnection(Connection connection) {
        LockManager.renewRelationalLockOnConnection(connection);
    }

    public static boolean hasActiveRelationalLock() {
        return LockManager.hasActiveRelationalLock();
    }

    public static boolean isRelationalLockLost() {
        return LockManager.isRelationalLockLost();
    }

    public static void revalidateRelationalDatabaseLock() {
        LockManager.revalidateRelationalDatabaseLock();
    }

    public static void runSchemaChange(Connection connection, SchemaChangeAction work) throws SQLException {
        LockManager.runSchemaChange(connection, work);
    }

    public static <T> T runSchemaChange(Connection connection, RelationalDatabaseLock.SchemaChangeWork<T> work) throws SQLException {
        return LockManager.runSchemaChange(connection, work);
    }

    public static void suspendRelationalLock() {
        LockManager.suspendRelationalLock();
    }

    public static void setMigrationLeaseActive(boolean active) {
        LockManager.setMigrationLeaseActive(active);
    }

    public static boolean isMigrationLeaseActive() {
        return LockManager.isMigrationLeaseActive();
    }

    public static boolean isLockOwnershipFailure(Throwable failure) {
        return LockManager.isLockOwnershipFailure(failure);
    }

    public static void closeConnection() {
        LockManager.releaseRelationalLock(true);
        if (ConfigHandler.hikariDataSource != null) {
            try {
                ConfigHandler.hikariDataSource.close();
            }
            catch (Exception e) {
                ErrorReporter.report(e);
            }
            finally {
                ConfigHandler.hikariDataSource = null;
            }
        }
        try {
            DuckDBDatabase.close();
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
        ClickHouseManager.closeClickHouse();
        ConnectionManager.clearMappingCache();
    }

    public static void initializeClickHouse(ClickHouseJdbcConfig config, String prefix) throws SQLException {
        ClickHouseManager.initializeClickHouse(config, prefix);
    }

    public static boolean isClickHouseLockLost() {
        return ClickHouseManager.isClickHouseLockLost();
    }

    public static boolean hasActiveClickHouseLock() {
        return ClickHouseManager.hasActiveClickHouseLock();
    }

    public static ClickHouseDatabase getActiveClickHouseDatabase() throws SQLException {
        return ClickHouseManager.getActiveClickHouseDatabase();
    }

    public static ClickHouseDatabase detachClickHouseDatabase() throws SQLException {
        return ClickHouseManager.detachClickHouseDatabase();
    }

    public static void installClickHouseDatabase(ClickHouseDatabase database) throws SQLException {
        ClickHouseManager.installClickHouseDatabase(database);
    }

    public static boolean hasIncompleteMigrationMarker() throws SQLException {
        return ClickHouseManager.hasIncompleteMigrationMarker();
    }

    public static ConsumerWriteBatch openConsumerWriteBatch(Connection connection) throws SQLException {
        return ClickHouseManager.openConsumerWriteBatch(connection);
    }

    public static void publishClickHouseIdentifiers(ConsumerWriteBatch.ReferenceKind kind, Map<Integer, String> identifiers) throws SQLException {
        ClickHouseManager.publishClickHouseIdentifiers(kind, identifiers);
    }

    public static int nextClickHouseIdentifierId(ConsumerWriteBatch.ReferenceKind kind, String value, int currentMaximum) throws SQLException {
        return ClickHouseManager.nextClickHouseIdentifierId(kind, value, currentMaximum);
    }

    public static String findClickHouseIdentifierValue(ConsumerWriteBatch.ReferenceKind kind, int id) throws SQLException {
        return ClickHouseManager.findClickHouseIdentifierValue(kind, id);
    }

    public static int findClickHouseIdentifierId(ConsumerWriteBatch.ReferenceKind kind, String value) throws SQLException {
        return ClickHouseManager.findClickHouseIdentifierId(kind, value);
    }

    public static void recordDatabaseVersion(Statement statement, String version) throws SQLException {
        ClickHouseManager.recordDatabaseVersion(statement, version);
    }

    public static long purgeClickHouse(long startTime, long endTime, int worldId, List<Integer> blockTypes, boolean optimize) throws SQLException {
        return ClickHouseManager.purgeClickHouse(startTime, endTime, worldId, blockTypes, optimize);
    }

    public static void cancelClickHousePurge() {
        ClickHouseManager.cancelClickHousePurge();
    }

    public static void performRolledBackUpdateChecked(Statement statement, int rolledBack, List<Long> rowIds, int table) throws SQLException {
        DatabaseStatements.performRolledBackUpdateChecked(statement, rolledBack, rowIds, table);
    }

    public static PreparedStatement prepareStatement(Connection connection, int type, boolean keys) {
        return DatabaseStatements.prepareStatement(connection, type, keys);
    }

    static PreparedStatement prepareStatement(Connection connection, String query, boolean keys) {
        return DatabaseStatements.prepareStatement(connection, query, keys);
    }

    public static Integer findBlockDataId(Connection connection, String prefix, String dataHash, String data) throws SQLException {
        return DatabaseBlockData.findBlockDataId(connection, prefix, dataHash, data);
    }

    public static int insertBlockData(Connection connection, DatabaseType databaseType, String prefix, int id, String dataHash, String data) throws SQLException {
        return DatabaseBlockData.insertBlockData(connection, databaseType, prefix, id, dataHash, data);
    }

    public static int resolveOrInsertBlockDataId(Connection connection, DatabaseType databaseType, String prefix, String data, boolean create, IntSupplier idAllocator) throws SQLException {
        return DatabaseBlockData.resolveOrInsertBlockDataId(connection, databaseType, prefix, data, create, idAllocator);
    }

    public static boolean isUniqueConstraintViolation(Throwable failure) {
        return DatabaseFailures.isUniqueConstraintViolation(failure);
    }

    public static void ensureBlockDataHashSchema(Connection connection, DatabaseType databaseType, String prefix) throws SQLException {
        DatabaseSchema.ensureBlockDataHashSchema(connection, databaseType, prefix);
    }

    public static void createDatabaseTables(String prefix, boolean forcePrefix, Connection forceConnection, boolean mySQL, boolean purge) {
        DatabaseSchema.createDatabaseTables(prefix, forcePrefix, forceConnection, mySQL, purge);
    }

    public static void createDatabaseTables(String prefix, boolean forcePrefix, Connection forceConnection, DatabaseType databaseType, boolean purge) {
        DatabaseSchema.createDatabaseTables(prefix, forcePrefix, forceConnection, databaseType, purge);
    }

    public static void createDatabaseTables(String prefix, boolean forcePrefix, Connection forceConnection, DatabaseType databaseType, boolean purge, boolean createIndexes) {
        DatabaseSchema.createDatabaseTables(prefix, forcePrefix, forceConnection, databaseType, purge, createIndexes);
    }

    public static void createDatabaseIndexes(String prefix, Connection forceConnection, DatabaseType databaseType, boolean purge) {
        DatabaseSchema.createDatabaseIndexes(prefix, forceConnection, databaseType, purge);
    }

    @FunctionalInterface
    public interface SchemaChangeAction {

        void execute(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface SavepointOperation {

        void execute() throws Exception;
    }

    public static final class TransactionCommitException extends SQLException {

        private static final long serialVersionUID = 1L;

        public TransactionCommitException(Exception cause) {
            super("Unable to commit database transaction", cause);
        }
    }
}
