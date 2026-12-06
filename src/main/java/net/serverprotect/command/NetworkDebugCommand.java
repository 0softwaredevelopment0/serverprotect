package net.serverprotect.command;

import org.bukkit.command.CommandSender;

import net.serverprotect.config.Config;
import net.serverprotect.language.Phrase;
import net.serverprotect.listener.channel.PluginChannelListener;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.ErrorReporter;

public class NetworkDebugCommand {
    protected static void runCommand(CommandSender player, boolean permission, String[] args) {
        if (!permission || !Config.getGlobal().NETWORK_DEBUG) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.NO_PERMISSION));
            return;
        }

        PluginChannelListener channelListener = PluginChannelListener.getInstance();
        if (channelListener == null) {
            if (player != null) {
                Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.NETWORK_DEBUG_UNAVAILABLE));
            }
            return;
        }

        try {
            channelListener.sendTest(player, args != null && args.length == 2 ? args[1] : "");
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }
}
