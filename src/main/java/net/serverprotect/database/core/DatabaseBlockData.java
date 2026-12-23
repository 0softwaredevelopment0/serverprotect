package net.serverprotect.database.core;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.function.IntSupplier;

import net.serverprotect.database.DatabaseMappingCache;
import net.serverprotect.database.DatabaseType;

/**
 * Resolves and inserts blockdata_map identifiers.
 */
public final class DatabaseBlockData {

    private DatabaseBlockData() {
        throw new IllegalStateException("Database class");
    }
    public static Integer findBlockDataId(Connection connection, String prefix, String dataHash, String data) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        if (data == null) {
            return null;
        }
        String table = (prefix == null ? "" : prefix) + "blockdata_map";
        if (dataHash != null) {
            String hashedQuery = "SELECT id FROM " + table + " WHERE data_hash = ? AND data = ? ORDER BY id ASC LIMIT 1";
            try (PreparedStatement statement = connection.prepareStatement(hashedQuery)) {
                statement.setString(1, dataHash);
                statement.setString(2, data);
                try (ResultSet resultSet = statement.executeQuery()) {
                    if (resultSet != null && resultSet.next()) {
                        int id = resultSet.getInt(1);
                        if (!resultSet.wasNull() && id > 0) {
                            return id;
                        }
                    }
                }
            }
        }

        String legacyQuery = "SELECT id FROM " + table + " WHERE data_hash IS NULL AND data = ? ORDER BY id ASC LIMIT 1";
        try (PreparedStatement statement = connection.prepareStatement(legacyQuery)) {
            statement.setString(1, data);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet != null && resultSet.next()) {
                    int id = resultSet.getInt(1);
                    if (!resultSet.wasNull() && id > 0) {
                        return id;
                    }
                }
            }
        }
        return null;
    }

    public static int insertBlockData(Connection connection, DatabaseType databaseType, String prefix, int id, String dataHash, String data) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(data, "data");
        if (id <= 0) {
            throw new IllegalArgumentException("blockdata_map id must be positive: " + id);
        }
        DatabaseType resolvedType = databaseType != null ? databaseType : DatabaseStatements.resolveDatabaseType(connection);
        String resolvedPrefix = prefix == null ? "" : prefix;
        String table = resolvedPrefix + "blockdata_map";

        if (resolvedType.isDuckDB() || (resolvedType.isSQLite() && DatabaseStatements.hasReturningKeys(resolvedType))) {
            String sql = "INSERT INTO " + table + " (id, data_hash, data) VALUES (?, ?, ?) ON CONFLICT (data_hash) DO NOTHING RETURNING rowid";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setInt(1, id);
                statement.setString(2, dataHash);
                statement.setString(3, data);
                try (ResultSet resultSet = statement.executeQuery()) {
                    if (resultSet != null && resultSet.next()) {
                        return id;
                    }
                }
            }
        }
        else if (resolvedType.isSQLite()) {
            String sql = "INSERT OR IGNORE INTO " + table + " (id, data_hash, data) VALUES (?, ?, ?)";
            try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                statement.setInt(1, id);
                statement.setString(2, dataHash);
                statement.setString(3, data);
                if (statement.executeUpdate() > 0) {
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (keys != null) {
                            keys.next();
                        }
                    }
                    return id;
                }
            }
        }
        else {
            String sql = "INSERT INTO " + table + " (id, data_hash, data) VALUES (?, ?, ?)";
            try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                statement.setInt(1, id);
                statement.setString(2, dataHash);
                statement.setString(3, data);
                if (statement.executeUpdate() > 0) {
                    try (ResultSet keys = statement.getGeneratedKeys()) {
                        if (keys != null) {
                            keys.next();
                        }
                    }
                    return id;
                }
            }
            catch (SQLException exception) {
                if (!DatabaseFailures.isUniqueConstraintViolation(exception)) {
                    throw exception;
                }
            }
        }

        Integer existing = findBlockDataId(connection, resolvedPrefix, dataHash, data);
        if (existing != null) {
            return existing.intValue();
        }
        throw new SQLException("Unable to resolve or insert blockdata_map row for hash " + dataHash);
    }

    public static int resolveOrInsertBlockDataId(Connection connection, DatabaseType databaseType, String prefix, String data, boolean create, IntSupplier idAllocator) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(data, "data");
        DatabaseType resolvedType = databaseType != null ? databaseType : DatabaseStatements.resolveDatabaseType(connection);
        String resolvedPrefix = prefix == null ? "" : prefix;
        String dataHash = DatabaseMappingCache.sha256Hex(data);
        Integer existing = findBlockDataId(connection, resolvedPrefix, dataHash, data);
        if (existing != null) {
            return existing.intValue();
        }
        if (!create) {
            return -1;
        }
        Objects.requireNonNull(idAllocator, "idAllocator");
        int candidateId = idAllocator.getAsInt();
        return insertBlockData(connection, resolvedType, resolvedPrefix, candidateId, dataHash, data);
    }
}
