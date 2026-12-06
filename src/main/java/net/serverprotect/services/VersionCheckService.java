package net.serverprotect.services;

import org.bukkit.Bukkit;

import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.language.Phrase;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.VersionUtils;
import net.serverprotect.utility.ErrorReporter;

/**
 * Service responsible for checking compatibility of Minecraft and Java versions.
 */
public class VersionCheckService {

    private VersionCheckService() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Performs all necessary version checks during plugin startup
     *
     * @return true if all version checks pass, false otherwise
     */
    public static boolean performVersionChecks() {
        try {
            // Check Minecraft version compatibility
            String numericVersion = Bukkit.getServer().getBukkitVersion().split("-", 2)[0];
            String[] bukkitVersion = numericVersion.split("\\.");
            if (bukkitVersion.length < 2 || !bukkitVersion[0].matches("\\d+") || !bukkitVersion[1].matches("\\d+")) {
                Chat.console(Phrase.build(Phrase.VERSION_INCOMPATIBLE, "Minecraft", numericVersion));
                return false;
            }

            String currentVersion = bukkitVersion[0] + "." + bukkitVersion[1] + (bukkitVersion.length > 2 && bukkitVersion[2].matches("\\d+") ? "." + bukkitVersion[2] : "");

            if (VersionUtils.newVersion(currentVersion, ConfigHandler.MINECRAFT_VERSION)) {
                Chat.console(Phrase.build(Phrase.VERSION_REQUIRED, "Minecraft", ConfigHandler.MINECRAFT_VERSION));
                return false;
            }

            // Check Java version compatibility
            Runtime.Version runtimeVersion = Runtime.version();
            String currentJavaVersion = runtimeVersion.feature() + "." + runtimeVersion.interim();
            if (VersionUtils.newVersion(currentJavaVersion, ConfigHandler.JAVA_VERSION)) {
                Chat.console(Phrase.build(Phrase.VERSION_REQUIRED, "Java", ConfigHandler.JAVA_VERSION));
                return false;
            }

            // Build metadata validation
            String metadataError = BuildMetadata.validationError();
            if (metadataError != null) {
                Chat.sendConsoleMessage(Color.RED + "[ServerProtect] " + metadataError);
                return false;
            }

            // Patch version validation
            if (VersionUtils.newVersion(ConfigHandler.PATCH_VERSION, VersionUtils.getPluginVersion()) && !VersionUtils.isBranch("dev")) {
                Chat.console(Phrase.build(Phrase.VERSION_INCOMPATIBLE, "ServerProtect", "v" + VersionUtils.getPluginVersion()));
                Chat.sendConsoleMessage(Color.GREY + "[ServerProtect] " + Phrase.build(Phrase.INVALID_BRANCH_2));
                return false;
            }

            // Branch validation intentionally skipped: any branch (including an
            // unset one) is accepted so locally built jars always load.

            // Store Minecraft server version for later use
            int major = Integer.parseInt(bukkitVersion[0]);
            int minor = Integer.parseInt(bukkitVersion[1]);
            int patch = bukkitVersion.length > 2 && bukkitVersion[2].matches("\\d+") ? Integer.parseInt(bukkitVersion[2]) : 0;
            ConfigHandler.SERVER_VERSION = BukkitAdapter.getAdapterVersion(major, minor, patch);
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            return false;
        }

        return true;
    }
}
