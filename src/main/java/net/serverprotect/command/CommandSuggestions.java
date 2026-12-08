package net.serverprotect.command;

import java.util.List;

import org.bukkit.command.CommandSender;

/**
 * Read-only suggestion contract consumed by the bootstrap-side Brigadier command tree.
 * <p>
 * The command tree lives in the bootstrapper classloader and cannot reference plugin classes directly, so it looks
 * this interface up reflectively and invokes {@link #suggest(CommandSender, String[])} on a {@code TabHandler}
 * instance. Keeping the contract to one method means the reflective bridge only depends on the method signature
 * declared here, not on any Bukkit command type.
 */
public interface CommandSuggestions {

    /**
     * Returns completions for an invocation.
     *
     * @param sender
     *            The command sender
     * @param args
     *            The full argument array with the canonical subcommand name at index 0, followed by the already
     *            typed option tokens (a trailing empty token means a new token may start)
     * @return The suggestions, never {@code null}
     */
    List<String> suggest(CommandSender sender, String[] args);
}
