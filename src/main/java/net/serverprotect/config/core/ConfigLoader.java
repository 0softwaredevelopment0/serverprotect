package net.serverprotect.config.core;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;

import org.bukkit.Bukkit;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigFile;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.thread.Scheduler;

/**
 * Loads config and world-config files from disk and atomically publishes the parsed result.
 */
public final class ConfigLoader {

    private ConfigLoader() {
        throw new IllegalStateException("Config class");
    }

    public static void init() throws IOException {
        parseConfig(loadFiles(ConfigFile.CONFIG));
        // pass variables to ConfigFile.parseConfig(ConfigFile.loadFiles());
    }

    static void loadFromDirectory(final File configFolder) throws IOException {
        applyParsedConfig(loadFiles(configFolder, ConfigFile.CONFIG));
    }

    // this should only be called on the main thread
    private static void parseConfig(final Map<String, byte[]> data) {
        if (!Bukkit.isPrimaryThread()) {
            // we call reloads asynchronously
            // for now this solution is good enough to ensure we only modify on the main thread
            final CompletableFuture<Void> complete = new CompletableFuture<>();
            final CompletableFuture<Void> shutdown = Consumer.databaseReloadShutdownSignal();

            Scheduler.runTask(ServerProtect.getInstance(), () -> {
                if (shutdown.isDone()) {
                    return;
                }
                try {
                    applyParsedConfig(data);
                }
                catch (final Throwable thr) {
                    if (thr instanceof ThreadDeath) {
                        throw (ThreadDeath) thr;
                    }
                    complete.completeExceptionally(thr);
                    return;
                }
                complete.complete(null);
            });

            CompletableFuture.anyOf(complete, shutdown).join();
            if (!complete.isDone()) {
                complete.cancel(false);
                throw new CancellationException("Configuration reload cancelled for shutdown");
            }
            complete.join();
            return;
        }

        applyParsedConfig(data);
    }

    private static void applyParsedConfig(final Map<String, byte[]> data) {
        final Config newGlobal = new Config();
        // we need to load global first since it is used for config defaults
        final byte[] defaultData = data.get("config");
        if (defaultData != null) {
            try {
                newGlobal.load(new ByteArrayInputStream(defaultData));
            }
            catch (final IOException ex) {
                throw new RuntimeException(ex); // shouldn't happen
            }
        }
        else {
            newGlobal.loadDefaults();
        }

        final Map<String, Config> exactWorldConfigs = new HashMap<>();
        final Map<String, Config> worldConfigs = new HashMap<>();
        final List<Map.Entry<String, byte[]>> sortedEntries = new ArrayList<>(data.entrySet());
        sortedEntries.sort(Map.Entry.comparingByKey());
        for (final Map.Entry<String, byte[]> entry : sortedEntries) {
            final String rawWorldName = entry.getKey();
            final String worldName = ConfigSchema.normalizeWorldKey(rawWorldName);
            if (worldName.isEmpty() || worldName.equals("config")) {
                continue;
            }

            final byte[] fileData = entry.getValue();
            final Config config = new Config();
            config.setDefaults(newGlobal);

            try {
                config.load(new ByteArrayInputStream(fileData));
            }
            catch (final IOException ex) {
                throw new RuntimeException(ex); // shouldn't happen
            }

            exactWorldConfigs.put(rawWorldName, config);
            worldConfigs.putIfAbsent(worldName, config);
        }

        ConfigRegistry.install(newGlobal, exactWorldConfigs, worldConfigs);
    }

    private static Map<String, byte[]> loadFiles(String fileName) throws IOException {
        final ServerProtect plugin = ServerProtect.getInstance();
        return loadFiles(plugin.getDataFolder(), fileName);
    }

    private static Map<String, byte[]> loadFiles(final File configFolder, final String fileName) throws IOException {
        if (!configFolder.exists()) {
            configFolder.mkdirs();
        }

        final Map<String, byte[]> map = new LinkedHashMap<>();
        final File globalFile = new File(configFolder, fileName);

        if (globalFile.exists()) {
            // we always add options to the global config
            final byte[] data = Files.readAllBytes(globalFile.toPath());
            map.put("config", data);

            // can't modify GLOBAL, we're likely off-main here
            final Config temp = new Config();
            temp.load(new ByteArrayInputStream(data));
            temp.addMissingOptions(globalFile);
        }
        else {
            final Config temp = new Config();
            temp.loadDefaults();
            temp.addMissingOptions(globalFile);
            map.put("config", Files.readAllBytes(globalFile.toPath()));
        }

        final File[] worldConfigFiles = configFolder.listFiles(
                (File file) -> file.isFile() && !file.getName().startsWith(".") && file.getName().toLowerCase(Locale.ROOT).endsWith(".toml"));
        if (worldConfigFiles != null) {
            Arrays.sort(worldConfigFiles, Comparator.comparing(File::getName));
            for (final File worldConfigFile : worldConfigFiles) {
                final String name = worldConfigFile.getName();
                if (name.equalsIgnoreCase(fileName) || name.equalsIgnoreCase(ConfigFile.CONFIG) || name.equalsIgnoreCase(ConfigFile.LANGUAGE)) {
                    continue;
                }

                final String rawWorldName = name.substring(0, name.length() - ".toml".length());
                final String worldKey = ConfigSchema.normalizeWorldKey(rawWorldName);
                if (worldKey.isEmpty() || worldKey.equals("config") || worldKey.equals("language")) {
                    continue;
                }

                map.put(rawWorldName, Files.readAllBytes(worldConfigFile.toPath()));
            }
        }

        return map;
    }
}
