package net.serverprotect.paper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.logging.Level;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;

/**
 * Brigadier command tree for ServerProtect.
 * <p>
 * Every subcommand is a real Brigadier literal, so the client shows and filters them natively and unauthorized
 * subcommands are removed from the per-player command tree. The option tokens of a subcommand (for example
 * {@code t:1h}, {@code r:5}, {@code i:stone}) stay a single greedy argument because the syntax is an unordered set
 * of {@code key:value} flags rather than positional arguments. Suggestions for that argument are still produced by
 * the Bukkit-shaped {@code TabHandler}.
 * <p>
 * This class is loaded by the bootstrap classloader, which is a sibling of the plugin classloader. It therefore only
 * references platform classes and reaches the plugin's classes through reflection, so that commands run against the
 * same static state that was initialized by {@code ServerProtect#onEnable()}.
 */
public final class ServerProtectCommandTree {

    private static final String PLUGIN_NAME = "ServerProtect";
    private static final String COMMAND_HANDLER_CLASS = "net.serverprotect.command.CommandHandler";
    private static final String TAB_HANDLER_CLASS = "net.serverprotect.command.TabHandler";
    private static final String OPTIONS_ARGUMENT = "options";
    private static final String FALLBACK_ARGUMENT = "legacy";

    private static final String LOOKUP_PERMISSION = "serverprotect.lookup";
    private static final String ROLLBACK_PERMISSION = "serverprotect.rollback";
    private static final String RESTORE_PERMISSION = "serverprotect.restore";

    /**
     * Canonical subcommands in alphabetical order, which is the order the client renders them in. Command aliases
     * ({@code l}, {@code i}, {@code rb}, ...) are not literals: they are routed through {@link #FALLBACK_ARGUMENT}
     * so the completion list stays limited to the canonical names, exactly like the previous Bukkit-style bridge.
     */
    private static final List<Subcommand> SUBCOMMANDS = List.of(
            new Subcommand("apply", anyPermission(ROLLBACK_PERMISSION, RESTORE_PERMISSION)),
            new Subcommand("cancel", anyPermission(ROLLBACK_PERMISSION, RESTORE_PERMISSION)),
            new Subcommand("consumer", anyPermission("serverprotect.consumer")),
            new Subcommand("give", anyPermission("serverprotect.give")),
            new Subcommand("help", anyPermission("serverprotect.help")),
            new Subcommand("inspect", anyPermission("serverprotect.inspect")),
            new Subcommand("lookup", anyPermission(LOOKUP_PERMISSION)),
            new Subcommand("migrate-db", anyPermission("serverprotect.migrate")),
            new Subcommand("near", anyPermission(LOOKUP_PERMISSION + ".near")),
            new Subcommand("network-debug", anyPermission("serverprotect.networking")),
            new Subcommand("page", anyPermission(LOOKUP_PERMISSION, "serverprotect.inspect", LOOKUP_PERMISSION + ".near")),
            new Subcommand("purge", anyPermission("serverprotect.purge")),
            new Subcommand("reload", anyPermission("serverprotect.reload")),
            new Subcommand("restore", anyPermission(RESTORE_PERMISSION)),
            new Subcommand("rollback", anyPermission(ROLLBACK_PERMISSION)),
            new Subcommand("status", anyPermission("serverprotect.status")),
            new Subcommand("teleport", anyPermission("serverprotect.teleport")),
            new Subcommand("undo", anyPermission(ROLLBACK_PERMISSION, RESTORE_PERMISSION)));

    private static Object sharedTabHandler;
    private static ClassLoader sharedTabHandlerLoader;
    private static Method sharedSuggestMethod;

    private final String label;
    private final String permission;

    public ServerProtectCommandTree(String label, String permission) {
        this.label = label;
        this.permission = permission;
    }

    public LiteralCommandNode<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal(label)
                .requires(stack -> stack.getSender().hasPermission(permission))
                .executes(context -> dispatch(context.getSource(), new String[0]));

        for (Subcommand subcommand : SUBCOMMANDS) {
            root.then(buildSubcommand(subcommand));
        }

        root.then(Commands.argument(FALLBACK_ARGUMENT, StringArgumentType.greedyString())
                .suggests((context, builder) -> suggestLegacy(context.getSource(), builder))
                .executes(context -> dispatch(context.getSource(), split(context.getArgument(FALLBACK_ARGUMENT, String.class)))));

        return root.build();
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildSubcommand(Subcommand subcommand) {
        String name = subcommand.name();
        LiteralArgumentBuilder<CommandSourceStack> literal = Commands.literal(name)
                .requires(stack -> subcommand.permission().test(stack.getSender()))
                .executes(context -> dispatch(context.getSource(), new String[] { name }));

        literal.then(Commands.argument(OPTIONS_ARGUMENT, StringArgumentType.greedyString())
                .suggests((context, builder) -> suggest(context.getSource(), name, builder))
                .executes(context -> dispatch(context.getSource(), arguments(name, context.getArgument(OPTIONS_ARGUMENT, String.class)))));

        return literal;
    }

