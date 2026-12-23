package net.serverprotect.config.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.World;

import net.serverprotect.config.Config;

/**
 * Holds the active global config and the per-world config registry.
 */
public final class ConfigRegistry {

    private static final Map<String, Config> EXACT_CONFIG_BY_WORLD_NAME = new ConcurrentHashMap<>();
    private static final Map<String, Config> CONFIG_BY_WORLD_NAME = new ConcurrentHashMap<>();
    private static volatile Config global = new Config();

    private ConfigRegistry() {
        throw new IllegalStateException("Config class");
    }

    public static Config getGlobal() {
        return global;
    }

    // returns a world specific config if it exists, otherwise the global config
    public static Config getConfig(final World world) {
        if (world == null || (CONFIG_BY_WORLD_NAME.isEmpty() && EXACT_CONFIG_BY_WORLD_NAME.isEmpty())) {
            return getGlobal();
        }

        final Config byName = findConfig(world.getName());
        if (byName != null) {
            return byName;
        }

        if (world instanceof Keyed) {
            try {
                final NamespacedKey worldKey = ((Keyed) world).getKey();
                if (worldKey != null) {
                    final Config byKey = findConfig(worldKey.toString());
                    if (byKey != null) {
                        return byKey;
                    }
                }
            }
            catch (RuntimeException | LinkageError ignored) {
            }
        }

        return getGlobal();
    }

    public static Config getConfig(final String worldName) {
        final Config match = findConfig(worldName);
        return match != null ? match : getGlobal();
    }

    private static Config findConfig(final String worldName) {
        if (CONFIG_BY_WORLD_NAME.isEmpty() && EXACT_CONFIG_BY_WORLD_NAME.isEmpty()) {
            return null;
        }

        final String key = ConfigSchema.normalizeWorldKey(worldName);
        if (key.isEmpty()) {
            return null;
        }

        final Config exactMatch = findConfigInMap(EXACT_CONFIG_BY_WORLD_NAME, worldName);
        if (exactMatch != null) {
            return exactMatch;
        }

        return findConfigInMap(CONFIG_BY_WORLD_NAME, key);
    }

    private static Config findConfigInMap(final Map<String, Config> configMap, final String key) {
        if (configMap.isEmpty() || key == null || key.isEmpty()) {
            return null;
        }

        final Config exactMatch = configMap.get(key);
        if (exactMatch != null) {
            return exactMatch;
        }

        final String sanitized = key.replace(':', '_');
        if (!sanitized.equals(key)) {
            final Config sanitizedMatch = configMap.get(sanitized);
            if (sanitizedMatch != null) {
                return sanitizedMatch;
            }
        }

        final String slashSanitized = sanitized.replace('/', '_');
        if (!slashSanitized.equals(sanitized)) {
            final Config slashSanitizedMatch = configMap.get(slashSanitized);
            if (slashSanitizedMatch != null) {
                return slashSanitizedMatch;
            }
        }

        final int namespaceSplit = key.indexOf(':');
        if (namespaceSplit >= 0 && namespaceSplit + 1 < key.length()) {
            final String stripped = key.substring(namespaceSplit + 1);
            final Config strippedMatch = configMap.get(stripped);
            if (strippedMatch != null) {
                return strippedMatch;
            }

            final String strippedSlashSanitized = stripped.replace('/', '_');
            if (!strippedSlashSanitized.equals(stripped)) {
                final Config strippedSlashMatch = configMap.get(strippedSlashSanitized);
                if (strippedSlashMatch != null) {
                    return strippedSlashMatch;
                }
            }
        }

        return null;
    }

    static void install(final Config newGlobal, final Map<String, Config> exactWorldConfigs, final Map<String, Config> worldConfigs) {
        global = newGlobal;
        // Replace entries instead of clearing first, so a configured world never reads the global config mid reload
        EXACT_CONFIG_BY_WORLD_NAME.putAll(exactWorldConfigs);
        EXACT_CONFIG_BY_WORLD_NAME.keySet().retainAll(exactWorldConfigs.keySet());
        CONFIG_BY_WORLD_NAME.putAll(worldConfigs);
        CONFIG_BY_WORLD_NAME.keySet().retainAll(worldConfigs.keySet());
    }
}
