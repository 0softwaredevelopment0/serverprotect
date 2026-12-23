package net.serverprotect.config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.bukkit.World;

import net.serverprotect.config.core.ConfigLoader;
import net.serverprotect.config.core.ConfigOptionsWriter;
import net.serverprotect.config.core.ConfigRegistry;
import net.serverprotect.config.core.ConfigSchema;

public class Config {

    public static final String LINE_SEPARATOR = ConfigSchema.LINE_SEPARATOR;
    public static final int DEFAULT_LOOKUP_ROWS = ConfigSchema.DEFAULT_LOOKUP_ROWS;
    public static final int MIN_LOOKUP_ROWS = ConfigSchema.MIN_LOOKUP_ROWS;
    public static final int MAX_LOOKUP_ROWS = ConfigSchema.MAX_LOOKUP_ROWS;

    private final HashMap<String, String> config;
    private Config defaults;

    public volatile String DATABASE_TYPE;
    public String CLICKHOUSE_HOST;
    public String CLICKHOUSE_DATABASE;
    public String CLICKHOUSE_USERNAME;
    public String CLICKHOUSE_PASSWORD;
    public String DUCKDB_MEMORY_LIMIT;
    public String DUCKDB_MAX_TEMP_DIRECTORY_SIZE;
    public String DUCKDB_VERSION;
    public String DUCKDB_FILE = "database.duckdb";
    public String SQLITE_DATABASE;
    public String SQLITE_FILE;
    public volatile String PREFIX;
    public String MYSQL_HOST;
    public String MYSQL_DATABASE;
    public String MYSQL_USERNAME;
    public String MYSQL_PASSWORD;
    public String LANGUAGE;
    public String MESSAGE_PREFIX = ConfigSchema.DEFAULT_PREFIX;
    public String DISCORD_LINK;
    public String TAB_COMPLETION_ALL_USERS = ConfigSchema.DEFAULT_TAB_COMPLETION_ALL_USERS;
    public String AUTO_PURGE;
    public String AUTO_PURGE_TIME;
    public boolean ENABLE_SSL;
    public boolean MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL;
    public boolean CLICKHOUSE_TLS;
    public boolean DISABLE_WAL;
    public boolean HOVER_EVENTS;
    public boolean DATABASE_LOCK;
    public boolean LOG_CANCELLED_CHAT;
    public boolean HOPPER_FILTER_META;
    public boolean DUPLICATE_SUPPRESSION;
    public boolean EXCLUDE_TNT;
    public boolean NETWORK_DEBUG;
    public volatile boolean MYSQL;
    public boolean CHECK_UPDATES;
    public boolean ERROR_REPORTING;
    public boolean API_ENABLED;
    public boolean VERBOSE;
    public boolean ROLLBACK_ITEMS;
    public boolean ROLLBACK_ENTITIES;
    public boolean SKIP_GENERIC_DATA;
    public boolean BLOCK_PLACE;
    public boolean BLOCK_BREAK;
    public boolean NATURAL_BREAK;
    public boolean BLOCK_MOVEMENT;
    public boolean PISTONS;
    public boolean DISPENSERS;
    public boolean BLOCK_BURN;
    public boolean BLOCK_IGNITE;
    public boolean FIRE_EXTINGUISH;
    public boolean EXPLOSIONS;
    public boolean ENTITY_CHANGE;
    public boolean ENTITY_KILLS;
    public boolean ENTITY_SPAWNS;
    public boolean SIGN_TEXT;
    public boolean BUCKETS;
    public boolean LEAF_DECAY;
    public boolean TREE_GROWTH;
    public boolean MUSHROOM_GROWTH;
    public boolean VINE_GROWTH;
    public boolean SCULK_SPREAD;
    public boolean PORTALS;
    public boolean WATER_FLOW;
    public boolean LAVA_FLOW;
    public boolean LIQUID_TRACKING;
    public boolean ITEM_TRANSACTIONS;
    public boolean CONTAINER_TRANSACTIONS;
    public boolean ITEM_DROPS;
    public boolean ITEM_PICKUPS;
    public boolean HOPPER_TRANSACTIONS;
    public boolean PLAYER_INTERACTIONS;
    public boolean PLAYER_MESSAGES;
    public boolean PLAYER_COMMANDS;
    public boolean PLAYER_SESSIONS;
    public boolean UNKNOWN_LOGGING;
    public boolean USERNAME_CHANGES;
    public boolean PLAYER_USERNAMES;
    public boolean WORLDEDIT;
    public int MAXIMUM_POOL_SIZE;
    public int CLICKHOUSE_PORT;
    public int CLICKHOUSE_CONSUMER_DELAY = 2500;
    public int DUCKDB_CONSUMER_DELAY = 2500;
    public int MYSQL_PORT;
    public int DEFAULT_RADIUS;
    public int DUCKDB_THREADS;
    public int MAX_RADIUS;
    public int LOOKUP_ROWS;
    public int SQLITE_CHECKPOINT_INTERVAL_SECONDS = 30;

