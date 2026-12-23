package net.serverprotect.database.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Properties;
import java.util.Set;

import org.sqlite.Function;
import org.sqlite.SQLiteConnection;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.database.DatabaseMappingCache;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.database.DuckDBDatabase;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.database.MessageFilterSql;
import net.serverprotect.language.Phrase;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.ErrorReporter;

/**
 * Opens, tracks, drains and closes JDBC connections across supported backends.
 */
public final class ConnectionManager {

    private ConnectionManager() {
        throw new IllegalStateException("Database class");
    }
    private static final Set<Connection> ACTIVE_CONNECTIONS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final DatabaseMappingCache MAPPING_CACHE = new DatabaseMappingCache();

    public static Connection getConnection(boolean onlyCheckTransacting) {
        // Previously 250ms; long consumer commit time may be due to batching (investigate removing batching for SQLite connections)
        return getConnection(false, false, onlyCheckTransacting, 1000);
    }

    public static Connection getConnection(boolean force, int waitTime) {
        return getConnection(force, false, false, waitTime);
    }

    public static Connection getConnection(boolean force, boolean startup, boolean onlyCheckTransacting, int waitTime) {
        if (!databaseAccessAllowed(force)) {
            return null;
        }
        interruptConsumerIfTransacting(onlyCheckTransacting);
        try {
            long started = System.nanoTime();
            long waitNanos = waitTime > 0 ? (long) waitTime * 1_000_000L : 0L;
            boolean[] pausedAbort = new boolean[1];
            while (true) {
                while (sqlitePaused(force, onlyCheckTransacting)) {
                    interruptConsumerIfTransacting(onlyCheckTransacting);
                    if (!databaseAccessAllowed(force) || System.nanoTime() - started >= waitNanos) {
                        return null;
                    }
                    Thread.sleep(1L);
                }
                pausedAbort[0] = false;
                Connection connection = openRegisteredConnection(force, onlyCheckTransacting, true, pausedAbort);
                if (connection != null || !pausedAbort[0]) {
                    return connection;
                }
                if (!databaseAccessAllowed(force) || waitTime <= 0 || System.nanoTime() - started >= waitNanos) {
                    return null;
                }
                interruptConsumerIfTransacting(onlyCheckTransacting);
                Thread.sleep(1L);
            }
        }
        catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        catch (Exception exception) {
            DatabaseType databaseType = ConfigHandler.databaseType;
            if (databaseType.isMySQL() || databaseType.isColumnar()) {
                ConfigHandler.databaseReachable = false;
            }
            if (databaseType.isMySQL()) {
                Chat.sendConsoleMessage(Color.RED + "[ServerProtect] " + Phrase.build(Phrase.MYSQL_UNAVAILABLE));
            }
            boolean recoveryRequested = databaseType.isDuckDB() && DuckDBRecovery.request(exception);
            if (!recoveryRequested && (!databaseType.isClickHouse() || ClickHouseManager.shouldReportConnectionError())) {
                ErrorReporter.report(exception);
            }
        }
        return null;
    }

