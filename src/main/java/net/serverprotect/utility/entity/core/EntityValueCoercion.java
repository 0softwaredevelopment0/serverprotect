package net.serverprotect.utility.entity.core;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;

import net.serverprotect.bukkit.BukkitAdapter;

/**
 * Shared value lookup and registry/enum coercion helpers for entity restore.
 */
public final class EntityValueCoercion {

    private EntityValueCoercion() {
        throw new IllegalStateException("Utility class");
    }

    public static Object valueAt(List<?> values, int index) {
        return values != null && index < values.size() ? values.get(index) : null;
    }

    public static Object preferredValue(List<?> values, int currentIndex, int legacyIndex) {
        Object current = valueAt(values, currentIndex);
        return current == null ? valueAt(values, legacyIndex) : current;
    }

    public static OfflinePlayer offlineOwner(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Bukkit.getOfflinePlayer(UUID.fromString(value));
        }
        catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static Object registryValue(String key, Class<?> type) {
        Object value = registryValueExact(key, type);
        if (value != null || key.indexOf(':') >= 0) {
            return value;
        }
        return registryValueExact("minecraft:" + key.toLowerCase(Locale.ROOT), type);
    }

    private static Object registryValueExact(String key, Class<?> type) {
        try {
            return BukkitAdapter.ADAPTER.getRegistryValue(key, type);
        }
        catch (RuntimeException | LinkageError exception) {
            return null;
        }
    }

    @SuppressWarnings({ "rawtypes", "unchecked" })
    public static <T> T enumValue(Class<T> type, Object value) {
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        if (!(value instanceof String) || !type.isEnum()) {
            return null;
        }
        try {
            String name = (String) value;
            int separator = name.indexOf(':');
            if (separator >= 0) {
                name = name.substring(separator + 1).toUpperCase(Locale.ROOT).replace('.', '_').replace('-', '_');
            }
            return (T) Enum.valueOf((Class<? extends Enum>) type.asSubclass(Enum.class), name);
        }
        catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public static <T> T villagerVariant(Object value, Class<T> type, Function<NamespacedKey, T> fallback) {
        if (type.isInstance(value)) {
            return type.cast(value);
        }
        if (!(value instanceof String)) {
            return null;
        }
        String name = (String) value;
        Object nativeValue = registryValue(name, type);
        if (type.isInstance(nativeValue)) {
            return type.cast(nativeValue);
        }
        NamespacedKey key = namespacedKey(name);
        return key == null ? null : fallback.apply(key);
    }

    public static NamespacedKey namespacedKey(String value) {
        if (value == null) {
            return null;
        }
        int separator = value.indexOf(':');
        if (separator <= 0 || separator == value.length() - 1 || value.indexOf(':', separator + 1) >= 0) {
            return null;
        }
        try {
            return new NamespacedKey(value.substring(0, separator), value.substring(separator + 1));
        }
        catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