    private void readValues() {
        this.ENABLE_SSL = this.getBoolean("enable-ssl", false);
        this.MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL = this.getBoolean("mysql-allow-public-key-retrieval", false);
        this.DISABLE_WAL = this.getBoolean("disable-wal", false);
        this.HOVER_EVENTS = this.getBoolean("hover-events", true);
        this.DATABASE_LOCK = this.getBoolean("database-lock", true);
        this.LOG_CANCELLED_CHAT = this.getBoolean("log-cancelled-chat", true);
        this.HOPPER_FILTER_META = this.getBoolean("hopper-filter-meta", false);
        this.DUPLICATE_SUPPRESSION = this.getBoolean("duplicate-suppression", true);
        this.EXCLUDE_TNT = this.getBoolean("exclude-tnt", false);
        this.NETWORK_DEBUG = this.getBoolean("network-debug", false);
        this.UNKNOWN_LOGGING = this.getBoolean("unknown-logging", false);
        this.MAXIMUM_POOL_SIZE = this.getInt("maximum-pool-size", 10);
        this.DATABASE_TYPE = this.getString("database-type");
        this.CLICKHOUSE_HOST = this.getString("clickhouse-host");
        int clickHousePort = this.getInt("clickhouse-port", 8123);
        this.CLICKHOUSE_PORT = (clickHousePort < 1 || clickHousePort > 65535) ? 8123 : clickHousePort;
        this.CLICKHOUSE_CONSUMER_DELAY = Math.min(5000,
                Math.max(250, this.getInt("clickhouse-consumer-delay", 2500)));
        this.CLICKHOUSE_DATABASE = this.getString("clickhouse-database");
        this.CLICKHOUSE_USERNAME = this.getCredentialString("clickhouse-username");
        this.CLICKHOUSE_PASSWORD = this.getCredentialString("clickhouse-password");
        this.CLICKHOUSE_TLS = this.getBoolean("clickhouse-tls");
        this.MYSQL = this.getBoolean("use-mysql");
        this.PREFIX = this.getString("table-prefix");
        this.MYSQL_HOST = this.getString("mysql-host");
        int mysqlPort = this.getInt("mysql-port", 3306);
        this.MYSQL_PORT = (mysqlPort < 1 || mysqlPort > 65535) ? 3306 : mysqlPort;
        this.MYSQL_DATABASE = this.getString("mysql-database");
        this.MYSQL_USERNAME = this.getCredentialString("mysql-username");
        this.MYSQL_PASSWORD = this.getCredentialString("mysql-password");
        this.DUCKDB_MEMORY_LIMIT = this.getString("duckdb-memory-limit");
        this.DUCKDB_THREADS = this.getInt("duckdb-threads", 3);
        this.DUCKDB_MAX_TEMP_DIRECTORY_SIZE = this.getString("duckdb-max-temp-directory-size");
        this.DUCKDB_VERSION = this.getString("duckdb-version");
        this.DUCKDB_CONSUMER_DELAY = Math.min(5000,
                Math.max(500, this.getInt("duckdb-consumer-delay", 2500)));
        this.DUCKDB_FILE = this.getString("duckdb-file", "database.duckdb");
        this.SQLITE_DATABASE = this.getString("sqlite-database");
        this.SQLITE_FILE = this.getStringAny("", "sqlite-file", "sqlite-database");
        this.SQLITE_CHECKPOINT_INTERVAL_SECONDS = Math.max(0,
                this.getInt("sqlite-checkpoint-interval-seconds", 30));
        this.LANGUAGE = this.getString("language");
        this.MESSAGE_PREFIX = this.getStringPreservingWhitespace("prefix", ConfigSchema.DEFAULT_PREFIX);
        String discordLink = this.getString("discord-link").trim();
        this.DISCORD_LINK = discordLink.isEmpty() ? ConfigSchema.defaultValue("discord-link") : discordLink;
        this.AUTO_PURGE = this.getString("auto-purge");
        this.AUTO_PURGE_TIME = this.getString("auto-purge-time");
        this.CHECK_UPDATES = this.getBoolean("check-updates");
        this.ERROR_REPORTING = this.getBoolean("error-reporting");
        this.API_ENABLED = this.getBoolean("api-enabled");
        this.VERBOSE = this.getBoolean("verbose");
        this.DEFAULT_RADIUS = this.getInt("default-radius");
        this.MAX_RADIUS = this.getInt("max-radius");
        this.LOOKUP_ROWS = clampLookupRows(this.getInt("lookup-rows", DEFAULT_LOOKUP_ROWS));
        this.TAB_COMPLETION_ALL_USERS = this.getString("tab-completion-all-users", ConfigSchema.DEFAULT_TAB_COMPLETION_ALL_USERS);
        this.ROLLBACK_ITEMS = this.getBoolean("rollback-items");
        this.ROLLBACK_ENTITIES = this.getBoolean("rollback-entities");
        this.SKIP_GENERIC_DATA = this.getBoolean("skip-generic-data");
        this.BLOCK_PLACE = this.getBoolean("block-place");
        this.BLOCK_BREAK = this.getBoolean("block-break");
        this.NATURAL_BREAK = this.getBoolean("natural-break");
        this.BLOCK_MOVEMENT = this.getBoolean("block-movement");
        this.PISTONS = this.getBoolean("pistons");
        this.DISPENSERS = this.getBoolean("dispensers");
        this.BLOCK_BURN = this.getBoolean("block-burn");
        this.BLOCK_IGNITE = this.getBoolean("block-ignite");
        this.FIRE_EXTINGUISH = this.getBoolean("fire-extinguish");
        this.EXPLOSIONS = this.getBoolean("explosions");
        this.ENTITY_CHANGE = this.getBoolean("entity-change");
        this.ENTITY_KILLS = this.getBoolean("entity-kills");
        this.ENTITY_SPAWNS = this.getBoolean("entity-spawns");
        this.SIGN_TEXT = this.getBoolean("sign-text");
        this.BUCKETS = this.getBoolean("buckets");
        this.LEAF_DECAY = this.getBoolean("leaf-decay");
        this.TREE_GROWTH = this.getBoolean("tree-growth");
        this.MUSHROOM_GROWTH = this.getBoolean("mushroom-growth");
        this.VINE_GROWTH = this.getBoolean("vine-growth");
        this.SCULK_SPREAD = this.getBoolean("sculk-spread");
        this.PORTALS = this.getBoolean("portals");
        this.WATER_FLOW = this.getBoolean("water-flow");
        this.LAVA_FLOW = this.getBoolean("lava-flow");
        this.LIQUID_TRACKING = this.getBoolean("liquid-tracking");
        this.ITEM_TRANSACTIONS = this.getBoolean("item-transactions");
        this.CONTAINER_TRANSACTIONS = this.getBooleanAny(true, "container-transactions", "item-transactions");
        this.ITEM_DROPS = this.getBoolean("item-drops");
        this.ITEM_PICKUPS = this.getBoolean("item-pickups");
        this.HOPPER_TRANSACTIONS = this.getBoolean("hopper-transactions");
        this.PLAYER_INTERACTIONS = this.getBoolean("player-interactions");
        this.PLAYER_MESSAGES = this.getBoolean("player-messages");
        this.PLAYER_COMMANDS = this.getBoolean("player-commands");
        this.PLAYER_SESSIONS = this.getBoolean("player-sessions");
        this.PLAYER_USERNAMES = this.getBooleanAny(true, "player-usernames", "username-changes");
        this.USERNAME_CHANGES = this.PLAYER_USERNAMES;
        this.WORLDEDIT = this.getBoolean("worldedit");
    }

