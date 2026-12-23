package net.serverprotect.paper;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.logging.Level;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.CommandNode;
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
 * subcommands are removed from the per-player command tree. Option tokens of a subcommand stay a greedy argument
 * because the syntax is an unordered set of {@code key:value} flags rather than positional arguments; the common
 * first flags ({@code t:}, {@code u:}, {@code r:}) additionally get a typed argument node whose value is the whole
 * flag token, so Brigadier produces number and player-name suggestions itself. The greedy remainder after a typed
 * flag keeps the mixed-order syntax working.
 * <p>
 * This class is loaded by the bootstrap classloader, which is a sibling of the plugin classloader. It therefore only
 * references platform classes and reaches the plugin's classes through reflection, so that commands run against the
 * same static state that was initialized by {@code ServerProtect#onEnable()}.
 */
public final class ServerProtectCommandTree {

    private static final String PLUGIN_NAME = "ServerProtect";
    private static final String COMMAND_HANDLER_CLASS = "net.serverprotect.command.CommandHandler";
    private static final String SUGGESTIONS_INTERFACE = "net.serverprotect.command.CommandSuggestions";
    private static final String TAB_HANDLER_CLASS = "net.serverprotect.command.TabHandler";
    private static final String CONFIG_CLASS = "net.serverprotect.config.Config";
    private static final String ALIASES_FIELD = "COMMAND_ALIASES_IN_COMPLETION";
    private static final String OPTIONS_ARGUMENT = "options";
    private static final String REMAINING_ARGUMENT = "remaining";
    private static final String FALLBACK_ARGUMENT = "legacy";

    private static final String LOOKUP_PERMISSION = "serverprotect.lookup";
    private static final String ROLLBACK_PERMISSION = "serverprotect.rollback";
    private static final String RESTORE_PERMISSION = "serverprotect.restore";

    private static final Flag TIME_FLAG = new Flag("time", new FlagArgumentType(FlagArgumentType.Kind.TIME, List.of("-t", "--time")));
    private static final Flag USER_FLAG = new Flag("user", new FlagArgumentType(FlagArgumentType.Kind.USER, List.of("-u", "--user")));
    private static final Flag RADIUS_FLAG = new Flag("radius", new FlagArgumentType(FlagArgumentType.Kind.RADIUS, List.of("-r", "--radius")));
    private static final Flag PURGE_RADIUS_FLAG = new Flag("radius", new FlagArgumentType(FlagArgumentType.Kind.RADIUS, List.of("-r", "--radius"), true));

    private static final List<Flag> TIME_USER_RADIUS = List.of(TIME_FLAG, USER_FLAG, RADIUS_FLAG);

    /**
     * Canonical subcommands in alphabetical order, which is the order the client renders them in. Aliases are
     * registered as additional literal nodes but hidden from completion unless
     * {@code command-aliases-in-completion} is enabled.
     */
    private static final List<Subcommand> SUBCOMMANDS = List.of(
            new Subcommand("apply", anyPermission(ROLLBACK_PERMISSION, RESTORE_PERMISSION), List.of(), List.of()),
            new Subcommand("cancel", anyPermission(ROLLBACK_PERMISSION, RESTORE_PERMISSION), List.of(), List.of()),
            new Subcommand("consumer", anyPermission("serverprotect.consumer"), List.of(), List.of()),
            new Subcommand("give", anyPermission("serverprotect.give"), List.of(), List.of()),
            new Subcommand("help", anyPermission("serverprotect.help"), List.of(), List.of()),
            new Subcommand("inspect", anyPermission("serverprotect.inspect"), List.of("i", "inspector"), List.of()),
            new Subcommand("lookup", anyPermission(LOOKUP_PERMISSION), List.of("l"), TIME_USER_RADIUS),
            new Subcommand("migrate-db", anyPermission("serverprotect.migrate"), List.of(), List.of()),
            new Subcommand("near", anyPermission(LOOKUP_PERMISSION + ".near"), List.of(), TIME_USER_RADIUS),
            new Subcommand("network-debug", anyPermission("serverprotect.networking"), List.of(), List.of()),
            new Subcommand("page", anyPermission(LOOKUP_PERMISSION, "serverprotect.inspect", LOOKUP_PERMISSION + ".near"), List.of("pg"), List.of()),
            new Subcommand("purge", anyPermission("serverprotect.purge"), List.of(), List.of(TIME_FLAG, PURGE_RADIUS_FLAG)),
            new Subcommand("reload", anyPermission("serverprotect.reload"), List.of(), List.of()),
            new Subcommand("restore", anyPermission(RESTORE_PERMISSION), List.of("rs", "re"), TIME_USER_RADIUS),
            new Subcommand("rollback", anyPermission(ROLLBACK_PERMISSION), List.of("rb", "ro"), TIME_USER_RADIUS),
            new Subcommand("status", anyPermission("serverprotect.status"), List.of("stats", "version"), List.of()),
            new Subcommand("teleport", anyPermission("serverprotect.teleport"), List.of("tp"), List.of()),
            new Subcommand("undo", anyPermission(ROLLBACK_PERMISSION, RESTORE_PERMISSION), List.of(), List.of()));

    private static Object sharedSuggestionProvider;
    private static ClassLoader sharedSuggestionLoader;
    private static Method sharedSuggestMethod;

    private static volatile ClassLoader sharedConfigLoader;
    private static volatile Method sharedGetGlobalMethod;
    private static volatile Field sharedAliasesField;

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
            root.then(buildSubcommand(subcommand.name(), subcommand, false));
            for (String alias : subcommand.aliases()) {
                root.then(buildSubcommand(alias, subcommand, true));
            }
        }

        root.then(Commands.argument(FALLBACK_ARGUMENT, StringArgumentType.greedyString())
                .suggests((context, builder) -> suggestLegacy(context.getSource(), builder))
                .executes(context -> dispatch(context.getSource(), split(context.getArgument(FALLBACK_ARGUMENT, String.class)))));

        return root.build();
    }

    private LiteralCommandNode<CommandSourceStack> buildSubcommand(String literal, Subcommand subcommand, boolean alias) {
        String canonical = subcommand.name();
        Predicate<CommandSender> permission = subcommand.permission();
        LiteralArgumentBuilder<CommandSourceStack> builder = Commands.literal(literal)
                .requires(stack -> permission.test(stack.getSender()))
                .executes(context -> dispatch(context.getSource(), new String[] { canonical }));

        for (Flag flag : subcommand.flags()) {
            builder.then(buildFlag(canonical, flag));
        }

        // The dash flags are real literal children so the client renders them locally right after the subcommand
        // (a single trailing space), without depending on a server round-trip through the greedy options argument.
        // The greedy options argument stays as the fallback for the legacy key:value syntax and long aliases.
        for (String flag : literalFlagsFor(canonical)) {
            builder.then(buildLiteralFlag(canonical, flag));
        }

        builder.then(Commands.argument(OPTIONS_ARGUMENT, StringArgumentType.greedyString())
                .suggests((context, builder1) -> suggestOptions(context.getSource(), canonical, subcommand.flags(), builder1))
                .executes(context -> dispatch(context.getSource(), arguments(canonical, context.getArgument(OPTIONS_ARGUMENT, String.class)))));

        LiteralCommandNode<CommandSourceStack> node = builder.build();
        if (!alias) {
            return node;
        }

        // Literal nodes always suggest themselves; this subclass hides the alias again when the config toggle is off.
        AliasLiteralNode aliasNode = new AliasLiteralNode(literal, node.getCommand(), node.getRequirement());
        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            aliasNode.addChild(child);
        }
        return aliasNode;
    }

    /**
     * Returns the canonical dash flags a subcommand accepts. They are literal child nodes so the client can suggest
     * them after one space following the subcommand, independently of server suggestion providers.
     */
    static List<String> literalFlagsFor(String canonical) {
        return switch (canonical) {
            case "lookup" -> List.of("-u", "-t", "-r", "-c", "-a", "-i", "-e", "-f", "-p");
            case "page" -> List.of("-p");
            case "near" -> List.of("-u", "-t", "-r", "-c", "-a", "-i", "-e");
            case "rollback", "restore" -> List.of("-u", "-t", "-r", "-c", "-a", "-i", "-e");
            case "purge" -> List.of("-t", "-r", "-i", "-e", "-a");
            default -> List.of();
        };
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildLiteralFlag(String canonical, String flag) {
        return Commands.literal(flag)
                .then(Commands.argument(OPTIONS_ARGUMENT, StringArgumentType.greedyString())
                        .suggests((context, builder) -> suggestAfterFlag(context.getSource(), canonical, flag, builder))
                        .executes(context -> dispatch(context.getSource(),
                                arguments(canonical, flag, context.getArgument(OPTIONS_ARGUMENT, String.class)))));
    }

    private RequiredArgumentBuilder<CommandSourceStack, String> buildFlag(String canonical, Flag flag) {
        String argument = flag.argumentName();
        RequiredArgumentBuilder<CommandSourceStack, String> node = Commands.argument(argument, flag.type())
                .executes(context -> dispatch(context.getSource(),
                        new String[] { canonical, context.getArgument(argument, String.class) }));

        node.then(Commands.argument(REMAINING_ARGUMENT, StringArgumentType.greedyString())
                .suggests((context, builder) -> suggestAfterFlag(context.getSource(), canonical, context.getArgument(argument, String.class), builder))
                .executes(context -> dispatch(context.getSource(), arguments(canonical,
                        context.getArgument(argument, String.class), context.getArgument(REMAINING_ARGUMENT, String.class)))));

        return node;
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
     * Asks the plugin's {@code CommandSuggestions} implementation for option suggestions and appends them at the
     * last token boundary, so Brigadier replaces only the token currently being typed (the greedy argument spans all
     * option tokens).
     */
    private CompletableFuture<Suggestions> suggestOptions(CommandSourceStack source, String name, List<Flag> flags, SuggestionsBuilder builder) {
        String first = firstToken(builder.getRemaining());
        if (first != null) {
            for (Flag flag : flags) {
                if (flag.type().matches(first)) {
                    // The typed argument node for this flag produces the suggestions; avoid duplicates.
                    return builder.buildFuture();
                }
            }
        }
        return suggest(source, builder, suggestionArguments(name, builder.getRemaining()), new HashSet<>(literalFlagsFor(name)));
    }

    private CompletableFuture<Suggestions> suggestAfterFlag(CommandSourceStack source, String name, String flag, SuggestionsBuilder builder) {
        return suggest(source, builder, suggestionArguments(name, flag, builder.getRemaining()));
    }

    /**
     * Option suggestions for an alias invocation when aliases are not registered as literals. A bare alias or a
     * partially typed canonical name must stay a plain literal completion.
     */
    private CompletableFuture<Suggestions> suggestLegacy(CommandSourceStack source, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining();
        if (remaining.indexOf(' ') < 0) {
            return builder.buildFuture();
        }
        return suggest(source, builder, tokenArguments(remaining));
    }

    private CompletableFuture<Suggestions> suggest(CommandSourceStack source, SuggestionsBuilder builder, String[] args) {
        return suggest(source, builder, args, Set.of());
    }

    private CompletableFuture<Suggestions> suggest(CommandSourceStack source, SuggestionsBuilder builder, String[] args, Set<String> excludedTexts) {
        CommandSender sender = source.getSender();
        Plugin plugin = getPlugin();
        if (plugin == null) {
            return builder.buildFuture();
        }

        SuggestionsBuilder offsetBuilder = builder.createOffset(builder.getInput().lastIndexOf(' ') + 1);
        try {
            Object suggestionProvider = getSuggestionProvider(plugin);
            Object result = sharedSuggestMethod.invoke(suggestionProvider, sender, (Object) args);
            if (result instanceof Collection<?> suggestions) {
                for (Object suggestion : suggestions) {
                    if (suggestion == null) {
                        continue;
                    }
                    String text = suggestion.toString();
                    if (!excludedTexts.contains(text)) {
                        offsetBuilder.suggest(text);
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
     * Builds the token array the {@code CommandSuggestions} implementation expects for an option argument: the
     * canonical subcommand name followed by the option tokens. A trailing separator contributes an empty token,
     * which the handler uses to detect that a new token may start.
     */
    static String[] suggestionArguments(String name, String remaining) {
        List<String> tokens = new ArrayList<>();
        tokens.add(name);
        tokens.addAll(Arrays.asList(tokenArguments(remaining)));
        return tokens.toArray(new String[0]);
    }

    /**
     * Builds the suggestion token array after a typed flag: the canonical subcommand name, the flag token, then the
     * remaining tokens.
     */
    static String[] suggestionArguments(String name, String flag, String remaining) {
        List<String> tokens = new ArrayList<>();
        tokens.add(name);
        tokens.add(flag);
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

    /**
     * Builds the dispatch token array for an invocation that starts with a typed flag.
     */
    static String[] arguments(String name, String flag, String raw) {
        List<String> tokens = new ArrayList<>();
        tokens.add(name);
        tokens.add(flag);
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

    private static String firstToken(String text) {
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        int separator = trimmed.indexOf(' ');
        return separator < 0 ? trimmed : trimmed.substring(0, separator);
    }

    /**
     * Reads {@code Config.COMMAND_ALIASES_IN_COMPLETION} from the plugin classloader. Only completion is gated: alias
     * literals always stay in the command tree (so {@code /co l} and friends keep working) and are suppressed from
     * suggestions while the toggle is off. The command tree is sent on join, so a reconnect picks up a reload.
     */
    private static boolean aliasesEnabled() {
        Plugin plugin = getPlugin();
        if (plugin == null) {
            return false;
        }
        try {
            ClassLoader classLoader = plugin.getClass().getClassLoader();
            if (sharedConfigLoader != classLoader) {
                Class<?> configClass = Class.forName(CONFIG_CLASS, true, classLoader);
                sharedGetGlobalMethod = configClass.getMethod("getGlobal");
                sharedAliasesField = configClass.getField(ALIASES_FIELD);
                sharedConfigLoader = classLoader;
            }
            Object global = sharedGetGlobalMethod.invoke(null);
            return Boolean.TRUE.equals(sharedAliasesField.get(global));
        }
        catch (ReflectiveOperationException e) {
            return false;
        }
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

    private static synchronized Object getSuggestionProvider(Plugin plugin) throws ReflectiveOperationException {
        ClassLoader classLoader = plugin.getClass().getClassLoader();
        if (sharedSuggestionProvider == null || sharedSuggestionLoader != classLoader) {
            Class<?> suggestionsInterface = Class.forName(SUGGESTIONS_INTERFACE, true, classLoader);
            sharedSuggestMethod = suggestionsInterface.getMethod("suggest", CommandSender.class, String[].class);
            sharedSuggestionProvider = Class.forName(TAB_HANDLER_CLASS, true, classLoader).getDeclaredConstructor().newInstance();
            sharedSuggestionLoader = classLoader;
        }
        return sharedSuggestionProvider;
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

    private record Subcommand(String name, Predicate<CommandSender> permission, List<String> aliases, List<Flag> flags) {
    }

    private record Flag(String argumentName, FlagArgumentType type) {
    }

    /**
     * Alias literal that is only suggested while {@code command-aliases-in-completion} is enabled. The literal stays
     * in the command tree so the alias keeps parsing, but Brigadier's literal suggestion code does not evaluate
     * requirements, so the suggestion side is gated here.
     */
    private static final class AliasLiteralNode extends LiteralCommandNode<CommandSourceStack> {

        private AliasLiteralNode(String literal, com.mojang.brigadier.Command<CommandSourceStack> command, Predicate<CommandSourceStack> requirement) {
            super(literal, command, requirement, null, null, false);
        }

        @Override
        public CompletableFuture<Suggestions> listSuggestions(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
            if (!aliasesEnabled()) {
                return Suggestions.empty();
            }
            return super.listSuggestions(context, builder);
        }
    }
}
