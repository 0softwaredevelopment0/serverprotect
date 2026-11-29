package net.serverprotect.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.serverprotect.database.DatabaseType;

class ConfigMigrationTest {

    @Test
    void convertsLegacyConfigToToml() throws Exception {
        String legacy = "# ServerProtect Config\n\ndatabase-type: duckdb\nduckdb-memory-limit: 512MB\n"
                + "duckdb-threads: 3\nauto-purge: false\nauto-purge-time: 03:30\nmysql-password: \"\"\n"
                + "mysql-host: 127.0.0.1 # local\nclickhouse-password: p#ss\n";

        String toml = ConfigMigration.convert(legacy.getBytes(StandardCharsets.UTF_8));

        assertTrue(toml.contains("database-type = \"duckdb\""));
        assertTrue(toml.contains("duckdb-threads = 3"));
        assertTrue(toml.contains("auto-purge = false"));
        assertTrue(toml.contains("auto-purge-time = \"03:30\""));
        assertTrue(toml.contains("mysql-host = \"127.0.0.1\" # local"));

        Map<String, String> values = new LinkedHashMap<>();
        ConfigFile.load(new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)), values, false);

        assertEquals("duckdb", values.get("database-type"));
        assertEquals("512MB", values.get("duckdb-memory-limit"));
        assertEquals("3", values.get("duckdb-threads"));
        assertEquals("false", values.get("auto-purge"));
        assertEquals("03:30", values.get("auto-purge-time"));
        assertEquals("", values.get("mysql-password"));
        assertEquals("127.0.0.1", values.get("mysql-host"));
        assertEquals("p#ss", values.get("clickhouse-password"));
    }

    @Test
    void convertsLanguageValuesAndEscapes() throws Exception {
        String legacy = "# ServerProtect Language File (en)\n\n"
                + "CHECK_CONFIG: \"Please check config.yml\"\n"
                + "COMMAND_NOT_FOUND: \"Command \\\"{0}\\\" not found.\"\n"
                + "MULTILINE: \"line1\\nline2\"\n";

        String toml = ConfigMigration.convert(legacy.getBytes(StandardCharsets.UTF_8));

        Map<String, String> values = new LinkedHashMap<>();
        ConfigFile.load(new ByteArrayInputStream(toml.getBytes(StandardCharsets.UTF_8)), values, true);

        assertEquals("Please check config.yml", values.get("CHECK_CONFIG"));
        assertEquals("Command \"{0}\" not found.", values.get("COMMAND_NOT_FOUND"));
        assertEquals("line1\nline2", values.get("MULTILINE"));
    }

    @Test
    void keepsExistingTomlUnchanged() {
        String toml = "database-type = \"duckdb\"\nblock-place = true\n";
        assertEquals(toml, ConfigMigration.convert(toml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void databaseTypeUpdateWritesQuotedToml() throws Exception {
        Method method = DatabaseConfigWriter.class.getDeclaredMethod("updateDatabaseType", byte[].class, DatabaseType.class);
        method.setAccessible(true);

        String config = "# ServerProtect Config\n\ndatabase-type = \"duckdb\"\nuse-mysql = false # legacy\n";
        String updated = new String((byte[]) method.invoke(null, config.getBytes(StandardCharsets.UTF_8), DatabaseType.MYSQL), StandardCharsets.UTF_8);

        assertTrue(updated.contains("database-type = \"mysql\""));
        assertTrue(updated.contains("use-mysql = true # legacy"));

        String missing = "table-prefix = \"co_\"\n";
        String appended = new String((byte[]) method.invoke(null, missing.getBytes(StandardCharsets.UTF_8), DatabaseType.SQLITE), StandardCharsets.UTF_8);
        assertTrue(appended.contains("database-type = \"sqlite\""));
        assertFalse(appended.contains("database-type = sqlite"));
    }
}