    public static void init() throws IOException {
        ConfigLoader.init();
    }

    public static Config getGlobal() {
        return ConfigRegistry.getGlobal();
    }

    public static Set<String> usedKeys() {
        return ConfigSchema.usedKeys();
    }

    public String getRawOption(final String key) {
        return this.config.get(ConfigSchema.normalizeKey(key));
    }

    // returns a world specific config if it exists, otherwise the global config
    public static Config getConfig(final World world) {
        return ConfigRegistry.getConfig(world);
    }

    public static int clampLookupRows(final int rows) {
        return ConfigSchema.clampLookupRows(rows);
    }

    public int lookupRowsPerPage() {
        if (this.LOOKUP_ROWS <= 0) {
            return DEFAULT_LOOKUP_ROWS;
        }
        return Math.max(MIN_LOOKUP_ROWS, Math.min(MAX_LOOKUP_ROWS, this.LOOKUP_ROWS));
    }

    public static int lookupRows(final Config config) {
        if (config == null || config.LOOKUP_ROWS <= 0) {
            return DEFAULT_LOOKUP_ROWS;
        }
        return clampLookupRows(config.LOOKUP_ROWS);
    }

    public static int lookupRows(final World world) {
        Config config = world != null ? getConfig(world) : null;
        if (config == null) {
            config = getGlobal();
        }
        return lookupRows(config);
    }

