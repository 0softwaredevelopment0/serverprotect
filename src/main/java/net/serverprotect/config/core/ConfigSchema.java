package net.serverprotect.config.core;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Schema metadata for config options: defaults, TOML comments, hidden keys, and value parsing helpers.
 */
public final class ConfigSchema {

    public static final String LINE_SEPARATOR = "\n";
    public static final int DEFAULT_LOOKUP_ROWS = 5;
    public static final int MIN_LOOKUP_ROWS = 1;
    public static final int MAX_LOOKUP_ROWS = 15;
    public static final String DEFAULT_FILE_HEADER = "# ServerProtect Config";
    public static final String DEFAULT_TAB_COMPLETION_ALL_USERS = "Every online players are affected";
    public static final String DEFAULT_PREFIX = "<dark_gray>[<dark_aqua>SP<dark_gray>]<reset> ";

    private static final Map<String, String[]> HEADERS = new HashMap<>();
    private static final Map<String, String> DEFAULT_VALUES = new LinkedHashMap<>();
    private static final Set<String> HIDDEN_KEYS = Set.of(
            "enable-ssl",
            "mysql-allow-public-key-retrieval",
            "disable-wal",
            "hover-events",
            "database-lock",
            "log-cancelled-chat",
            "hopper-filter-meta",
            "duplicate-suppression",
            "exclude-tnt",
            "network-debug",
            "unknown-logging",
            "maximum-pool-size",
            "clickhouse-consumer-delay",
            "use-mysql",
            "duckdb-consumer-delay",
            "duckdb-file",
            "sqlite-database",
            "sqlite-file",
            "sqlite-checkpoint-interval-seconds",
            "auto-purge-time",
            "container-transactions",
            "player-usernames");

