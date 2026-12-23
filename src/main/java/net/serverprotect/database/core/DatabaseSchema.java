package net.serverprotect.database.core;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.process.Process;
import net.serverprotect.database.Database;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.database.DuckDBDatabase;
import net.serverprotect.database.RelationalDatabaseLock;
import net.serverprotect.language.Phrase;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ErrorReporter;

/**
 * Creates database tables and indexes for MySQL, SQLite and DuckDB, and ensures schema migrations.
 */
public final class DatabaseSchema {

    private DatabaseSchema() {
        throw new IllegalStateException("Database class");
    }
    private static final List<String> SPATIAL_INDEX_COLUMNS = List.of("wid", "x", "y", "z", "time");
    public static void ensureBlockDataHashSchema(Connection connection, DatabaseType databaseType, String prefix) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        DatabaseType resolvedType = databaseType != null ? databaseType : DatabaseStatements.resolveDatabaseType(connection);
        String resolvedPrefix = prefix == null ? "" : prefix;
        if (resolvedType.isClickHouse()) {
            return;
        }
        try (Statement statement = connection.createStatement()) {
            if (resolvedType.isDuckDB()) {
                DuckDBDatabase.ensureBlockDataHashSchema(statement, resolvedPrefix);
            }
            else if (resolvedType.isMySQL()) {
                ensureMySQLBlockDataHashSchema(statement, resolvedPrefix);
            }
            else {
                int prefixStart = resolvedPrefix.lastIndexOf('.') + 1;
                String attachDatabase = resolvedPrefix.substring(0, prefixStart);
                String tablePrefix = resolvedPrefix.substring(prefixStart);
                ensureSQLiteBlockDataHashSchema(statement, attachDatabase, tablePrefix);
            }
        }
    }

    private static void initializeTables(String prefix, Statement statement, DatabaseType databaseType) throws SQLException {
        if (databaseType.isSQLite()) {
            applySqliteJournalMode(statement);
        }
        ensureDatabaseLockRow(prefix, statement);
    }

    private static void applySqliteJournalMode(Statement statement) throws SQLException {
        if (!Config.getGlobal().DISABLE_WAL) {
            statement.executeUpdate("PRAGMA journal_mode=WAL;");
        }
        else {
            statement.executeUpdate("PRAGMA journal_mode=DELETE;");
        }
    }

    private static void ensureDatabaseLockRow(String prefix, Statement statement) throws SQLException {
        boolean lockInitialized = false;
        String query = "SELECT rowid as id FROM " + prefix + "database_lock WHERE rowid='1' LIMIT 1";
        try (ResultSet resultSet = statement.executeQuery(query)) {
            lockInitialized = resultSet.next();
        }

        if (!lockInitialized) {
            int unixtimestamp = (int) (System.currentTimeMillis() / 1000L);
            statement.executeUpdate("INSERT INTO " + prefix + "database_lock (rowid, status, time) VALUES ('1', '0', '" + unixtimestamp + "')");
            Process.lastLockUpdate = 0;
        }
    }

    public static final List<String> DATABASE_TABLES = Arrays.asList("art_map", "block", "chat", "command", "container", "entity_container", "entity_interaction", "item", "database_lock", "entity", "entity_spawn", "entity_map", "material_map", "blockdata_map", "session", "sign", "skull", "user", "username_log", "version", "world");

    public static void createDatabaseTables(String prefix, boolean forcePrefix, Connection forceConnection, boolean mySQL, boolean purge) {
        createDatabaseTables(prefix, forcePrefix, forceConnection, mySQL ? DatabaseType.MYSQL : DatabaseType.SQLITE, purge);
    }

    public static void createDatabaseTables(String prefix, boolean forcePrefix, Connection forceConnection, DatabaseType databaseType, boolean purge) {
        createDatabaseTablesInternal(prefix, forcePrefix, forceConnection, databaseType, purge, true);
    }

    public static void createDatabaseTables(String prefix, boolean forcePrefix, Connection forceConnection, DatabaseType databaseType, boolean purge, boolean createIndexes) {
        createDatabaseTablesInternal(prefix, forcePrefix, forceConnection, databaseType, purge, createIndexes);
    }

    private static void createDatabaseTablesInternal(String prefix, boolean forcePrefix, Connection forceConnection, DatabaseType databaseType, boolean purge, boolean createIndexes) {
        if (databaseType.isClickHouse()) {
            throw new UnsupportedOperationException("ClickHouse schema creation is managed by ClickHouseDatabase");
        }
        ConfigHandler.databaseTables.clear();
        ConfigHandler.databaseTables.addAll(DATABASE_TABLES);

        if (databaseType.isMySQL()) {
            createMySQLTables(prefix, forceConnection, purge, createIndexes);
        }
        else if (databaseType.isDuckDB()) {
            try {
                DuckDBDatabase.createTables(prefix, forceConnection, purge);
            }
            catch (Exception e) {
                ConfigHandler.databaseReachable = false;
                throw new IllegalStateException("Failed to initialize the DuckDB schema", e);
            }
        }
        else {
            createSQLiteTables(prefix, forceConnection, purge, createIndexes);
        }
    }

    public static void createDatabaseIndexes(String prefix, Connection forceConnection, DatabaseType databaseType, boolean purge) {
        if (databaseType == null || databaseType.isClickHouse() || databaseType.isDuckDB()) {
            return;
        }
        if (databaseType.isMySQL()) {
            try (Connection openedConnection = forceConnection == null ? ConnectionManager.getConnection(true, true, true, 0) : null) {
                Connection connection = forceConnection == null ? openedConnection : forceConnection;
                if (connection == null) {
                    throw new SQLException("Unable to connect to MySQL while creating indexes");
                }
                boolean manageLock = forceConnection == null && !purge && LockManager.activeLock() != null;
                try (AutoCloseable boundLock = manageLock ? Database.bindLockConnection(connection) : null;
                        RelationalDatabaseLock.LeaseScope leaseScope = manageLock ? LockManager.beginInProcessLeaseWork() : null;
                        Statement statement = connection.createStatement()) {
                    createMySQLIndexes(prefix, statement, purge);
                    if (manageLock) {
                        LockManager.renewRelationalLockOnConnection(connection);
                    }
                }
            }
            catch (Exception e) {
                if (LockManager.isLockOwnershipFailure(e)) {
                    if (e instanceof RuntimeException) {
                        throw (RuntimeException) e;
                    }
                    throw new IllegalStateException("Lost database lock ownership while creating MySQL indexes", e);
                }
                throw new IllegalStateException("Failed to create MySQL indexes", e);
            }
            return;
        }

        try (Connection openedConnection = forceConnection == null ? ConnectionManager.getConnection(true, 0) : null) {
            Connection connection = forceConnection == null ? openedConnection : forceConnection;
            if (connection == null) {
                throw new SQLException("Unable to open SQLite while creating indexes");
            }
            int prefixStart = prefix.lastIndexOf('.') + 1;
            String attachDatabase = prefix.substring(0, prefixStart);
            String tablePrefix = prefix.substring(prefixStart);
            Database.SchemaChangeAction indexWork = targetConnection -> {
                try (Statement statement = targetConnection.createStatement()) {
                    List<String> tableData = new ArrayList<>();
                    Map<String, String> indexData = new HashMap<>();
                    identifyExistingTablesAndIndexes(statement, attachDatabase, tableData, indexData);
                    createSQLiteIndexes(tablePrefix, statement, indexData, attachDatabase, purge, true, true, true);
                }
            };
            if (forceConnection == null && !purge && LockManager.hasActiveRelationalLock()) {
                LockManager.runSchemaChange(connection, indexWork);
                LockManager.revalidateRelationalDatabaseLock();
            }
            else {
                indexWork.execute(connection);
            }
        }
        catch (Exception e) {
            if (LockManager.isLockOwnershipFailure(e)) {
                if (e instanceof RuntimeException) {
                    throw (RuntimeException) e;
                }
                throw new IllegalStateException("Lost database lock ownership while creating SQLite indexes", e);
            }
            throw new IllegalStateException("Failed to create SQLite indexes", e);
        }
    }

    private static void createMySQLTables(String prefix, Connection forceConnection, boolean purge, boolean createIndexes) {
        try (Connection openedConnection = forceConnection == null ? ConnectionManager.getConnection(true, true, true, 0) : null) {
            Connection connection = forceConnection == null ? openedConnection : forceConnection;
            if (connection == null) {
                throw new SQLException("Unable to connect to MySQL while initializing the schema");
            }
            boolean manageLock = forceConnection == null && !purge && LockManager.activeLock() != null;
            try (AutoCloseable boundLock = manageLock ? Database.bindLockConnection(connection) : null;
                    RelationalDatabaseLock.LeaseScope leaseScope = manageLock ? LockManager.beginInProcessLeaseWork() : null;
                    Statement statement = connection.createStatement()) {
                createMySQLTableStructures(prefix, statement);
                ensureMySQLBlockDataHashSchema(statement, prefix);
                if (createIndexes) {
                    createMySQLIndexes(prefix, statement, purge);
                }
                if (!purge && forceConnection == null) {
                    initializeTables(prefix, statement, DatabaseType.MYSQL);
                }
                if (manageLock) {
                    LockManager.renewRelationalLockOnConnection(connection);
                }
            }
        }
        catch (Exception e) {
            throw new IllegalStateException("Failed to initialize the MySQL schema", e);
        }
    }

    private static void createMySQLTableStructures(String prefix, Statement statement) throws SQLException {
        String index = "";

        // Art map
        index = ", INDEX(id)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "art_map(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),id int,art TEXT" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Block
        index = ", INDEX(wid,x,y,z,time), INDEX(user,time), INDEX(type,time), INDEX(rolled_back,time,action)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "block(rowid bigint NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, user int, wid int, x int, y int, z int, type int, data int, meta mediumblob, blockdata blob, action tinyint, rolled_back tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Chat
        index = ", INDEX(time), INDEX(user,time), INDEX(wid,x,y,z,time), INDEX message_prefix_index(message(16))";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "chat(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int, user int, wid int, x int, y int, z int, message varchar(16000)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Command
        index = ", INDEX(time), INDEX(user,time), INDEX(wid,x,y,z,time), INDEX message_prefix_index(message(16))";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "command(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int, user int, wid int, x int, y int, z int, message varchar(16000)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Container
        index = ", INDEX(wid,x,y,z,time), INDEX(user,time), INDEX(type,time), INDEX(rolled_back,time,action)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "container(rowid bigint NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, user int, wid int, x int, y int, z int, type int, data int, amount int, metadata mediumblob, action tinyint, rolled_back tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Entity container
        index = ", INDEX(wid,x,y,z,time), INDEX(entity_spawn_rowid,time), INDEX(user,time), INDEX(type,time), INDEX(rolled_back,time,action)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_container(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, user int, entity_spawn_rowid int NOT NULL, wid int, x int, y int, z int, type int, data int, amount int, metadata mediumblob, action tinyint, rolled_back tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Entity interaction
        index = ", INDEX(wid,x,y,z,time), INDEX(entity_spawn_rowid,time), INDEX(user,time), INDEX(type,time), INDEX(action,time)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_interaction(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, user int, entity_spawn_rowid int NOT NULL, wid int, x int, y int, z int, type int, action tinyint, metadata mediumblob, rolled_back tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Item
        index = ", INDEX(wid,x,y,z,time), INDEX(user,time), INDEX(type,time), INDEX(rolled_back,time,action)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "item(rowid bigint NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, user int, wid int, x int, y int, z int, type int, data mediumblob, amount int, action tinyint, rolled_back tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Database lock
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "database_lock(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),status tinyint,time int) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Entity
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, data mediumblob) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Entity spawn tracking
        index = ", UNIQUE INDEX(uuid), UNIQUE INDEX entity_spawn_kill_rowid_index(kill_rowid), INDEX(time), INDEX(wid), INDEX(current_wid,x,z)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_spawn(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int,block_rowid bigint,kill_rowid int,uuid varchar(36),wid int,current_wid int,origin_x double,origin_y double,origin_z double,x double,y double,z double,yaw float,pitch float,data mediumblob NULL,removed tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Entity map
        index = ", INDEX(id)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_map(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),id int,entity varchar(255)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Material map
        index = ", INDEX(id)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "material_map(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),id int,material varchar(255)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Blockdata map
        index = ", INDEX(id), UNIQUE INDEX(data_hash)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "blockdata_map(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),id int,data_hash char(64),data longtext" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Session
        index = ", INDEX(wid,x,z,time), INDEX(action,time), INDEX(user,time), INDEX(time)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "session(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int, user int, wid int, x int, y int, z int, action tinyint" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Sign
        index = ", INDEX(wid,x,y,z,time), INDEX(user,time), INDEX(time), INDEX(rolled_back,time,action), INDEX line_1_prefix_index(line_1(16)), INDEX line_2_prefix_index(line_2(16)), INDEX line_3_prefix_index(line_3(16)), INDEX line_4_prefix_index(line_4(16)), INDEX line_5_prefix_index(line_5(16)), INDEX line_6_prefix_index(line_6(16)), INDEX line_7_prefix_index(line_7(16)), INDEX line_8_prefix_index(line_8(16))";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "sign(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int, user int, wid int, x int, y int, z int, action tinyint, color int, color_secondary int, data tinyint, waxed tinyint, face tinyint, line_1 TEXT, line_2 TEXT, line_3 TEXT, line_4 TEXT, line_5 TEXT, line_6 TEXT, line_7 TEXT, line_8 TEXT, rolled_back tinyint DEFAULT 0" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Skull
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "skull(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid), time int, owner varchar(255), skin text) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // User
        index = ", INDEX(user), INDEX(uuid)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "user(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int,user varchar(100),uuid varchar(64)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Username log
        index = ", INDEX(uuid,user)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "username_log(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int,uuid varchar(64),user varchar(100)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // Version
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "version(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),time int,version varchar(16)) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");

        // World
        index = ", INDEX(id)";
        statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "world(rowid int NOT NULL AUTO_INCREMENT,PRIMARY KEY(rowid),id int,world varchar(255)" + index + ") ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4");
    }

    private static void createMySQLIndexes(String prefix, Statement statement, boolean purge) {
        try {
            ensureMySQLSpatialIndex(statement, prefix + "block");
            ensureMySQLIndex(statement, prefix + "block", "user", "time");
            ensureMySQLIndex(statement, prefix + "block", "type", "time");
            ensureMySQLIndex(statement, prefix + "block", "rolled_back", "time", "action");
            ensureMySQLSpatialIndex(statement, prefix + "chat");
            ensureMySQLSpatialIndex(statement, prefix + "command");
            ensureMySQLSpatialIndex(statement, prefix + "container");
            ensureMySQLIndex(statement, prefix + "container", "user", "time");
            ensureMySQLIndex(statement, prefix + "container", "type", "time");
            ensureMySQLIndex(statement, prefix + "container", "rolled_back", "time", "action");
            ensureMySQLSpatialIndex(statement, prefix + "entity_container");
            ensureMySQLIndex(statement, prefix + "entity_container", "entity_spawn_rowid", "time");
            ensureMySQLIndex(statement, prefix + "entity_container", "user", "time");
            ensureMySQLIndex(statement, prefix + "entity_container", "type", "time");
            ensureMySQLIndex(statement, prefix + "entity_container", "rolled_back", "time", "action");
            ensureMySQLSpatialIndex(statement, prefix + "entity_interaction");
            ensureMySQLIndex(statement, prefix + "entity_interaction", "entity_spawn_rowid", "time");
            ensureMySQLIndex(statement, prefix + "entity_interaction", "user", "time");
            ensureMySQLIndex(statement, prefix + "entity_interaction", "type", "time");
            ensureMySQLIndex(statement, prefix + "entity_interaction", "action", "time");
            ensureMySQLSpatialIndex(statement, prefix + "item");
            ensureMySQLIndex(statement, prefix + "item", "user", "time");
            ensureMySQLIndex(statement, prefix + "item", "type", "time");
            ensureMySQLIndex(statement, prefix + "item", "rolled_back", "time", "action");
            ensureMySQLSpatialIndex(statement, prefix + "sign");
            ensureMySQLIndex(statement, prefix + "sign", "rolled_back", "time", "action");
        }
        catch (Exception e) {
            Chat.console(Phrase.build(Phrase.DATABASE_INDEX_ERROR));
            if (purge) {
                ErrorReporter.report(e);
            }
        }
    }

    private static void ensureMySQLSpatialIndex(Statement statement, String tableName) throws SQLException {
        Map<String, TreeMap<Integer, String>> indexData = readMySQLIndexes(statement, tableName);
        if (hasMySQLIndex(indexData, "wid", "x", "y", "z", "time")
                || hasMySQLIndex(indexData, "wid", "x", "z", "time")) {
            return;
        }

        String indexName = !hasMySQLIndexKey(indexData, "wid")
                ? "wid"
                : createMySQLIndexName(tableName, "wid", "x", "y", "z", "time");
        statement.executeUpdate("CREATE INDEX " + indexName + " ON " + tableName + "(wid,x,y,z,time)");
    }

    private static void ensureMySQLIndex(Statement statement, String tableName, String... columns) throws SQLException {
        Map<String, TreeMap<Integer, String>> indexData = readMySQLIndexes(statement, tableName);
        if (hasMySQLIndex(indexData, columns)) {
            return;
        }

        String indexName = createMySQLIndexName(tableName, columns);
        String indexColumns = String.join(",", columns);
        statement.executeUpdate("CREATE INDEX " + indexName + " ON " + tableName + "(" + indexColumns + ")");
    }

    private static Map<String, TreeMap<Integer, String>> readMySQLIndexes(Statement statement, String tableName) {
        Map<String, TreeMap<Integer, String>> indexData = new HashMap<>();

        try (ResultSet resultSet = statement.executeQuery("SHOW INDEX FROM " + tableName)) {
            if (resultSet == null) {
                return indexData;
            }
            while (resultSet.next()) {
                String keyName = resultSet.getString("Key_name");
                int sequence = resultSet.getInt("Seq_in_index");
                String columnName = resultSet.getString("Column_name");
                if (keyName == null || columnName == null) {
                    continue;
                }

                indexData.computeIfAbsent(keyName, key -> new TreeMap<>()).put(sequence, columnName.toLowerCase(Locale.ROOT));
            }
        }
        catch (Exception e) {
            return indexData;
        }

        return indexData;
    }

    private static boolean hasMySQLIndexKey(Map<String, TreeMap<Integer, String>> indexData, String expectedKey) {
        for (String keyName : indexData.keySet()) {
            if (expectedKey.equalsIgnoreCase(keyName)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMySQLIndex(Map<String, TreeMap<Integer, String>> indexData, String... columns) {
        List<String> expected = new ArrayList<>(columns.length);
        for (String column : columns) {
            expected.add(column.toLowerCase(Locale.ROOT));
        }

        for (TreeMap<Integer, String> indexColumns : indexData.values()) {
            if (indexColumns.size() < expected.size()) {
                continue;
            }

            boolean matchesPrefix = true;
            int position = 0;
            for (String column : indexColumns.values()) {
                if (!column.equals(expected.get(position))) {
                    matchesPrefix = false;
                    break;
                }
                position++;
                if (position == expected.size()) {
                    break;
                }
            }

            if (matchesPrefix && position == expected.size()) {
                return true;
            }
        }

        return false;
    }

    private static String createMySQLIndexName(String tableName, String... columns) {
        String normalizedTable = tableName.replaceAll("[^A-Za-z0-9_]", "_");
        String joinedColumns = String.join("_", columns);
        String candidate = normalizedTable + "_" + joinedColumns + "_idx";
        if (candidate.length() <= 64) {
            return candidate;
        }

        String hash = Integer.toHexString(candidate.hashCode());
        int maxPrefixLength = 64 - (hash.length() + 1);
        if (maxPrefixLength < 1) {
            maxPrefixLength = 1;
        }

        return candidate.substring(0, maxPrefixLength) + "_" + hash;
    }

    static void ensureMySQLBlockDataHashSchema(Statement statement, String prefix) throws SQLException {
        String tableName = prefix + "blockdata_map";
        boolean hasDataHash = false;
        String dataColumnType = null;
        try (ResultSet columns = statement.executeQuery("SHOW COLUMNS FROM " + tableName)) {
            if (columns == null) {
                return;
            }
            while (columns.next()) {
                String field = columns.getString("Field");
                if ("data_hash".equalsIgnoreCase(field)) {
                    hasDataHash = true;
                }
                else if ("data".equalsIgnoreCase(field)) {
                    dataColumnType = columns.getString("Type");
                }
            }
        }
        if (!hasDataHash) {
            try {
                statement.executeUpdate("ALTER TABLE " + tableName + " ADD COLUMN data_hash CHAR(64) NULL");
            }
            catch (SQLException exception) {
                if (exception.getErrorCode() != 1060) {
                    throw exception;
                }
            }
        }
        if (dataColumnType != null && !"longtext".equalsIgnoreCase(dataColumnType)) {
            statement.executeUpdate("ALTER TABLE " + tableName + " MODIFY COLUMN data LONGTEXT");
        }
        if (!hasMySQLUniqueSingleColumnIndex(statement, tableName, "data_hash")) {
            String indexName = createMySQLIndexName(tableName, "data_hash");
            try {
                statement.executeUpdate("CREATE UNIQUE INDEX " + indexName + " ON " + tableName + "(data_hash)");
            }
            catch (SQLException exception) {
                if (exception.getErrorCode() != 1061) {
                    throw exception;
                }
            }
        }
    }

    private static boolean hasMySQLUniqueSingleColumnIndex(Statement statement, String tableName, String expectedColumn) throws SQLException {
        Map<String, TreeMap<Integer, String>> uniqueIndexes = new HashMap<>();
        try (ResultSet resultSet = statement.executeQuery("SHOW INDEX FROM " + tableName)) {
            if (resultSet == null) {
                return false;
            }
            while (resultSet.next()) {
                if (resultSet.getInt("Non_unique") != 0) {
                    continue;
                }
                String keyName = resultSet.getString("Key_name");
                int sequence = resultSet.getInt("Seq_in_index");
                String columnName = resultSet.getString("Column_name");
                if (keyName == null || columnName == null) {
                    continue;
                }
                uniqueIndexes.computeIfAbsent(keyName, key -> new TreeMap<>()).put(sequence, columnName.toLowerCase(Locale.ROOT));
            }
        }
        String normalizedExpected = expectedColumn.toLowerCase(Locale.ROOT);
        for (TreeMap<Integer, String> columns : uniqueIndexes.values()) {
            if (columns.size() == 1 && normalizedExpected.equals(columns.firstEntry().getValue())) {
                return true;
            }
        }
        return false;
    }

    private static void createSQLiteTables(String prefix, Connection forceConnection, boolean purge, boolean createIndexes) {
        try (Connection openedConnection = forceConnection == null ? ConnectionManager.getConnection(true, 0) : null) {
            Connection connection = forceConnection == null ? openedConnection : forceConnection;
            if (connection == null) {
                throw new SQLException("Unable to open SQLite while initializing the schema");
            }
            int prefixStart = prefix.lastIndexOf('.') + 1;
            String initialAttachDatabase = prefix.substring(0, prefixStart);
            String tablePrefix = prefix.substring(prefixStart);

            if (purge && forceConnection == null) {
                try (PreparedStatement preparedStatement = connection.prepareStatement("ATTACH DATABASE ? AS tmp_db")) {
                    preparedStatement.setString(1, ConfigHandler.path + ConfigHandler.sqlite + ".tmp");
                    preparedStatement.execute();
                }
                initialAttachDatabase = "tmp_db.";
            }

            final String attachDatabase = initialAttachDatabase;
            if (!purge && forceConnection == null) {
                try (Statement pragmaStatement = connection.createStatement()) {
                    applySqliteJournalMode(pragmaStatement);
                }
                Database.SchemaChangeAction schemaWork = targetConnection -> {
                    try (Statement statement = targetConnection.createStatement()) {
                        List<String> tableData = new ArrayList<>();
                        Map<String, String> indexData = new HashMap<>();
                        identifyExistingTablesAndIndexes(statement, attachDatabase, tableData, indexData);
                        boolean createChatMessagePrefixIndex = !tableData.contains(tablePrefix + "chat");
                        boolean createCommandMessagePrefixIndex = !tableData.contains(tablePrefix + "command");
                        boolean createSignMessagePrefixIndexes = !tableData.contains(tablePrefix + "sign");
                        createSQLiteTableStructures(tablePrefix, attachDatabase, statement, tableData);
                        ensureSQLiteBlockDataHashSchema(statement, attachDatabase, tablePrefix);
                        if (createIndexes) {
                            createSQLiteIndexes(tablePrefix, statement, indexData, attachDatabase, purge, createChatMessagePrefixIndex, createCommandMessagePrefixIndex, createSignMessagePrefixIndexes);
                        }
                        ensureDatabaseLockRow(attachDatabase + tablePrefix, statement);
                    }
                };
                if (LockManager.hasActiveRelationalLock()) {
                    LockManager.runSchemaChange(connection, schemaWork);
                }
                else {
                    schemaWork.execute(connection);
                }
            }
            else {
                try (Statement statement = connection.createStatement()) {
                    List<String> tableData = new ArrayList<>();
                    Map<String, String> indexData = new HashMap<>();
                    identifyExistingTablesAndIndexes(statement, attachDatabase, tableData, indexData);
                    boolean createChatMessagePrefixIndex = !tableData.contains(tablePrefix + "chat");
                    boolean createCommandMessagePrefixIndex = !tableData.contains(tablePrefix + "command");
                    boolean createSignMessagePrefixIndexes = !tableData.contains(tablePrefix + "sign");
                    createSQLiteTableStructures(tablePrefix, attachDatabase, statement, tableData);
                    ensureSQLiteBlockDataHashSchema(statement, attachDatabase, tablePrefix);
                    if (createIndexes) {
                        createSQLiteIndexes(tablePrefix, statement, indexData, attachDatabase, purge, createChatMessagePrefixIndex, createCommandMessagePrefixIndex, createSignMessagePrefixIndexes);
                    }
                }
            }
        }
        catch (Exception e) {
            throw new IllegalStateException("Failed to initialize the SQLite schema", e);
        }
    }

    private static void identifyExistingTablesAndIndexes(Statement statement, String attachDatabase, List<String> tableData, Map<String, String> indexData) throws SQLException {
        String query = "SELECT type,name,tbl_name FROM " + attachDatabase + "sqlite_master WHERE type='table' OR type='index';";
        try (ResultSet result = statement.executeQuery(query)) {
            while (result.next()) {
                String type = result.getString("type");
                if (type.equalsIgnoreCase("table")) {
                    tableData.add(result.getString("name"));
                }
                else if (type.equalsIgnoreCase("index")) {
                    indexData.put(result.getString("name"), result.getString("tbl_name"));
                }
            }
        }
    }

    private static void createSQLiteTableStructures(String tablePrefix, String attachDatabase, Statement statement, List<String> tableData) throws SQLException {
        String prefix = attachDatabase + tablePrefix;
        if (!tableData.contains(tablePrefix + "art_map")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "art_map (id INTEGER, art TEXT);");
        }
        if (!tableData.contains(tablePrefix + "block")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "block (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, type INTEGER, data INTEGER, meta BLOB, blockdata BLOB, action INTEGER, rolled_back INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "chat")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "chat (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, message TEXT);");
        }
        if (!tableData.contains(tablePrefix + "command")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "command (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, message TEXT);");
        }
        if (!tableData.contains(tablePrefix + "container")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "container (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, type INTEGER, data INTEGER, amount INTEGER, metadata BLOB, action INTEGER, rolled_back INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "entity_container")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_container (time INTEGER, user INTEGER, entity_spawn_rowid INTEGER NOT NULL, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, type INTEGER, data INTEGER, amount INTEGER, metadata BLOB, action INTEGER, rolled_back INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "entity_interaction")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_interaction (time INTEGER, user INTEGER, entity_spawn_rowid INTEGER NOT NULL, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, type INTEGER, action INTEGER, metadata BLOB, rolled_back INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "item")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "item (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, type INTEGER, data BLOB, amount INTEGER, action INTEGER, rolled_back INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "database_lock")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "database_lock (status INTEGER, time INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "entity")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity (id INTEGER PRIMARY KEY ASC, time INTEGER, data BLOB);");
        }
        if (!tableData.contains(tablePrefix + "entity_spawn")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_spawn (id INTEGER PRIMARY KEY ASC, time INTEGER, block_rowid INTEGER, kill_rowid INTEGER, uuid TEXT UNIQUE, wid INTEGER, current_wid INTEGER, origin_x REAL, origin_y REAL, origin_z REAL, x REAL, y REAL, z REAL, yaw REAL, pitch REAL, data BLOB, removed INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "entity_map")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "entity_map (id INTEGER, entity TEXT);");
        }
        if (!tableData.contains(tablePrefix + "material_map")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "material_map (id INTEGER, material TEXT);");
        }
        if (!tableData.contains(tablePrefix + "blockdata_map")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "blockdata_map (id INTEGER, data_hash TEXT, data TEXT);");
        }
        if (!tableData.contains(tablePrefix + "session")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "session (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, action INTEGER);");
        }
        if (!tableData.contains(tablePrefix + "sign")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "sign (time INTEGER, user INTEGER, wid INTEGER, x INTEGER, y INTEGER, z INTEGER, action INTEGER, color INTEGER, color_secondary INTEGER, data INTEGER, waxed INTEGER, face INTEGER, line_1 TEXT, line_2 TEXT, line_3 TEXT, line_4 TEXT, line_5 TEXT, line_6 TEXT, line_7 TEXT, line_8 TEXT, rolled_back INTEGER DEFAULT 0);");
        }
        if (!tableData.contains(tablePrefix + "skull")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "skull (id INTEGER PRIMARY KEY ASC, time INTEGER, owner TEXT, skin TEXT);");
        }
        if (!tableData.contains(tablePrefix + "user")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "user (id INTEGER PRIMARY KEY ASC, time INTEGER, user TEXT, uuid TEXT);");
        }
        if (!tableData.contains(tablePrefix + "username_log")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "username_log (id INTEGER PRIMARY KEY ASC, time INTEGER, uuid TEXT, user TEXT);");
        }
        if (!tableData.contains(tablePrefix + "version")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "version (time INTEGER, version TEXT);");
        }
        if (!tableData.contains(tablePrefix + "world")) {
            statement.executeUpdate("CREATE TABLE IF NOT EXISTS " + prefix + "world (id INTEGER, world TEXT);");
        }
    }

    private static void createSQLiteIndexes(String prefix, Statement statement, Map<String, String> indexData, String attachDatabase, boolean purge, boolean createChatMessagePrefixIndex, boolean createCommandMessagePrefixIndex, boolean createSignMessagePrefixIndexes) {
        try {
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "art_map_id_index", prefix + "art_map(id)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "block_index", prefix + "block(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "block_user_index", prefix + "block(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "block_type_index", prefix + "block(type,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "block_rolled_back_index", prefix + "block(rolled_back,time,action)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "blockdata_map_id_index", prefix + "blockdata_map(id)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "blockdata_map_hash_index", prefix + "blockdata_map(data_hash)", true);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "chat_index", prefix + "chat(time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "chat_user_index", prefix + "chat(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "chat_wid_index", prefix + "chat(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "command_index", prefix + "command(time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "command_user_index", prefix + "command(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "command_wid_index", prefix + "command(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "container_index", prefix + "container(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "container_user_index", prefix + "container(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "container_type_index", prefix + "container(type,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "container_rolled_back_index", prefix + "container(rolled_back,time,action)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_container_index", prefix + "entity_container(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_container_spawn_index", prefix + "entity_container(entity_spawn_rowid,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_container_user_index", prefix + "entity_container(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_container_type_index", prefix + "entity_container(type,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_container_rolled_back_index", prefix + "entity_container(rolled_back,time,action)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_interaction_index", prefix + "entity_interaction(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_interaction_spawn_index", prefix + "entity_interaction(entity_spawn_rowid,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_interaction_user_index", prefix + "entity_interaction(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_interaction_type_index", prefix + "entity_interaction(type,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_interaction_action_index", prefix + "entity_interaction(action,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "item_index", prefix + "item(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "item_user_index", prefix + "item(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "item_type_index", prefix + "item(type,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "item_rolled_back_index", prefix + "item(rolled_back,time,action)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_map_id_index", prefix + "entity_map(id)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_spawn_time_index", prefix + "entity_spawn(time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_spawn_wid_index", prefix + "entity_spawn(wid)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_spawn_current_location_index", prefix + "entity_spawn(current_wid,x,z)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "entity_spawn_kill_rowid_index", prefix + "entity_spawn(kill_rowid)", true);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "material_map_id_index", prefix + "material_map(id)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "session_index", prefix + "session(wid,x,z,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "session_action_index", prefix + "session(action,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "session_user_index", prefix + "session(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "session_time_index", prefix + "session(time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "sign_index", prefix + "sign(wid,x,y,z,time)", false, SPATIAL_INDEX_COLUMNS);
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "sign_user_index", prefix + "sign(user,time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "sign_time_index", prefix + "sign(time)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "sign_rolled_back_index", prefix + "sign(rolled_back,time,action)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "user_index", prefix + "user(user)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "uuid_index", prefix + "user(uuid)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "username_log_uuid_index", prefix + "username_log(uuid,user)");
            createSQLiteIndex(statement, indexData, attachDatabase, prefix, "world_id_index", prefix + "world(id)");
            if (createChatMessagePrefixIndex) {
                createSQLiteIndex(statement, indexData, attachDatabase, prefix, "chat_message_prefix_index", prefix + "chat(substr(message,1,16) COLLATE NOCASE)");
            }
            if (createCommandMessagePrefixIndex) {
                createSQLiteIndex(statement, indexData, attachDatabase, prefix, "command_message_prefix_index", prefix + "command(substr(message,1,16) COLLATE NOCASE)");
            }
            if (createSignMessagePrefixIndexes) {
                for (int line = 1; line <= 8; line++) {
                    createSQLiteIndex(statement, indexData, attachDatabase, prefix, "sign_line_" + line + "_prefix_index", prefix + "sign(substr(line_" + line + ",1,16) COLLATE NOCASE)");
                }
            }
        }
        catch (Exception e) {
            if (LockManager.isLockOwnershipFailure(e)) {
                if (e instanceof RuntimeException) {
                    throw (RuntimeException) e;
                }
                throw new IllegalStateException("Lost database lock ownership while creating SQLite indexes", e);
            }
            Chat.console(Phrase.build(Phrase.DATABASE_INDEX_ERROR));
            if (purge) {
                ErrorReporter.report(e);
            }
        }
    }

    static void ensureSQLiteBlockDataHashSchema(Statement statement, String attachDatabase, String tablePrefix) throws SQLException {
        String attach = attachDatabase == null ? "" : attachDatabase;
        String prefix = tablePrefix == null ? "" : tablePrefix;
        String tableName = prefix + "blockdata_map";
        boolean tableExists = false;
        boolean hasDataHash = false;
        try (ResultSet columns = statement.executeQuery("PRAGMA " + attach + "table_info('" + tableName + "')")) {
            while (columns.next()) {
                tableExists = true;
                if ("data_hash".equalsIgnoreCase(columns.getString("name"))) {
                    hasDataHash = true;
                }
            }
        }
        if (!tableExists) {
            return;
        }
        if (!hasDataHash) {
            statement.executeUpdate("ALTER TABLE " + attach + tableName + " ADD COLUMN data_hash TEXT;");
        }
        if (!hasSQLiteUniqueSingleColumnIndex(statement, attach, tableName, "data_hash")) {
            String scopedName = ("co_".equalsIgnoreCase(prefix) ? "" : prefix) + "blockdata_map_hash_index";
            statement.executeUpdate("CREATE UNIQUE INDEX IF NOT EXISTS " + attach + scopedName + " ON " + tableName + "(data_hash);");
        }
    }

    private static boolean hasSQLiteUniqueSingleColumnIndex(Statement statement, String attachDatabase, String tableName, String expectedColumn) throws SQLException {
        List<String> uniqueIndexNames = new ArrayList<>();
        try (ResultSet indexes = statement.executeQuery("PRAGMA " + attachDatabase + "index_list('" + tableName + "')")) {
            while (indexes.next()) {
                if (indexes.getInt("unique") == 1) {
                    String name = indexes.getString("name");
                    if (name != null) {
                        uniqueIndexNames.add(name);
                    }
                }
            }
        }
        for (String indexName : uniqueIndexNames) {
            int columnCount = 0;
            String singleColumn = null;
            String escapedIndex = indexName.replace("'", "''");
            try (ResultSet info = statement.executeQuery("PRAGMA " + attachDatabase + "index_info('" + escapedIndex + "')")) {
                while (info.next()) {
                    columnCount++;
                    singleColumn = info.getString("name");
                }
            }
            if (columnCount == 1 && expectedColumn.equalsIgnoreCase(singleColumn)) {
                return true;
            }
        }
        return false;
    }

    private static void createSQLiteIndex(Statement statement, Map<String, String> indexData, String attachDatabase, String tablePrefix,
            String indexName, String indexColumns) throws SQLException {
        createSQLiteIndex(statement, indexData, attachDatabase, tablePrefix, indexName, indexColumns, false, null);
    }

    private static void createSQLiteIndex(Statement statement, Map<String, String> indexData, String attachDatabase, String tablePrefix,
            String indexName, String indexColumns, boolean unique) throws SQLException {
        createSQLiteIndex(statement, indexData, attachDatabase, tablePrefix, indexName, indexColumns, unique, null);
    }

    private static void createSQLiteIndex(Statement statement, Map<String, String> indexData, String attachDatabase, String tablePrefix,
            String indexName, String indexColumns, boolean unique, List<String> expectedColumns) throws SQLException {
        String tableName = indexColumns.substring(0, indexColumns.indexOf('('));
        String legacyTable = indexData.get(indexName);
        String scopedName = ("co_".equalsIgnoreCase(tablePrefix) && legacyTable == null ? "" : tablePrefix) + indexName;
        String existingName = null;
        if (tableName.equalsIgnoreCase(legacyTable)) {
            existingName = indexName;
        }
        else if (tableName.equalsIgnoreCase(indexData.get(scopedName))) {
            existingName = scopedName;
        }
        if (existingName != null) {
            if (expectedColumns != null && !sqliteIndexMatchesColumns(statement, attachDatabase, existingName, expectedColumns)) {
                statement.executeUpdate("DROP INDEX IF EXISTS " + attachDatabase + existingName + ";");
                statement.executeUpdate("CREATE " + (unique ? "UNIQUE " : "") + "INDEX IF NOT EXISTS " + attachDatabase + existingName + " ON " + indexColumns + ";");
            }
            return;
        }
        if (!indexData.containsKey(scopedName)) {
            statement.executeUpdate("CREATE " + (unique ? "UNIQUE " : "") + "INDEX IF NOT EXISTS " + attachDatabase + scopedName + " ON " + indexColumns + ";");
        }
    }

    private static boolean sqliteIndexMatchesColumns(Statement statement, String attachDatabase, String indexName, List<String> expectedColumns) throws SQLException {
        TreeMap<Integer, String> orderedColumns = new TreeMap<>();
        String escapedIndex = indexName.replace("'", "''");
        try (ResultSet info = statement.executeQuery("PRAGMA " + attachDatabase + "index_info('" + escapedIndex + "')")) {
            while (info.next()) {
                int seqno = info.getInt("seqno");
                String name = info.getString("name");
                orderedColumns.put(seqno, name == null ? "" : name.toLowerCase(Locale.ROOT));
            }
        }
        if (orderedColumns.size() != expectedColumns.size()) {
            return false;
        }
        int position = 0;
        for (String actual : orderedColumns.values()) {
            if (!actual.equals(expectedColumns.get(position++).toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }
}