    private static void interruptConsumerIfTransacting(boolean onlyCheckTransacting) {
        if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isSQLite() && Consumer.transacting && onlyCheckTransacting) {
            Consumer.interrupt = true;
        }
    }

    private static boolean databaseAccessAllowed(boolean force) {
        return !Consumer.isDatabaseReloadBlocked() && (force || (!ConfigHandler.converterRunning && !ConfigHandler.purgeRunning));
    }

    public static boolean sqlitePaused(boolean force, boolean onlyCheckTransacting) {
        return !force && ConfigHandler.databaseType != null && ConfigHandler.databaseType.isSQLite() && Consumer.isPaused && (Consumer.transacting || !onlyCheckTransacting);
    }

    public static Connection openRegisteredConnection(boolean force, boolean onlyCheckTransacting, boolean publishReachability) throws Exception {
        return openRegisteredConnection(force, onlyCheckTransacting, publishReachability, null);
    }

    public static Connection openRegisteredConnection(boolean force, boolean onlyCheckTransacting, boolean publishReachability, boolean[] pausedAbort) throws Exception {
        Consumer.lockDatabaseAccess();
        try {
            if (!databaseAccessAllowed(force)) {
                return null;
            }
            if (sqlitePaused(force, onlyCheckTransacting)) {
                interruptConsumerIfTransacting(onlyCheckTransacting);
                if (pausedAbort != null) {
                    pausedAbort[0] = true;
                }
                return null;
            }
            DatabaseType databaseType = ConfigHandler.databaseType;
            Connection connection;
            if (databaseType.isMySQL()) {
                var dataSource = ConfigHandler.hikariDataSource;
                if (dataSource == null) {
                    throw new SQLException("The ServerProtect MySQL connection pool is unavailable");
                }
                connection = dataSource.getConnection();
            }
            else if (databaseType.isDuckDB()) {
                connection = DuckDBDatabase.getConnection();
            }
            else if (databaseType.isClickHouse()) {
                connection = ClickHouseManager.requireClickHouseDatabase().openConnection();
            }
            else {
                Properties properties = new Properties();
                properties.setProperty("busy_timeout", "5000");
                connection = DriverManager.getConnection("jdbc:sqlite:" + ConfigHandler.path + ConfigHandler.sqlite, properties);
                if (connection != null) {
                    try {
                        registerSqliteFunctions(connection);
                    }
                    catch (SQLException | RuntimeException | Error exception) {
                        try {
                            connection.close();
                        }
                        catch (SQLException closeFailure) {
                            exception.addSuppressed(closeFailure);
                        }
                        throw exception;
                    }
                }
            }
            if (connection != null) {
                registerConnection(connection);
                if (publishReachability) {
                    ConfigHandler.databaseReachable = true;
                }
            }
            return connection;
        }
        finally {
            Consumer.unlockDatabaseAccess();
        }
    }

    public static void registerSqliteFunctions(Connection connection) throws SQLException {
        if (connection == null) {
            return;
        }
        SQLiteConnection sqliteConnection = null;
        if (connection instanceof SQLiteConnection) {
            sqliteConnection = (SQLiteConnection) connection;
        }
        else if (connection.isWrapperFor(SQLiteConnection.class)) {
            sqliteConnection = connection.unwrap(SQLiteConnection.class);
        }
        if (sqliteConnection == null) {
            return;
        }

        Function.create(sqliteConnection, MessageFilterSql.SQLITE_LOWER_FUNCTION, new Function() {
            @Override
            protected void xFunc() throws SQLException {
                String value = value_text(0);
                if (value == null) {
                    result();
                }
                else {
                    result(MessageFilterSql.lower(value));
                }
            }
        }, 1, Function.FLAG_DETERMINISTIC);
    }

    public static boolean awaitConnectionDrain(long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + timeoutMillis * 1_000_000L;
        while (hasActiveConnections()) {
            if (System.nanoTime() >= deadline) {
                return false;
            }
            Thread.sleep(10L);
        }
        return true;
    }

    private static void registerConnection(Connection connection) {
        synchronized (ACTIVE_CONNECTIONS) {
            removeClosedConnections(false);
            ACTIVE_CONNECTIONS.add(connection);
        }
    }

    private static boolean hasActiveConnections() {
        synchronized (ACTIVE_CONNECTIONS) {
            removeClosedConnections(true);
            return !ACTIVE_CONNECTIONS.isEmpty();
        }
    }

    public static boolean hasActiveConnectionsForLock() {
        synchronized (ACTIVE_CONNECTIONS) {
            removeClosedConnections(false);
            return !ACTIVE_CONNECTIONS.isEmpty();
        }
    }

    private static void removeClosedConnections(boolean draining) {
        Iterator<Connection> iterator = ACTIVE_CONNECTIONS.iterator();
        while (iterator.hasNext()) {
            Connection connection = iterator.next();
            try {
                if (connection.isClosed()) {
                    iterator.remove();
                }
            }
            catch (SQLException exception) {
                if (draining) {
                    try {
                        connection.close();
                    }
                    catch (SQLException closeException) {
                        exception.addSuppressed(closeException);
                    }
                    iterator.remove();
                    DatabaseFailures.reportDatabaseFailure(exception);
                }
            }
        }
    }

    public static DatabaseMappingCache mappingCache() {
        return MAPPING_CACHE;
    }

    public static boolean isActiveDatabaseOpen() {
        if (ConfigHandler.hikariDataSource != null && !ConfigHandler.hikariDataSource.isClosed()) {
            return true;
        }
        if (ClickHouseManager.hasDatabase()) {
            return true;
        }
        return DuckDBDatabase.isOpen();
    }

    public static boolean hasConnection() {
        DatabaseType type = ConfigHandler.databaseType;
        if (type == null) {
            return false;
        }
        if (type.isClickHouse()) {
            return ClickHouseManager.hasDatabase();
        }
        if (type.isMySQL()) {
            return ConfigHandler.hikariDataSource != null && !ConfigHandler.hikariDataSource.isClosed();
        }
        if (type.isDuckDB()) {
            return DuckDBDatabase.isOpen();
        }
        if (ConfigHandler.path == null || ConfigHandler.path.isBlank() || ConfigHandler.sqlite == null || ConfigHandler.sqlite.isBlank()) {
            return false;
        }
        try {
            java.nio.file.Path sqlitePath = ConfigHandler.resolveDatabasePath(ConfigHandler.sqlite);
            return java.nio.file.Files.isRegularFile(sqlitePath) && java.nio.file.Files.size(sqlitePath) > 0L;
        }
        catch (Exception ignored) {
            return false;
        }
    }

    public static void clearMappingCache() {
        MAPPING_CACHE.clear();
    }
}