    static {
        DEFAULT_VALUES.put("database-type", "duckdb");
        DEFAULT_VALUES.put("table-prefix", "co_");
        DEFAULT_VALUES.put("mysql-host", "127.0.0.1");
        DEFAULT_VALUES.put("mysql-port", "3306");
        DEFAULT_VALUES.put("mysql-database", "database");
        DEFAULT_VALUES.put("mysql-username", "root");
        DEFAULT_VALUES.put("mysql-password", "");
        DEFAULT_VALUES.put("clickhouse-host", "127.0.0.1");
        DEFAULT_VALUES.put("clickhouse-port", "8123");
        DEFAULT_VALUES.put("clickhouse-database", "default");
        DEFAULT_VALUES.put("clickhouse-username", "default");
        DEFAULT_VALUES.put("clickhouse-password", "");
        DEFAULT_VALUES.put("clickhouse-tls", "false");
        DEFAULT_VALUES.put("duckdb-memory-limit", "512MB");
        DEFAULT_VALUES.put("duckdb-threads", "3");
        DEFAULT_VALUES.put("duckdb-max-temp-directory-size", "10GB");
        DEFAULT_VALUES.put("duckdb-version", "1.4.5.0");
        DEFAULT_VALUES.put("language", "en");
        DEFAULT_VALUES.put("prefix", DEFAULT_PREFIX);
        DEFAULT_VALUES.put("discord-link", "https://discord.com/invite/ASfVV3gCcM");
        DEFAULT_VALUES.put("auto-purge", "false");
        DEFAULT_VALUES.put("check-updates", "true");
        DEFAULT_VALUES.put("error-reporting", "true");
        DEFAULT_VALUES.put("api-enabled", "true");
        DEFAULT_VALUES.put("verbose", "true");
        DEFAULT_VALUES.put("default-radius", "10");
        DEFAULT_VALUES.put("max-radius", "100");
        DEFAULT_VALUES.put("lookup-rows", "5");
        DEFAULT_VALUES.put("tab-completion-all-users", DEFAULT_TAB_COMPLETION_ALL_USERS);
        DEFAULT_VALUES.put("rollback-items", "true");
        DEFAULT_VALUES.put("rollback-entities", "true");
        DEFAULT_VALUES.put("skip-generic-data", "true");
        DEFAULT_VALUES.put("block-place", "true");
        DEFAULT_VALUES.put("block-break", "true");
        DEFAULT_VALUES.put("natural-break", "true");
        DEFAULT_VALUES.put("block-movement", "true");
        DEFAULT_VALUES.put("pistons", "true");
        DEFAULT_VALUES.put("dispensers", "true");
        DEFAULT_VALUES.put("block-burn", "true");
        DEFAULT_VALUES.put("block-ignite", "true");
        DEFAULT_VALUES.put("fire-extinguish", "false");
        DEFAULT_VALUES.put("explosions", "true");
        DEFAULT_VALUES.put("entity-change", "true");
        DEFAULT_VALUES.put("entity-kills", "true");
        DEFAULT_VALUES.put("entity-spawns", "true");
        DEFAULT_VALUES.put("sign-text", "true");
        DEFAULT_VALUES.put("buckets", "true");
        DEFAULT_VALUES.put("leaf-decay", "true");
        DEFAULT_VALUES.put("tree-growth", "true");
        DEFAULT_VALUES.put("mushroom-growth", "true");
        DEFAULT_VALUES.put("vine-growth", "true");
        DEFAULT_VALUES.put("sculk-spread", "true");
        DEFAULT_VALUES.put("portals", "true");
        DEFAULT_VALUES.put("water-flow", "true");
        DEFAULT_VALUES.put("lava-flow", "true");
        DEFAULT_VALUES.put("liquid-tracking", "true");
        DEFAULT_VALUES.put("item-transactions", "true");
        DEFAULT_VALUES.put("item-drops", "true");
        DEFAULT_VALUES.put("item-pickups", "true");
        DEFAULT_VALUES.put("hopper-transactions", "true");
        DEFAULT_VALUES.put("player-interactions", "true");
        DEFAULT_VALUES.put("player-messages", "true");
        DEFAULT_VALUES.put("player-commands", "true");
        DEFAULT_VALUES.put("player-sessions", "true");
        DEFAULT_VALUES.put("username-changes", "true");
        DEFAULT_VALUES.put("worldedit", "true");

        HEADERS.put("database-type", new String[] { "# Database engine used by ServerProtect. Valid values are duckdb, clickhouse, sqlite, and mysql.", "# Run /co reload or restart the server after changing the database engine or connection target." });
        HEADERS.put("mysql-host", new String[] { "# Connection settings for MySQL." });
        HEADERS.put("clickhouse-host", new String[] { "# Connection settings for ClickHouse 26.1 or newer.", "# The configured database must already exist; ServerProtect creates its prefixed tables and views.", "# Multiple writers require database-lock disabled, the same version and prefix, separate data directories, and direct connections to one physical server.", "# Keep writer clocks synchronized; a shared prefix is one logical namespace for worlds and players.", "# Do not reassign usernames, and record UUID-bearing logins before UUID-less activity under a changed name.", "# Stop every writer before migration or purge; purge requires database-lock on the remaining server.", "# Replicated, distributed, and load-balanced independent ClickHouse nodes are unsupported." });
        HEADERS.put("duckdb-memory-limit", new String[] { "# Resource limits for the embedded DuckDB database.", "# The memory limit controls DuckDB's buffer manager; the temporary limit caps spill data and is not preallocated." });
        HEADERS.put("duckdb-version", new String[] { "# Version of the DuckDB JDBC driver downloaded by the plugin loader before startup.", "# Changing this requires a server restart." });
        HEADERS.put("language", new String[] { "# If modified, will automatically attempt to translate languages phrases.", "# List of language codes: https://serverprotect.net/languages/" });
        HEADERS.put("prefix", new String[] { "# Plugin message prefix. Supports color tags such as <dark_gray>, <dark_aqua>, <reset>, and & color codes." });
        HEADERS.put("discord-link", new String[] { "# Discord invite link shown in the status command and the startup message." });
        HEADERS.put("auto-purge", new String[] { "# Automatically purge data older than the configured time.", "# Examples: 30d, 12w, 6mo. Set to false to disable." });
        HEADERS.put("check-updates", new String[] { "# If enabled, ServerProtect will check for updates when your server starts up.", "# If an update is available, you'll be notified via your server console.", });
        HEADERS.put("error-reporting", new String[] { "# Automatically sends errors to the plugin author." });
        HEADERS.put("api-enabled", new String[] { "# If enabled, other plugins will be able to utilize the ServerProtect API.", });
        HEADERS.put("verbose", new String[] { "# If enabled, extra data is displayed during rollbacks and restores.", "# Can be manually triggered by adding \"#verbose\" to your rollback command." });
        HEADERS.put("default-radius", new String[] { "# If no radius is specified in a rollback or restore, this value will be", "# used as the radius. Set to \"0\" to disable automatically adding a radius." });
        HEADERS.put("max-radius", new String[] { "# The maximum radius that can be used in a command. Set to \"0\" to disable.", "# To run a rollback or restore without a radius, you can use \"-r #global\"." });
        HEADERS.put("lookup-rows", new String[] { "# Default number of lookup rows per page (min 1, max 15)." });
        HEADERS.put("tab-completion-all-users", new String[] { "# Message suggested by tab completion after a comma when every online player is already listed." });
        HEADERS.put("rollback-items", new String[] { "# If enabled, items taken from containers (etc) will be included in rollbacks." });
        HEADERS.put("rollback-entities", new String[] { "# If enabled, entity kills and player-attributed entity spawns will be included in rollbacks." });
        HEADERS.put("skip-generic-data", new String[] { "# If enabled, generic data, like zombies burning in daylight, won't be logged." });
        HEADERS.put("block-place", new String[] { "# Logs blocks placed by players." });
        HEADERS.put("block-break", new String[] { "# Logs blocks broken by players." });
        HEADERS.put("natural-break", new String[] { "# Logs blocks that break off of other blocks; for example, a sign or torch", "# falling off of a dirt block that a player breaks. This is required for", "# beds/doors to properly rollback." });
        HEADERS.put("block-movement", new String[] { "# Properly track block movement, such as sand or gravel falling." });
        HEADERS.put("pistons", new String[] { "# Properly track blocks moved by pistons." });
        HEADERS.put("dispensers", new String[] { "# Logs block placement and removal events caused by dispensers." });
        HEADERS.put("block-burn", new String[] { "# Logs blocks that burn up in a fire." });
        HEADERS.put("block-ignite", new String[] { "# Logs when a block naturally ignites, such as from fire spreading." });
        HEADERS.put("fire-extinguish", new String[] { "# Logs when fire naturally extinguishes." });
        HEADERS.put("explosions", new String[] { "# Logs explosions, such as TNT and Creepers." });
        HEADERS.put("entity-change", new String[] { "# Track when an entity changes a block, such as an Enderman destroying blocks." });
        HEADERS.put("entity-kills", new String[] { "# Logs killed entities, such as killed cows and enderman." });
        HEADERS.put("entity-spawns", new String[] { "# Logs entities placed or spawned by players, such as boats and spawn-egg mobs." });
        HEADERS.put("sign-text", new String[] { "# Logs text on signs. If disabled, signs will be blank when rolled back." });
        HEADERS.put("buckets", new String[] { "# Logs lava and water sources placed/removed by players who are using buckets." });
        HEADERS.put("leaf-decay", new String[] { "# Logs natural tree leaf decay." });
        HEADERS.put("tree-growth", new String[] { "# Logs tree growth. Trees are linked to the player who planted the sapling." });
        HEADERS.put("mushroom-growth", new String[] { "# Logs mushroom growth." });
        HEADERS.put("vine-growth", new String[] { "# Logs natural vine growth." });
        HEADERS.put("sculk-spread", new String[] { "# Logs the spread of sculk blocks from sculk catalysts." });
        HEADERS.put("portals", new String[] { "# Logs when portals such as Nether portals generate naturally." });
        HEADERS.put("water-flow", new String[] { "# Logs water flow. If water destroys other blocks, such as torches,", "# this allows it to be properly rolled back." });
        HEADERS.put("lava-flow", new String[] { "# Logs lava flow. If lava destroys other blocks, such as torches,", "# this allows it to be properly rolled back." });
        HEADERS.put("liquid-tracking", new String[] { "# Allows liquid to be properly tracked and linked to players.", "# For example, if a player places water which flows and destroys torches,", "# it can all be properly restored by rolling back that single player." });
        HEADERS.put("item-transactions", new String[] { "# Track item transactions, such as when a player takes items from", "# a chest, furnace, or dispenser." });
        HEADERS.put("item-drops", new String[] { "# Logs items dropped by players." });
        HEADERS.put("item-pickups", new String[] { "# Logs items picked up by players." });
        HEADERS.put("hopper-transactions", new String[] { "# Track all hopper transactions, such as when a hopper removes items from a", "# chest, furnace, or dispenser." });
        HEADERS.put("player-interactions", new String[] { "# Track player interactions, such as when a player opens a door, presses", "# a button, or opens a chest. Player interactions can't be rolled back." });
        HEADERS.put("player-messages", new String[] { "# Logs messages that players send in the chat." });
        HEADERS.put("player-commands", new String[] { "# Logs all commands used by players." });
        HEADERS.put("player-sessions", new String[] { "# Logs the logins and logouts of players." });
        HEADERS.put("username-changes", new String[] { "# Logs when a player changes their Minecraft username." });
        HEADERS.put("worldedit", new String[] { "# Logs changes made via the plugin \"WorldEdit\" if it's in use on your server." });
    }