    /**
     * Dispatches an already-tokenized invocation through the plugin's existing command router. The first token is
     * the canonical subcommand name (or the alias captured by the fallback argument).
     */
    private int dispatch(CommandSourceStack source, String[] args) {
        CommandSender sender = source.getSender();
        Plugin plugin = getPlugin();
        if (plugin == null) {
            return 0;
        }

        try {
            Class<?> handlerClass = Class.forName(COMMAND_HANDLER_CLASS, true, plugin.getClass().getClassLoader());
            Object handler = handlerClass.getMethod("getInstance").invoke(null);
            handlerClass.getMethod("onCommand", CommandSender.class, Command.class, String.class, String[].class)
                    .invoke(handler, sender, commandStub(), label, args);
        }
        catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.SEVERE, "Unable to dispatch command /" + label, e);
        }
        return 1;
    }

    /**
     * Asks the plugin's {@code TabHandler} for option suggestions and appends them at the last token boundary, so
     * Brigadier replaces only the token currently being typed (the greedy argument spans all option tokens).
     */
    private CompletableFuture<Suggestions> suggest(CommandSourceStack source, String name, SuggestionsBuilder builder) {
        return suggest(source, builder, suggestionArguments(name, builder.getRemaining()));
    }

    /**
     * Option suggestions for an alias invocation. Aliases are routed through the fallback argument, so their option
     * tokens only exist after the alias token has been completed with a separator; a bare alias or a partially typed
     * canonical name must stay a plain literal completion.
     */
    private CompletableFuture<Suggestions> suggestLegacy(CommandSourceStack source, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining();
        if (remaining.indexOf(' ') < 0) {
            return builder.buildFuture();
        }
        return suggest(source, builder, tokenArguments(remaining));
    }

    private CompletableFuture<Suggestions> suggest(CommandSourceStack source, SuggestionsBuilder builder, String[] args) {
        CommandSender sender = source.getSender();
        Plugin plugin = getPlugin();
        if (plugin == null) {
            return builder.buildFuture();
        }

        SuggestionsBuilder offsetBuilder = builder.createOffset(builder.getInput().lastIndexOf(' ') + 1);
        try {
            Object tabHandler = getTabHandler(plugin);
            Object result = sharedSuggestMethod.invoke(tabHandler, sender, commandStub(), label, (Object) args);
            if (result instanceof Collection<?> suggestions) {
                for (Object suggestion : suggestions) {
                    if (suggestion != null) {
                        offsetBuilder.suggest(suggestion.toString());
                    }
                }
            }
        }
        catch (ReflectiveOperationException e) {
            plugin.getLogger().log(Level.SEVERE, "Unable to resolve suggestions for /" + label, e);
        }
        return offsetBuilder.buildFuture();
    }

    /**
     * Builds the token array the {@code TabHandler} expects for an option argument: the canonical subcommand name
     * followed by the option tokens. A trailing separator contributes an empty token, which the handler uses to
     * detect that a new token may start.
     */
    static String[] suggestionArguments(String name, String remaining) {
        List<String> tokens = new ArrayList<>();
        tokens.add(name);
        tokens.addAll(Arrays.asList(tokenArguments(remaining)));
        return tokens.toArray(new String[0]);
    }

    /**
     * Splits the typed option text into tokens. A trailing separator contributes an empty token, which the handler
     * uses to detect that a new token may start.
     */
    static String[] tokenArguments(String remaining) {
        List<String> tokens = new ArrayList<>();
        String trimmed = remaining.trim();
        if (!trimmed.isEmpty()) {
            tokens.addAll(Arrays.asList(trimmed.split("\\s+")));
        }
        if (trimmed.isEmpty() || remaining.endsWith(" ")) {
            tokens.add("");
        }
        return tokens.toArray(new String[0]);
    }

    /**
     * Builds the dispatch token array for a subcommand invocation. Unlike {@link #suggestionArguments(String, String)}
     * it never adds a trailing empty token, matching the argument array the previous bridge passed to commands.
     */
    static String[] arguments(String name, String raw) {
        List<String> tokens = new ArrayList<>();
        tokens.add(name);
        String trimmed = raw.trim();
        if (!trimmed.isEmpty()) {
            tokens.addAll(Arrays.asList(trimmed.split("\\s+")));
        }
        return tokens.toArray(new String[0]);
    }

    private static String[] split(String raw) {
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? new String[0] : trimmed.split("\\s+");
    }

    /**
     * Returns an unregistered command descriptor so the plugin's Bukkit-style command dispatcher can resolve the
     * command name. Brigadier registration itself happens in {@code ServerProtectBootstrap}.
     */
    private Command commandStub() {
        return new Command(label) {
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
     * Returns the plugin instance only once it is enabled, so the tree never dispatches against uninitialized plugin
     * state (e.g. from datapack functions running during world load).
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
            Class<?> tabHandlerClass = Class.forName(TAB_HANDLER_CLASS, true, classLoader);
            sharedTabHandler = tabHandlerClass.getDeclaredConstructor().newInstance();
            sharedSuggestMethod = tabHandlerClass.getMethod("onTabComplete", CommandSender.class, Command.class, String.class, String[].class);
            sharedTabHandlerLoader = classLoader;
        }
        return sharedTabHandler;
    }

    private static Predicate<CommandSender> anyPermission(String... permissions) {
        return sender -> {
            for (String permission : permissions) {
                if (sender.hasPermission(permission)) {
                    return true;
                }
            }
            return false;
        };
    }

    private record Subcommand(String name, Predicate<CommandSender> permission) {
    }
}
