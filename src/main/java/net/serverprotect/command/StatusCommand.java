package net.serverprotect.command;

import java.util.Locale;

import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import io.papermc.paper.plugin.configuration.PluginMeta;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.process.Process;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.language.Phrase;
import net.serverprotect.language.Selector;
import net.serverprotect.patch.Patch;
import net.serverprotect.services.BuildMetadata;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.thread.NetworkHandler;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.SystemUtils;
import net.serverprotect.utility.VersionUtils;
import net.serverprotect.utility.ErrorReporter;

public class StatusCommand {

    protected static void runCommand(CommandSender player, boolean permission, String[] args) {
        if (!permission) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.NO_PERMISSION));
            return;
        }
        if (args != null && args.length > 1) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.INVALID_PARAMETER, args[1]));
            return;
        }

        ServerProtect instance = ServerProtect.getInstance();
        if (instance == null) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.CORE_NOT_READY));
            return;
        }
        if (!ServerProtectRuntime.checkCommandReadiness(player, false)) {
            return;
        }
        if (instance.getServer() == null) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.SERVER_NOT_READY));
            return;
        }
        PluginMeta description = instance.getPluginMeta();
        boolean worldEditEnabled = ConfigHandler.worldeditEnabled;
        boolean worldEditInstalled = instance.getServer().getPluginManager() != null
                && instance.getServer().getPluginManager().getPlugin("WorldEdit") != null;
        World world = player instanceof Player ? ((Player) player).getWorld() : null;
        boolean includesSenderCommand = world != null && Config.getConfig(world).PLAYER_COMMANDS;
        new Thread(() -> sendStatus(player, description, worldEditEnabled, worldEditInstalled, includesSenderCommand)).start();
    }

    private static void sendStatus(CommandSender player, PluginMeta description, boolean worldEditEnabled, boolean worldEditInstalled, boolean includesSenderCommand) {
        try {
            String versionCheck = "";
            if (Config.getGlobal().CHECK_UPDATES) {
                NetworkHandler.refreshUpdatesIfStale();
                String latestVersion = NetworkHandler.latestVersion();
                String latestEdgeVersion = NetworkHandler.latestEdgeVersion();
                if (latestVersion != null) {
                    versionCheck = " (" + Phrase.build(Phrase.LATEST_VERSION, "v" + latestVersion) + ")";
                }
                else if (latestEdgeVersion != null) {
                    versionCheck = " (" + Phrase.build(Phrase.LATEST_VERSION, "v" + latestEdgeVersion) + ")";
                }
            }

            Chat.sendMessage(player, Color.WHITE + "----- " + Color.DARK_AQUA + "ServerProtect" + Color.WHITE + " -----");
            String version = description != null && description.getVersion() != null
                    ? description.getVersion()
                    : BuildMetadata.pluginVersion();
            if (version == null) {
                version = "";
            }
            String versionSuffix = version.isEmpty() ? "" : " v" + version;
            Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_VERSION, Color.WHITE, ConfigHandler.EDITION_NAME + versionSuffix + ".") + versionCheck);

            DatabaseType databaseType = ConfigHandler.databaseType;
            String firstVersion = (databaseType == null || databaseType.isClickHouse()) ? "" : Patch.getFirstVersion();
            if (firstVersion.length() > 0) {
                firstVersion = " (" + Phrase.build(Phrase.FIRST_VERSION, firstVersion) + ")";
            }
            String databaseName;
            if (databaseType != null) {
                databaseName = databaseType.getDisplayName();
            }
            else {
                databaseName = ServerProtectRuntime.active().hasOpenDatabase()
                        ? Phrase.build(Phrase.STATUS_INITIALIZED)
                        : Phrase.build(Phrase.STATUS_NOT_INITIALIZED);
            }
            if (Consumer.isPersistenceHalted() || DuckDBRecovery.isHalted()) {
                databaseName += " " + Color.RED + Phrase.build(Phrase.STATUS_DATABASE_STATE, Selector.FIRST) + Color.WHITE;
            }
            else if (!ConfigHandler.databaseReachable || ServerProtectRuntime.active().isDatabaseReopenRequired() || DuckDBRecovery.isPending()) {
                databaseName += " " + Color.RED + Phrase.build(Phrase.STATUS_DATABASE_STATE, Selector.SECOND) + Color.WHITE;
            }
            Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_DATABASE, Color.WHITE, databaseName) + firstVersion);

            if (worldEditEnabled) {
                Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_INTEGRATION, Color.WHITE, "WorldEdit", Selector.FIRST));
            }
            else if (worldEditInstalled) {
                Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_INTEGRATION, Color.WHITE, "WorldEdit", Selector.SECOND));
            }

            try {
                if (!Consumer.isRunning()) {
                    Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_CONSUMER, Color.WHITE, Phrase.build(Phrase.STATUS_NOT_RUNNING), Selector.SECOND));
                }
                else {
                    int consumerCount = 0;
                    int currentConsumerSize = Process.getCurrentConsumerSize();
                    if (currentConsumerSize == 0) {
                        consumerCount = Consumer.getConsumerSize(0) + Consumer.getConsumerSize(1);
                    }
                    else {
                        int consumerId = (Consumer.currentConsumer == 1) ? 1 : 0;
                        consumerCount = Consumer.getConsumerSize(consumerId) + currentConsumerSize;
                    }

                    if (consumerCount >= 1 && includesSenderCommand) {
                        consumerCount--;
                    }

                    Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_CONSUMER, Color.WHITE, String.format("%,d", consumerCount), (consumerCount == 1 ? Selector.FIRST : Selector.SECOND)));
                }
            }
            catch (Exception e) {
                ErrorReporter.report(e);
            }

            long autoPurgeRowsPurged = ConfigHandler.autoPurgeRowsPurged.get();
            Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_AUTO_PURGE, Color.WHITE, String.format("%,d", autoPurgeRowsPurged), (autoPurgeRowsPurged == 1 ? Selector.FIRST : Selector.SECOND)));

            try {
                String cpuInfo = "x" + Runtime.getRuntime().availableProcessors() + " " + Phrase.build(Phrase.CPU_CORES);
                if (ConfigHandler.processorInfo != null) {
                    String modelName = ConfigHandler.processorInfo.getName();
                    if (modelName.contains(" CPU")) {
                        String[] split = modelName.split(" CPU")[0].split(" ");
                        modelName = split[split.length - 1];
                    }
                    else if (modelName.contains(" Processor")) {
                        String[] split = modelName.split(" Processor")[0].split(" ");
                        modelName = split[split.length - 1];
                    }

                    String cpuSpeed = String.valueOf(ConfigHandler.processorInfo.getMaxFrequency());
                    double speedVal = Long.valueOf(cpuSpeed) / 1000000000.0;

                    // Fix for Apple Silicon processors reporting 0 GHz
                    if (speedVal < 0.01 && SystemUtils.isAppleSilicon()) {
                        Double appleSiliconSpeed = SystemUtils.getAppleSiliconSpeed();
                        if (appleSiliconSpeed != null) {
                            speedVal = appleSiliconSpeed;
                        }
                    }

                    cpuSpeed = String.format("%.2f", speedVal);
                    if (speedVal >= 0.01) {
                        cpuInfo = "x" + Runtime.getRuntime().availableProcessors() + " " + cpuSpeed + "GHz " + modelName + ".";
                    }
                }

                Runtime runtime = Runtime.getRuntime();
                String usedRAM = formatHeapBytes(runtime.totalMemory() - runtime.freeMemory());
                String totalRAM = formatHeapBytes(runtime.maxMemory());
                String systemInformation = Phrase.build(Phrase.RAM_STATS, usedRAM, totalRAM);
                if (cpuInfo.length() > 0) {
                    systemInformation = cpuInfo + " (" + systemInformation + ")";
                }

                Chat.sendMessage(player, Color.DARK_AQUA + Phrase.build(Phrase.STATUS_SYSTEM, Color.WHITE, systemInformation));
            }
            catch (Exception e) {
                ErrorReporter.report(e);
            }

            Chat.sendLink(player, Color.DARK_AQUA, Phrase.LINK_DISCORD, Color.WHITE, Config.getGlobal().DISCORD_LINK, Config.getGlobal().DISCORD_LINK);
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }

    static String formatHeapBytes(long bytes) {
        return String.format(Locale.ROOT, "%.2f", bytes / 1_073_741_824.0);
    }
}