    private ConfigSchema() {
        throw new IllegalStateException("Config class");
    }

    public static String defaultValue(final String key) {
        return DEFAULT_VALUES.get(key);
    }

    public static String[] header(final String key) {
        return HEADERS.get(key);
    }

    public static Map<String, String> defaults() {
        return Collections.unmodifiableMap(DEFAULT_VALUES);
    }

    public static Set<String> usedKeys() {
        final Set<String> keys = new LinkedHashSet<>(DEFAULT_VALUES.size() + HIDDEN_KEYS.size());
        for (final String key : DEFAULT_VALUES.keySet()) {
            keys.add(normalizeKey(key));
        }
        for (final String key : HIDDEN_KEYS) {
            keys.add(normalizeKey(key));
        }
        return Collections.unmodifiableSet(keys);
    }

    public static String normalizeKey(final String key) {
        return key == null ? "" : key.strip().toLowerCase(Locale.ROOT);
    }

    public static String normalizeWorldKey(final String key) {
        return normalizeKey(key);
    }

    public static boolean isBlank(final String value) {
        return value == null || value.isBlank();
    }

    public static boolean parseBoolean(final String raw, final boolean defaultValue) {
        if (isBlank(raw)) {
            return defaultValue;
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        return normalized.equals("true")
                || normalized.equals("t")
                || normalized.equals("1")
                || normalized.equals("yes")
                || normalized.equals("y");
    }

    public static int clampLookupRows(final int rows) {
        return Math.max(MIN_LOOKUP_ROWS, Math.min(MAX_LOOKUP_ROWS, rows));
    }
}
