package net.serverprotect.command;

import java.util.List;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;

import net.serverprotect.command.parser.ActionParser;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.language.Phrase;
import net.serverprotect.language.Selector;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.ErrorReporter;

public class CancelCommand {
    protected static void runCommand(CommandSender user, String commandName, boolean permission, String[] args) {
        if (!permission) {
            Chat.sendMessage(user, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.NO_PERMISSION));
            return;
        }

        try {
            cancelPreview(user, commandName, ConfigHandler.lastRollback.get(user.getName()));
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }

    static void cancelPreview(CommandSender user, String commandName, List<Object> savedRollback) {
        if (savedRollback != null) {
            long startTime = (Long) savedRollback.get(0);
            long endTime = (Long) savedRollback.get(1);
            String[] cancelArgs = ((String[]) savedRollback.get(2)).clone();
            Location location = (Location) savedRollback.get(3);
            boolean preview = false;
            for (int i = 1; i < cancelArgs.length; i++) {
                if (ActionParser.isPreviewArgument(cancelArgs[i])) {
                    preview = true;
                    cancelArgs[i] = "#preview_cancel";
                }
            }
            if (preview) {
                RollbackRestoreCommand.runCommand(user, commandName, true, cancelArgs, location, startTime, endTime, savedRollback);
                return;
            }
        }
        Chat.sendMessage(user, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.NO_ROLLBACK, Selector.FIRST));
    }
}
