package net.serverprotect;

import java.io.File;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.language.Phrase;
import net.serverprotect.permission.PermissionRegistry;
import net.serverprotect.services.PluginInitializationService;
import net.serverprotect.services.ShutdownService;
import net.serverprotect.utility.Chat;

/**
 * Main class for the ServerProtect plugin
 */
public final class ServerProtect extends JavaPlugin {

    private static ServerProtect instance;
    /**
     * Get the instance of ServerProtect
     *
     * @return This ServerProtect instance
     */
    public static ServerProtect getInstance() {
        return instance;
    }

    private final ServerProtectAPI api = new ServerProtectAPI();

    /**
     * Get the ServerProtect API
     *
     * @return The ServerProtect API
     */
    public ServerProtectAPI getAPI() {
        return api;
    }

    @Override
    public void onEnable() {
        // Set plugin instance and data folder path
        instance = this;
        ConfigHandler.path = this.getDataFolder().getPath() + File.separator;

        // Register permissions before any command or listener checks them
        PermissionRegistry.register(getServer().getPluginManager());

        // Initialize plugin using the initialization service
        boolean initialized = PluginInitializationService.initializePlugin(this);

        // Disable plugin if initialization failed
        if (!initialized) {
            Chat.console(Phrase.build(Phrase.ENABLE_FAILED, ConfigHandler.EDITION_NAME));
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        ShutdownService.safeShutdown(this);
    }

    public boolean isAdvancedChestsEnabled() {
        Plugin advancedChests = getServer().getPluginManager().getPlugin("AdvancedChests");
        return advancedChests != null && advancedChests.isEnabled();
    }
}
