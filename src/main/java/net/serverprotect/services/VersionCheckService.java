package net.serverprotect.services;

import org.bukkit.Bukkit;

import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.utility.ErrorReporter;

/**
 * Resolves the running server version for adapter selection.
 * <p>
 * Version, compatibility and branch checks are intentionally non-fatal: an unrecognized or older
 * environment must never prevent the plugin from starting.
 */
public class VersionCheckService {

    private VersionCheckService() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Resolves the server version used to pick an adapter. Always returns {@code true} so startup
     * continues regardless of the reported server, Java, plugin or branch version.
     *
     * @return always {@code true}
     */
    public static boolean performVersionChecks() {
        try {
            String numericVersion = Bukkit.getServer().getBukkitVersion().split("-", 2)[0];
            String[] bukkitVersion = numericVersion.split("\\.");
            if (bukkitVersion.length >= 2 && bukkitVersion[0].matches("\\d+") && bukkitVersion[1].matches("\\d+")) {
                int major = Integer.parseInt(bukkitVersion[0]);
                int minor = Integer.parseInt(bukkitVersion[1]);
                int patch = bukkitVersion.length > 2 && bukkitVersion[2].matches("\\d+") ? Integer.parseInt(bukkitVersion[2]) : 0;
                ConfigHandler.SERVER_VERSION = BukkitAdapter.getAdapterVersion(major, minor, patch);
            }
            else {
                ConfigHandler.SERVER_VERSION = 0;
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            ConfigHandler.SERVER_VERSION = 0;
        }

        return true;
    }
}
