package net.serverprotect.database.core;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.Database;
import net.serverprotect.database.DatabaseSqlDialect;
import static net.serverprotect.database.Database.*;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.model.rollback.RollbackUpdateTargets;

/**
 * SQL query templates, dialect-aware statement preparation and rolled-back row updates.
 */
public final class DatabaseStatements {

    private static final int ROLLED_BACK_UPDATE_BATCH_SIZE = 1000;
    private static final int DUCKDB_ROLLED_BACK_UPDATE_BATCH_SIZE = 5000;

    private DatabaseStatements() {
        throw new IllegalStateException("Database class");
    }
    private static final Map<Integer, String> SQL_QUERIES = new HashMap<>();

    static {
        // Initialize SQL queries for different table types
        SQL_QUERIES.put(SIGN, "INSERT INTO %sprefix%sign (time, %user%, wid, x, y, z, action, color, color_secondary, data, waxed, face, line_1, line_2, line_3, line_4, line_5, line_6, line_7, line_8) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(BLOCK, "INSERT INTO %sprefix%block (time, %user%, wid, x, y, z, type, data, meta, blockdata, action, rolled_back) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(SKULL, "INSERT INTO %sprefix%skull (time, owner, skin) VALUES (?, ?, ?)");
        SQL_QUERIES.put(CONTAINER, "INSERT INTO %sprefix%container (time, %user%, wid, x, y, z, type, data, amount, metadata, action, rolled_back) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(ITEM, "INSERT INTO %sprefix%item (time, %user%, wid, x, y, z, type, data, amount, action, rolled_back) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(WORLD, "INSERT INTO %sprefix%world (id, world) VALUES (?, ?)");
        SQL_QUERIES.put(CHAT, "INSERT INTO %sprefix%chat (time, %user%, wid, x, y, z, message) VALUES (?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(COMMAND, "INSERT INTO %sprefix%command (time, %user%, wid, x, y, z, message) VALUES (?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(SESSION, "INSERT INTO %sprefix%session (time, %user%, wid, x, y, z, action) VALUES (?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(ENTITY, "INSERT INTO %sprefix%entity (time, data) VALUES (?, ?)");
        SQL_QUERIES.put(MATERIAL, "INSERT INTO %sprefix%material_map (id, material) VALUES (?, ?)");
        SQL_QUERIES.put(ART, "INSERT INTO %sprefix%art_map (id, art) VALUES (?, ?)");
        SQL_QUERIES.put(ENTITY_MAP, "INSERT INTO %sprefix%entity_map (id, entity) VALUES (?, ?)");
        SQL_QUERIES.put(BLOCKDATA, "INSERT INTO %sprefix%blockdata_map (id, data_hash, data) VALUES (?, ?, ?)");
        SQL_QUERIES.put(ENTITY_CONTAINER, "INSERT INTO %sprefix%entity_container (time, %user%, entity_spawn_rowid, wid, x, y, z, type, data, amount, metadata, action, rolled_back) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
        SQL_QUERIES.put(ENTITY_INTERACTION, "INSERT INTO %sprefix%entity_interaction (time, %user%, entity_spawn_rowid, wid, x, y, z, type, action, metadata, rolled_back) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
    }

    public static void setMultiInt(PreparedStatement statement, int value, int count) {
        try {
            for (int i = 1; i <= count; i++) {
                statement.setInt(i, value);
            }
        }
        catch (Exception e) {
            DatabaseFailures.reportDatabaseFailure(e);
        }
    }

    public static boolean hasReturningKeys() {
        return hasReturningKeys(ConfigHandler.databaseType);
    }

    public static boolean hasReturningKeys(DatabaseType databaseType) {
        DatabaseType resolved = databaseType != null ? databaseType : DatabaseType.SQLITE;
        return resolved.isDuckDB() || (resolved.isSQLite() && ConfigHandler.SERVER_VERSION >= 20);
    }

    public static DatabaseType resolveDatabaseType(Connection connection) {
        if (connection != null) {
            try {
                DatabaseMetaData metadata = connection.getMetaData();
                if (metadata != null) {
                    DatabaseType matched = matchDatabaseType(metadata.getDatabaseProductName());
                    if (matched != null) {
                        return matched;
                    }
                    matched = matchDatabaseType(metadata.getURL());
                    if (matched != null) {
                        return matched;
                    }
                    matched = matchDatabaseType(metadata.getDriverName());
                    if (matched != null) {
                        return matched;
                    }
                }
            }
            catch (SQLException ignored) {
            }
        }
        return ConfigHandler.databaseType != null ? ConfigHandler.databaseType : DatabaseType.SQLITE;
    }

    private static DatabaseType matchDatabaseType(String descriptor) {
        if (descriptor == null || descriptor.isEmpty()) {
            return null;
        }
        String lower = descriptor.toLowerCase(Locale.ROOT);
        if (lower.contains("duckdb")) {
            return DatabaseType.DUCKDB;
        }
        if (lower.contains("clickhouse")) {
            return DatabaseType.CLICKHOUSE;
        }
        if (lower.contains("sqlite")) {
            return DatabaseType.SQLITE;
        }
        if (lower.contains("mysql") || lower.contains("mariadb")) {
            return DatabaseType.MYSQL;
        }
        return null;
    }

    public static void performRolledBackUpdateChecked(Statement statement, int rolledBack, List<Long> rowIds, int table) throws SQLException {
        String tableName = getRolledBackTableName(table);
        int listSize = rowIds.size();
        int batchSize = getRolledBackUpdateBatchSize();
        for (int startIndex = 0; startIndex < listSize; startIndex += batchSize) {
            int endIndex = Math.min(startIndex + batchSize, listSize);
            StringBuilder rowIdsSql = new StringBuilder();
            for (int index = startIndex; index < endIndex; index++) {
                if (index > startIndex) {
                    rowIdsSql.append(',');
                }
                rowIdsSql.append(rowIds.get(index).longValue());
            }

            String where = "rowid IN(" + rowIdsSql + ")";
            int expected = endIndex - startIndex;
            int updated = statement.executeUpdate("UPDATE " + ConfigHandler.prefix + tableName + " SET rolled_back='" + rolledBack + "' WHERE " + where);
            if (updated == expected) {
                continue;
            }

            try (ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM " + ConfigHandler.prefix + tableName + " WHERE " + where + " AND rolled_back='" + rolledBack + "'")) {
                if (resultSet.next() && resultSet.getInt(1) == expected) {
                    continue;
                }
            }
            throw new SQLException("Expected " + expected + " rolled-back row updates in " + tableName + ", updated " + updated);
        }
    }

    private static int getRolledBackUpdateBatchSize() {
        return ConfigHandler.databaseType.isDuckDB() ? DUCKDB_ROLLED_BACK_UPDATE_BATCH_SIZE : ROLLED_BACK_UPDATE_BATCH_SIZE;
    }

    private static String getRolledBackTableName(int table) {
        if (table == RollbackUpdateTargets.SIGN) {
            return "sign";
        }
        if (table == RollbackUpdateTargets.ENTITY_CONTAINER) {
            return "entity_container";
        }
        if (RollbackUpdateTargets.updatesContainerTable(table)) {
            return "container";
        }
        if (RollbackUpdateTargets.updatesItemTable(table)) {
            return "item";
        }
        return "block";
    }

    public static PreparedStatement prepareStatement(Connection connection, int type, boolean keys) {
        PreparedStatement preparedStatement = null;
        try {
            String query = SQL_QUERIES.get(type);
            if (query != null) {
                DatabaseType databaseType = resolveDatabaseType(connection);
                query = query.replace("%sprefix%", ConfigHandler.prefix);
                query = query.replace("%user%", databaseType.getUserColumn());
                preparedStatement = prepareStatement(connection, query, keys);
            }
        }
        catch (Exception e) {
            DatabaseFailures.reportDatabaseFailure(e);
        }

        return preparedStatement;
    }

    public static PreparedStatement prepareStatement(Connection connection, String query, boolean keys) {
        PreparedStatement preparedStatement = null;
        try {
            if (query == null) {
                return null;
            }
            DatabaseType databaseType = resolveDatabaseType(connection);
            String rewrittenQuery = DatabaseSqlDialect.rewrite(query, databaseType);
            if (keys) {
                if (hasReturningKeys(databaseType)) {
                    preparedStatement = connection.prepareStatement(rewrittenQuery + " RETURNING rowid");
                }
                else {
                    preparedStatement = connection.prepareStatement(rewrittenQuery, Statement.RETURN_GENERATED_KEYS);
                }
            }
            else {
                preparedStatement = connection.prepareStatement(rewrittenQuery);
            }
        }
        catch (Exception e) {
            DatabaseFailures.reportDatabaseFailure(e);
        }

        return preparedStatement;
    }
}