    public static Config getConfig(final String worldName) {
        return ConfigRegistry.getConfig(worldName);
    }

    public Config() {
        this.config = new LinkedHashMap<>();
    }

    public void setDefaults(final Config defaults) {
        this.defaults = defaults;
    }

    private String getOwnExactConfigured(final String normalizedKey) {
        final String configured = this.config.get(normalizedKey);
        return (configured == null || configured.isEmpty()) ? null : configured;
    }

    private String getExactConfigured(final String normalizedKey) {
        final String configured = this.getOwnExactConfigured(normalizedKey);
        if (configured != null) {
            return configured;
        }
        return this.defaults != null ? this.defaults.getExactConfigured(normalizedKey) : null;
    }

    private String getCredentialString(final String key) {
        final String normalizedKey = ConfigSchema.normalizeKey(key);
        final String configured = this.getExactConfigured(normalizedKey);
        if (configured != null) {
            return configured;
        }
        final String defaultValue = ConfigSchema.defaultValue(normalizedKey);
        return defaultValue != null ? defaultValue : "";
    }

    private String getOwnConfigured(final String normalizedKey) {
        final String configured = this.config.get(normalizedKey);
        return ConfigSchema.isBlank(configured) ? null : configured;
    }

    private String getConfigured(final String normalizedKey) {
        final String configured = this.getOwnConfigured(normalizedKey);
        if (configured != null) {
            return configured;
        }
        return this.defaults != null ? this.defaults.getConfigured(normalizedKey) : null;
    }

    private String getAnyConfigured(final String primary, final String... aliases) {
        final String primaryConfigured = this.getOwnConfigured(primary);
        if (primaryConfigured != null) {
            return primaryConfigured;
        }
        if (aliases != null) {
            for (final String alias : aliases) {
                final String aliasConfigured = this.getOwnConfigured(ConfigSchema.normalizeKey(alias));
                if (aliasConfigured != null) {
                    return aliasConfigured;
                }
            }
        }
        return this.defaults != null ? this.defaults.getAnyConfigured(primary, aliases) : null;
    }

