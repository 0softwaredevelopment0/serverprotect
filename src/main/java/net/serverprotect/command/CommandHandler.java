package net.serverprotect.command;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.command.CommandSender;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.language.Phrase;
import net.serverprotect.listener.channel.PluginChannelHandshakeListener;
import net.serverprotect.thread.NetworkHandler;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.Extensions;
import net.serverprotect.utility.VersionUtils;
import net.serverprotect.utility.ErrorReporter;

public class CommandHandler {
    private static CommandHandler instance;
    private static ConcurrentHashMap<String, Boolean> versionAlert = new ConcurrentHashMap<>();

    public static CommandHandler getInstance() {
        if (instance == null) {
            instance = new CommandHandler();
        }
        return instance;
    }

    public static void clearVersionAlert(String playerName) {
        if (playerName != null) {
            versionAlert.remove(playerName);
        }
    }

    public static void clearVersionAlerts() {
        versionAlert.clear();
    }

    public void onCommand(CommandSender user, String commandName, String commandLabel, String[] argumentArray) {
        commandName = commandName.toLowerCase(Locale.ROOT);

        if (commandName.equals("core") || commandName.equals("serverprotect") || commandName.equals("co")) {
            PluginChannelHandshakeListener handshakeListener = PluginChannelHandshakeListener.getInstance();
            if (handshakeListener != null) {
                handshakeListener.verifyNetworkingPermission(user);
            }

            String corecommand = "help";
            if (argumentArray.length > 0) {
                corecommand = argumentArray[0].toLowerCase(Locale.ROOT);
            }

            boolean permission = false;
            if (user.hasPermission("serverprotect.rollback") && (corecommand.equals("rollback") || corecommand.equals("rb") || corecommand.equals("ro") || corecommand.equals("apply") || corecommand.equals("cancel"))) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.restore") && (corecommand.equals("restore") || corecommand.equals("rs") || corecommand.equals("re") || corecommand.equals("undo") || corecommand.equals("apply") || corecommand.equals("cancel"))) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.inspect") && (corecommand.equals("i") || corecommand.equals("inspect") || corecommand.equals("inspector"))) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.help") && corecommand.equals("help")) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.purge") && corecommand.equals("purge")) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.lookup") && (corecommand.equals("l") || corecommand.equals("lookup") || corecommand.equals("page"))) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.lookup.near") && corecommand.equals("near")) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.teleport") && (corecommand.equals("tp") || corecommand.equals("teleport"))) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.reload") && corecommand.equals("reload")) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.status") && (corecommand.equals("status") || corecommand.equals("stats") || corecommand.equals("version"))) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.consumer") && corecommand.equals("consumer")) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.networking") && corecommand.equals("network-debug")) {
                permission = true;
            }
            else if (user.hasPermission("serverprotect.give") && corecommand.equals("give")) {
                permission = true;
            }

            if (corecommand.equals("rollback") || corecommand.equals("restore") || corecommand.equals("rb") || corecommand.equals("rs") || corecommand.equals("ro") || corecommand.equals("re")) {
                RollbackRestoreCommand.runCommand(user, commandName, permission, argumentArray, null, 0, 0);
            }
            else if (corecommand.equals("apply")) {
                ApplyCommand.runCommand(user, commandName, permission, argumentArray);
            }
            else if (corecommand.equals("cancel")) {
                CancelCommand.runCommand(user, commandName, permission, argumentArray);
            }
            else if (corecommand.equals("undo")) {
                UndoCommand.runCommand(user, commandName, permission, argumentArray);
            }
            else if (corecommand.equals("help")) {
                HelpCommand.runCommand(user, permission, commandLabel, argumentArray);
            }
            else if (corecommand.equals("purge")) {
                PurgeCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("inspect") || corecommand.equals("i") || corecommand.equals("inspector")) {
                InspectCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("lookup") || corecommand.equals("l") || corecommand.equals("page")) {
                LookupCommand.runCommand(user, commandName, permission, argumentArray);
            }
            else if (corecommand.equals("near")) {
                LookupCommand.runCommand(user, commandName, permission, new String[] { "near", "r:5x5" });
            }
            else if (corecommand.equals("teleport") || corecommand.equals("tp")) {
                TeleportCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("status") || corecommand.equals("stats") || corecommand.equals("version")) {
                StatusCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("reload")) {
                ReloadCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("consumer")) {
                ConsumerCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("network-debug")) {
                NetworkDebugCommand.runCommand(user, permission, argumentArray);
            }
            else if (corecommand.equals("give")) {
                GiveCommand.runCommand(user, commandName, permission, argumentArray);
            }
            else if (corecommand.equals("migrate-db")) {
                if (!VersionUtils.validDonationKey()) {
                    Chat.sendMessage(user, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.DONATION_KEY_REQUIRED));
                }
                else {
                    Extensions.runDatabaseMigration(corecommand, user, argumentArray);
                }
            }
            else {
                Chat.sendMessage(user, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.COMMAND_NOT_FOUND, Color.WHITE, "/co " + corecommand));
            }

            if (user.isOp() && versionAlert.get(user.getName()) == null) {
                String latestVersion = NetworkHandler.latestVersion();
                String latestEdgeVersion = NetworkHandler.latestEdgeVersion();
                boolean communityEdition = VersionUtils.isCommunityEdition();
                if (latestVersion != null || (latestEdgeVersion != null && !communityEdition)) {
                    versionAlert.put(user.getName(), true);
                    class updateAlert implements Runnable {
                        @Override
                        public void run() {
                            try {
                                Thread.sleep(5000);
                                Chat.sendMessage(user, Color.WHITE + "----- " + Color.DARK_AQUA + Phrase.build(Phrase.UPDATE_HEADER, "ServerProtect" + (communityEdition ? " " + ConfigHandler.COMMUNITY_EDITION : "")) + Color.WHITE + " -----");
                                if (latestVersion != null) {
                                    Chat.sendMessage(user, Color.DARK_AQUA + Phrase.build(Phrase.UPDATE_NOTICE, Color.WHITE, "ServerProtect CE v" + latestVersion));
                                    Chat.sendMessage(user, Color.DARK_AQUA + Phrase.build(Phrase.LINK_DOWNLOAD, Color.WHITE, "www.serverprotect.net/download/"));
                                }
                                else {
                                    Chat.sendMessage(user, Color.DARK_AQUA + Phrase.build(Phrase.UPDATE_NOTICE, Color.WHITE, "ServerProtect v" + latestEdgeVersion));
                                    Chat.sendMessage(user, Color.DARK_AQUA + Phrase.build(Phrase.LINK_DOWNLOAD, Color.WHITE, "www.serverprotect.net/latest/"));
                                }
                            }
                            catch (Exception e) {
                                ErrorReporter.report(e);
                            }
                        }
                    }
                    (new Thread(new updateAlert())).start();
                }
            }
        }
    }
}
