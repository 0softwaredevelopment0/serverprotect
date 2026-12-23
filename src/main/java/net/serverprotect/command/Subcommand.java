package net.serverprotect.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;

public interface Subcommand {
    String name();

    default String permission() {
        return "";
    }

    default boolean canUse(CommandSender sender) {
        String perm = permission();
        return perm == null || perm.isEmpty() || sender.hasPermission(perm);
    }

    void execute(CommandSender sender, Command command, String label, String[] fullArgs);
}
