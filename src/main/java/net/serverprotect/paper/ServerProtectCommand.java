package net.serverprotect.paper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.logging.Level;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import io.papermc.paper.command.brigadier.BasicCommand;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

/**
 * Brigadier bridge to the plugin's command dispatcher.
 * <p>
 * This class is loaded by the bootstrap classloader, which is a sibling of the plugin classloader. It therefore
 * only references platform classes and reaches the plugin's classes through reflection, so that commands run
 * against the same static state that was initialized by {@code ServerProtect#onEnable()}.
 */
final class ServerProtectCommand implements BasicCommand {

    private static final String PLUGIN_NAME = "ServerProtect";
    private static final String COMMAND_HANDLER_CLASS = "net.serverprotect.command.CommandHandler";
    private static final String TAB_HANDLER_CLASS = "net.serverprotect.command.TabHandler";
    private static final String NO_PERMISSION_MESSAGE = "\u00a73ServerProtect \u00a7f- You do not have permission to do that.";

    private static Object sharedTabHandler;
    private static ClassLoader sharedTabHandlerLoader;

    private final String name;
    private final String permission;

    ServerProtectCommand(String name, String permission) {
        this.name = name;
        this.permission = permission;
    }

    @Override
    public void execute(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.hasPermission(this.permission)) {
            source.sendReply(LegacyComponentSerializer.legacySection().deserialize(NO_PERMISSION_MESSAGE));
            return;
        }

        Plugin plugin = getPlugin();
        if (plugin == null) {
            return;
        }

        try {
            Class<?> handlerClass = Class.forName(COMMAND_HANDLER_CLASS, true, plugin.getClass().getClassLoader());
            Object handler = handlerClass.getMethod("getInstance").invoke(null);
            handlerClass.getMethod("onCommand", CommandSender.class, Command.class, String.class, String[].class)
                    .invoke(handler, sender, commandStub(), this.name, args);
        }
        catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.SEVERE, "Unable to dispatch command /" + this.name, e);
        }
    }

    @Override
    public Collection<String> suggest(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        if (!sender.hasPermission(this.permission)) {
            return List.of();
        }

        Plugin plugin = getPlugin();
        if (plugin == null) {
            return List.of();
        }

        try {
            Object tabHandler = getTabHandler(plugin);
            Object result = tabHandler.getClass().getMethod("onTabComplete", CommandSender.class, Command.class, String.class, String[].class)
                    .invoke(tabHandler, sender, commandStub(), this.name, (Object) args);
            if (!(result instanceof Collection<?> suggestions)) {
                return List.of();
            }

            List<String> resultList = new ArrayList<>(suggestions.size());
            for (Object suggestion : suggestions) {
                if (suggestion != null) {
                    resultList.add(suggestion.toString());
                }
            }
            return resultList;
        }
        catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.SEVERE, "Unable to resolve suggestions for /" + this.name, e);
            return List.of();
        }
    }

    /**
     * Returns an unregistered command descriptor so the plugin's Bukkit-style command dispatcher can resolve the
     * command name. Brigadier registration itself happens in {@code ServerProtectBootstrap}.
     */
    private Command commandStub() {
        return new Command(this.name) {
            @Override
            public boolean execute(CommandSender sender, String commandLabel, String[] args) {
                return false;
            }

            public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
                return List.of();
            }
        };
    }

    /**
     * Returns the plugin instance only once it is enabled, so the bridge never dispatches against uninitialized
     * plugin state (e.g. from datapack functions running during world load).
     */
    private static Plugin getPlugin() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
        if (plugin == null || !plugin.isEnabled()) {
            return null;
        }
        return plugin;
    }

    private static synchronized Object getTabHandler(Plugin plugin) throws ReflectiveOperationException {
        ClassLoader classLoader = plugin.getClass().getClassLoader();
        if (sharedTabHandler == null || sharedTabHandlerLoader != classLoader) {
            sharedTabHandler = Class.forName(TAB_HANDLER_CLASS, true, classLoader)
                    .getDeclaredConstructor()
                    .newInstance();
            sharedTabHandlerLoader = classLoader;
        }
        return sharedTabHandler;
    }
}
