package net.serverprotect.services;

import java.io.File;

import org.bstats.bukkit.Metrics;
import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import io.papermc.paper.plugin.configuration.PluginMeta;

import net.serverprotect.ServerProtect;
import net.serverprotect.command.PurgeCommand;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.language.Language;
import net.serverprotect.language.Phrase;
import net.serverprotect.listener.ListenerHandler;
import net.serverprotect.listener.player.inspector.BaseInspector;
import net.serverprotect.thread.CacheHandler;
import net.serverprotect.thread.NetworkHandler;
import net.serverprotect.thread.Scheduler;
import net.serverprotect.thread.TickTimeMonitor;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ChatUtils;
import net.serverprotect.utility.Extensions;
import net.serverprotect.utility.EntitySpawnTracking;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.VersionUtils;

/**
 * Service responsible for plugin initialization tasks
 */
public class PluginInitializationService {

    private static volatile Metrics metrics;

    private PluginInitializationService() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Initializes plugin components and configurations
     *
     * @param plugin
     *            The ServerProtect plugin instance
     * @return true if initialization was successful, false otherwise
     */
    public static boolean initializePlugin(ServerProtect plugin) {
        ServerProtectRuntime runtime = plugin != null ? plugin.getRuntime() : null;
        if (runtime == null) {
            runtime = ServerProtectRuntime.forPlugin(plugin);
        }

        boolean start;
        try {
            ServerProtectRuntime.bindActive(runtime);
            ErrorReporter.enable();

            // Load language phrases
            Language.loadPhrases();

            // Capture primary-thread server port before startup checks
            NetworkHandler.setServerPort(plugin.getServer().getPort());

            // Perform version checks
            start = VersionCheckService.performVersionChecks();
            if (!start) {
                runtime.markEnableFailed();
                ErrorReporter.abortOnStartupFailure();
                ServerProtectRuntime.unbindActive(runtime);
                return false;
            }

            if (!runtime.beginEnable()) {
                runtime.markEnableFailed();
                ErrorReporter.abortOnStartupFailure();
                ServerProtectRuntime.unbindActive(runtime);
                return false;
            }

            EntitySpawnTracking.clearSession();

            // Initialize core components
            PurgeCommand.resetShutdownCancellation();
            Consumer.initialize();
            DuckDBRecovery.install(runtime);

            // Commands are registered through the Brigadier API by ServerProtectBootstrap,
            // permissions through PermissionRegistry in ServerProtect#onEnable()

            // Ensure data directory exists
            createDataDirectory();

            // Initialize configuration
            start = ConfigHandler.performInitialization(true);
            if (start) {
                runtime.markEnabled();
                new ListenerHandler(plugin);
            }
            else {
                EntitySpawnTracking.clearSession();
                DuckDBRecovery.shutdown(runtime);
                runtime.markEnableFailed();
                ErrorReporter.abortOnStartupFailure();
                ServerProtectRuntime.unbindActive(runtime);
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            EntitySpawnTracking.clearSession();
            DuckDBRecovery.shutdown(runtime);
            runtime.markEnableFailed();
            ErrorReporter.abortOnStartupFailure();
            ServerProtectRuntime.unbindActive(runtime);
            return false;
        }
        catch (Error e) {
            EntitySpawnTracking.clearSession();
            DuckDBRecovery.shutdown(runtime);
            runtime.markEnableFailed();
            ErrorReporter.abortOnStartupFailure();
            ServerProtectRuntime.unbindActive(runtime);
            throw e;
        }

        if (start) {
            // Display startup messages
            displayStartupMessages(plugin);

            // Start background services
            startBackgroundServices(plugin);

            // Start metrics
            enableMetrics(plugin);
        }

        return start;
    }

    /**
     * Creates the plugin data directory if it doesn't exist
     */
    private static void createDataDirectory() {
        File dataDirectory = new File(ConfigHandler.path);
        if (!dataDirectory.exists()) {
            dataDirectory.mkdirs();
        }
    }

    /**
     * Displays startup messages in the console
     *
     * @param plugin
     *            The ServerProtect plugin instance
     */
    private static void displayStartupMessages(JavaPlugin plugin) {
        PluginMeta pluginMeta = plugin.getPluginMeta();
        ChatUtils.sendConsoleComponentStartup(Bukkit.getServer().getConsoleSender(), Phrase.build(Phrase.ENABLE_SUCCESS, ConfigHandler.EDITION_NAME));

        if (ConfigHandler.databaseType.isMySQL()) {
            Chat.console(Phrase.build(Phrase.USING_MYSQL));
        }
        else if (ConfigHandler.databaseType.isSQLite()) {
            Chat.console(Phrase.build(Phrase.USING_SQLITE));
        }
        else {
            Chat.console(Phrase.build(Phrase.USING_DATABASE, ConfigHandler.databaseType.getDisplayName()));
        }

        Chat.console("--------------------");
        Chat.console(Phrase.build(Phrase.ENJOY_SERVERPROTECT, pluginMeta.getName()));
        Chat.console(Phrase.build(Phrase.LINK_DISCORD, Config.getGlobal().DISCORD_LINK));
        Chat.console("--------------------");
    }

    /**
     * Starts background services
     *
     * @param plugin
     *            The ServerProtect plugin instance
     */
    private static void startBackgroundServices(ServerProtect plugin) {
        // Configure update check service and start network handler
        UpdateCheckService.configure(Config.getGlobal().CHECK_UPDATES, VersionUtils.getPluginVersion());
        Scheduler.scheduleSyncDelayedTask(plugin, () -> {
            try {
                NetworkHandler.startThread(new NetworkHandler(true, true));
            }
            catch (Exception e) {
                ErrorReporter.report(e);
            }
        }, 0);

        // Start tick time monitor (only used where native tick timings are unavailable)
        TickTimeMonitor.initialize(plugin);

        // Start cache cleanup thread
        CacheHandler.startThread();

        // Start inspector lookup threads
        BaseInspector.startLookups();

        Consumer.startConsumer();
        EntitySpawnTracking.initializeLoadedEntities();
        Extensions.startBackgroundService();
    }

    /**
     * Enables metrics reporting
     *
     * @param plugin
     *            The ServerProtect plugin instance
     */
    private static void enableMetrics(JavaPlugin plugin) {
        try {
            metrics = new Metrics(plugin, 2876);
        }
        catch (Exception e) {
            // Failed to connect to bStats server or something else went wrong
        }
    }

    /**
     * Stops the bStats scheduler so its thread does not outlive a disable
     */
    public static void disableMetrics() {
        Metrics current = metrics;
        metrics = null;
        if (current == null) {
            return;
        }

        try {
            current.shutdown();
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }
}