    private String get(final String key) {
        final String normalizedKey = ConfigSchema.normalizeKey(key);
        final String configured = this.getConfigured(normalizedKey);
        return configured != null ? configured : ConfigSchema.defaultValue(normalizedKey);
    }

    private boolean getBoolean(final String key) {
        return ConfigSchema.parseBoolean(this.get(key), false);
    }

    private boolean getBoolean(final String key, final boolean dfl) {
        return ConfigSchema.parseBoolean(this.get(key), dfl);
    }

    private boolean getBooleanAny(final boolean dfl, final String primaryKey, final String... aliases) {
        final String primary = ConfigSchema.normalizeKey(primaryKey);
        final String configured = this.getAnyConfigured(primary, aliases);
        if (configured != null) {
            return ConfigSchema.parseBoolean(configured, dfl);
        }
        final String primaryDefault = ConfigSchema.defaultValue(primary);
        if (!ConfigSchema.isBlank(primaryDefault)) {
            return ConfigSchema.parseBoolean(primaryDefault, dfl);
        }
        if (aliases != null) {
            for (final String alias : aliases) {
                final String aliasDefault = ConfigSchema.defaultValue(ConfigSchema.normalizeKey(alias));
                if (!ConfigSchema.isBlank(aliasDefault)) {
                    return ConfigSchema.parseBoolean(aliasDefault, dfl);
                }
            }
        }
        return dfl;
    }

    private int getInt(final String key) {
        return this.getInt(key, 0);
    }

    private int getInt(final String key, final int dfl) {
        String configured = this.get(key);

        if (configured == null) {
            return dfl;
        }

        String trimmed = configured.strip();
        if (trimmed.isEmpty()) {
            return dfl;
        }

        try {
            return Integer.parseInt(trimmed);
        }
        catch (NumberFormatException e) {
            return dfl;
        }
    }

    private String getString(final String key) {
        return this.getString(key, "");
    }

    private String getString(final String key, final String dfl) {
        final String configured = this.get(key);
        if (ConfigSchema.isBlank(configured)) {
            return dfl;
        }
        return configured.strip();
    }

    private String getStringPreservingWhitespace(final String key, final String dfl) {
        final String configured = this.get(key);
        if (ConfigSchema.isBlank(configured)) {
            return dfl;
        }
        return configured;
    }

    private String getStringAny(final String dfl, final String primaryKey, final String... aliases) {
        final String primary = ConfigSchema.normalizeKey(primaryKey);
        final String configured = this.getAnyConfigured(primary, aliases);
        if (configured != null) {
            return configured.strip();
        }
        final String primaryDefault = ConfigSchema.defaultValue(primary);
        if (!ConfigSchema.isBlank(primaryDefault)) {
            return primaryDefault.strip();
        }
        if (aliases != null) {
            for (final String alias : aliases) {
                final String aliasDefault = ConfigSchema.defaultValue(ConfigSchema.normalizeKey(alias));
                if (!ConfigSchema.isBlank(aliasDefault)) {
                    return aliasDefault.strip();
                }
            }
        }
        return dfl;
    }

    public void clearConfig() {
        this.config.clear();
    }

    public boolean hasOption(String key) {
        return this.config.containsKey(ConfigSchema.normalizeKey(key));
    }

    public void loadDefaults() {
        this.clearConfig();
        this.readValues();
    }

    public void load(final InputStream in) throws IOException {
        // if we fail reading, we will not corrupt our current config.
        final Map<String, String> newConfig = new LinkedHashMap<>(this.config.size());
        ConfigFile.load(in, newConfig, false);

        this.clearConfig();
        this.config.putAll(newConfig);

        this.readValues();
    }

    public void addMissingOptions(final File file) throws IOException {
        ConfigOptionsWriter.addMissingOptions(this, file);
    }
}
