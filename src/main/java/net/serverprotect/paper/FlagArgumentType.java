package net.serverprotect.paper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import com.mojang.brigadier.LiteralMessage;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;

import io.papermc.paper.command.brigadier.argument.CustomArgumentType;

/**
 * Typed Brigadier argument for the common dash-style flags of a ServerProtect subcommand ({@code -t 1h},
 * {@code -u Notch}, {@code -r 5}). The flag token is kept separate from its value so the whole command stays in one
 * consistent dash-flag format. Suggestions for the value are produced by the greedy remaining-argument node through
 * the normal suggestion handler.
 * <p>
 * The type only parses the flag token (up to the next space); the remaining option tokens are handled by a greedy
 * argument that the command tree attaches as a child of this node.
 */
final class FlagArgumentType implements CustomArgumentType<String, String> {

    private static final ArgumentType<String> NATIVE_TYPE = StringArgumentType.word();

    enum Kind {
        TIME,
        USER,
        RADIUS
    }

    private static final String[] DIGITS = { "0", "1", "2", "3", "4", "5", "6", "7", "8", "9" };
    private static final String[] UNITS = { "w", "d", "h", "m", "s" };
    private static final SimpleCommandExceptionType INVALID_FLAG = new SimpleCommandExceptionType(
            new LiteralMessage("Expected a time (-t), user (-u) or radius (-r) flag"));

    private final Kind kind;
    private final List<String> prefixes;
    private final boolean worldFirst;

    FlagArgumentType(Kind kind, List<String> prefixes) {
        this(kind, prefixes, false);
    }

    FlagArgumentType(Kind kind, List<String> prefixes, boolean worldFirst) {
        this.kind = kind;
        this.prefixes = List.copyOf(prefixes);
        this.worldFirst = worldFirst;
    }

    /**
     * Returns whether the token starts with one of this flag's prefixes, ignoring case.
     */
    boolean matches(String token) {
        return matchingPrefix(token) != null;
    }

    @Override
    public ArgumentType<String> getNativeType() {
        return NATIVE_TYPE;
    }

    @Override
    public String parse(StringReader reader) throws CommandSyntaxException {
        int start = reader.getCursor();
        while (reader.canRead() && reader.peek() != ' ') {
            reader.skip();
        }
        String token = reader.getString().substring(start, reader.getCursor());
        if (!matches(token)) {
            reader.setCursor(start);
            throw INVALID_FLAG.createWithContext(reader);
        }
        return token;
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> context, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining();
        int space = remaining == null ? -1 : remaining.indexOf(' ');
        if (space < 0 || matchingPrefix(remaining.substring(0, space)) == null) {
            // Partial flag tokens are suggested by the greedy "options" sibling.
            return builder.buildFuture();
        }
        String typed = remaining.substring(space + 1);
        int lastSpace = typed.lastIndexOf(' ');
        if (lastSpace >= 0) {
            typed = typed.substring(lastSpace + 1);
        }
        SuggestionsBuilder target = builder.createOffset(builder.getStart() + remaining.lastIndexOf(' ') + 1);
        switch (kind) {
            case TIME:
                suggestTime(target, typed);
                break;
            case USER:
                suggestUsers(target, typed);
                break;
            case RADIUS:
                suggestRadius(target, typed);
                break;
        }
        return target.buildFuture();
    }

    private static void suggestTime(SuggestionsBuilder builder, String value) {
        if (!isDigits(value)) {
            return;
        }
        if (value.isEmpty()) {
            for (String digit : DIGITS) {
                suggestIfMatching(builder, digit, value);
            }
            return;
        }
        for (String unit : UNITS) {
            suggestIfMatching(builder, value + unit, value);
        }
    }

    private static void suggestUsers(SuggestionsBuilder builder, String remaining) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            suggestIfMatching(builder, player.getName(), remaining);
        }
    }

    private void suggestRadius(SuggestionsBuilder builder, String value) {
        if (worldFirst || value.startsWith("#")) {
            suggestWorlds(builder, value);
        }
        else if (isDigits(value) && value.length() < 2) {
            for (String digit : DIGITS) {
                suggestIfMatching(builder, value + digit, value);
            }
        }
    }

    private void suggestWorlds(SuggestionsBuilder builder, String typed) {
        suggestIfMatching(builder, "#global", typed);
        if (!worldFirst && Bukkit.getPluginManager().getPlugin("WorldEdit") != null) {
            suggestIfMatching(builder, "#worldedit", typed);
        }
        List<String> worlds = new ArrayList<>();
        for (World world : Bukkit.getWorlds()) {
            worlds.add(world.getName());
        }
        for (String world : worlds) {
            suggestIfMatching(builder, "#" + world, typed);
        }
    }

    private static void suggestIfMatching(SuggestionsBuilder builder, String suggestion, String typed) {
        if (startsWithIgnoreCase(suggestion, typed)) {
            builder.suggest(suggestion);
        }
    }

    private String matchingPrefix(String token) {
        if (token == null) {
            return null;
        }
        for (String prefix : prefixes) {
            if (equalsIgnoreCase(token, prefix)) {
                return token;
            }
        }
        return null;
    }

    private static boolean equalsIgnoreCase(String value, String expected) {
        return value.length() == expected.length() && value.regionMatches(true, 0, expected, 0, expected.length());
    }

    private static boolean startsWithIgnoreCase(String value, String prefix) {
        return value.length() >= prefix.length() && value.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    private static boolean isDigits(String value) {
        for (int index = 0; index < value.length(); index++) {
            if (!Character.isDigit(value.charAt(index))) {
                return false;
            }
        }
        return true;
    }
}
