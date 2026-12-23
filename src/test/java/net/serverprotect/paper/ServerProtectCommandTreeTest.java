package net.serverprotect.paper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.papermc.paper.command.brigadier.CommandSourceStack;
import net.serverprotect.config.Config;

class ServerProtectCommandTreeTest {

    @AfterEach
    void resetConfig() {
        Config.getGlobal().COMMAND_ALIASES_IN_COMPLETION = false;
    }

    private static LiteralCommandNode<CommandSourceStack> build(String label) {
        return new ServerProtectCommandTree(label, "serverprotect.co").build();
    }

    @Test
    void exposesCanonicalSubcommandsAsLiterals() {
        LiteralCommandNode<CommandSourceStack> root = build("co");

        assertEquals("co", root.getLiteral());
        for (String name : List.of("help", "inspect", "rollback", "restore", "apply", "cancel", "undo", "lookup", "near",
                "page", "purge", "reload", "status", "teleport", "give", "consumer", "network-debug", "migrate-db")) {
            CommandNode<CommandSourceStack> subcommand = root.getChild(name);
            assertNotNull(subcommand, "missing subcommand literal " + name);
            assertTrue(subcommand instanceof LiteralCommandNode, name + " should be a literal");
        }
    }

    @Test
    void registersAliasesAsLiterals() {
        LiteralCommandNode<CommandSourceStack> root = build("co");

        assertNotNull(root.getChild("l"));
        assertNotNull(root.getChild("rb"));
        assertNotNull(root.getChild("pg"));
    }

    @Test
    void everySubcommandAcceptsGreedyOptions() {
        LiteralCommandNode<CommandSourceStack> root = build("co");

        for (CommandNode<CommandSourceStack> child : root.getChildren()) {
            if (child instanceof LiteralCommandNode) {
                assertNotNull(child.getChild("options"), child.getName() + " should accept option tokens");
            }
            else {
                assertEquals("legacy", child.getName(), "only the alias fallback should be an argument");
            }
        }
    }

    @Test
    void commonFlagsAreTypedArgumentsWithAGreedyRemainder() {
        LiteralCommandNode<CommandSourceStack> root = build("co");
        CommandNode<CommandSourceStack> lookup = root.getChild("lookup");

        for (String flag : List.of("time", "user", "radius")) {
            CommandNode<CommandSourceStack> node = lookup.getChild(flag);
            assertNotNull(node, "missing typed flag " + flag);
            assertNotNull(node.getChild("remaining"), flag + " should have a greedy remainder");
        }

        CommandNode<CommandSourceStack> purge = root.getChild("purge");
        assertNotNull(purge.getChild("time"));
        assertNotNull(purge.getChild("radius"));
        assertNull(purge.getChild("user"), "purge does not accept a user flag");
    }

    @Test
    void buildsSuggestionArgumentArrays() {
        assertArrayEquals(new String[] { "lookup", "" }, ServerProtectCommandTree.suggestionArguments("lookup", ""));
        assertArrayEquals(new String[] { "lookup", "" }, ServerProtectCommandTree.suggestionArguments("lookup", " "));
        assertArrayEquals(new String[] { "lookup", "-u", "No" }, ServerProtectCommandTree.suggestionArguments("lookup", "-u No"));
        assertArrayEquals(new String[] { "lookup", "-t", "1h", "" }, ServerProtectCommandTree.suggestionArguments("lookup", "-t 1h "));
        assertArrayEquals(new String[] { "lookup", "-t", "1h", "-u", "No" }, ServerProtectCommandTree.suggestionArguments("lookup", "-t 1h  -u No"));
    }

    @Test
    void buildsSuggestionArgumentArraysAfterATypedFlag() {
        assertArrayEquals(new String[] { "lookup", "-t", "" }, ServerProtectCommandTree.suggestionArguments("lookup", "-t", ""));
        assertArrayEquals(new String[] { "lookup", "-t", "1h", "" }, ServerProtectCommandTree.suggestionArguments("lookup", "-t", "1h "));
        assertArrayEquals(new String[] { "lookup", "-t", "1h", "-u", "No" }, ServerProtectCommandTree.suggestionArguments("lookup", "-t", "1h -u No"));
    }

    @Test
    void buildsAliasSuggestionArgumentArrays() {
        assertArrayEquals(new String[] { "" }, ServerProtectCommandTree.tokenArguments(""));
        assertArrayEquals(new String[] { "l", "" }, ServerProtectCommandTree.tokenArguments("l "));
        assertArrayEquals(new String[] { "l", "-u", "No" }, ServerProtectCommandTree.tokenArguments("l -u No"));
    }

    @Test
    void buildsDispatchArgumentArrays() {
        assertArrayEquals(new String[] { "lookup" }, ServerProtectCommandTree.arguments("lookup", ""));
        assertArrayEquals(new String[] { "lookup", "-t", "1h" }, ServerProtectCommandTree.arguments("lookup", " -t 1h "));
        assertArrayEquals(new String[] { "purge", "-t", "1h" }, ServerProtectCommandTree.arguments("purge", "-t", "1h"));
        assertArrayEquals(new String[] { "lookup", "-t", "1h", "-u", "No" }, ServerProtectCommandTree.arguments("lookup", "-t", "1h -u No"));
    }

    @Test
    void exposesDashFlagsAsLiteralChildren() {
        LiteralCommandNode<CommandSourceStack> root = build("co");
        CommandNode<CommandSourceStack> lookup = root.getChild("lookup");
        CommandNode<CommandSourceStack> rollback = root.getChild("rollback");
        CommandNode<CommandSourceStack> purge = root.getChild("purge");

        for (String flag : List.of("-u", "-t", "-r", "-c", "-a", "-i", "-e", "-f", "-p")) {
            CommandNode<CommandSourceStack> child = lookup.getChild(flag);
            assertNotNull(child, "missing literal flag " + flag + " on lookup");
            assertTrue(child instanceof LiteralCommandNode, flag + " should be a literal");
        }
        for (String flag : List.of("-u", "-t", "-r", "-c", "-a", "-i", "-e")) {
            assertNotNull(rollback.getChild(flag), "missing literal flag " + flag + " on rollback");
        }
        for (String flag : List.of("-t", "-r", "-i", "-e", "-a")) {
            assertNotNull(purge.getChild(flag), "missing literal flag " + flag + " on purge");
        }
        assertNull(purge.getChild("-u"), "purge does not accept a user flag");
    }

    @Test
    void suggestsLookupParametersAfterTheLiteral() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co lookup "));
            assertTrue(texts.contains("-u"), "expected dash parameter suggestions, got " + texts);
            assertTrue(texts.contains("-t"));
            assertTrue(texts.contains("-r"));
            assertTrue(texts.contains("-a"));
            assertTrue(texts.contains("-i"));
            assertTrue(texts.contains("-e"));
            assertEquals(1, Collections.frequency(texts, "-t"), "flag suggestions must not duplicate, got " + texts);
            assertFalse(texts.contains("lookup"), "the literal itself must not be suggested again");
        });
    }

    @Test
    void suggestsFlagsAfterTheRollbackLiteralWithOneSpace() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co rollback "));
            assertTrue(texts.contains("-u"), "expected dash parameter suggestions, got " + texts);
            assertTrue(texts.contains("-t"));
            assertTrue(texts.contains("-r"));
            assertTrue(texts.contains("-c"));
            assertTrue(texts.contains("-a"));
            assertTrue(texts.contains("-i"));
            assertTrue(texts.contains("-e"));
            assertEquals(1, Collections.frequency(texts, "-u"), "flag suggestions must not duplicate, got " + texts);
        });
    }

    @Test
    void suggestsLookupParametersAfterTheAlias() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co l "));
            assertTrue(texts.contains("-u"), "expected dash parameter suggestions for the alias, got " + texts);
            assertTrue(texts.contains("-t"));
        });
    }

    @Test
    void suggestsOnlyLiteralsRightAfterTheLabel() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co "));
            assertTrue(texts.contains("lookup"));
            assertTrue(texts.contains("rollback"));
            assertFalse(texts.contains("-u"), "option parameters must not be suggested at the first level");
            assertFalse(texts.contains("l"), "aliases stay out of the completion list by default");
            assertFalse(texts.contains("rb"));
        });
    }

    @Test
    void showsAliasesWhenTheConfigToggleIsEnabled() {
        Config.getGlobal().COMMAND_ALIASES_IN_COMPLETION = true;
        withMockServer(() -> {
            List<String> texts = texts(complete("co "));
            assertTrue(texts.contains("l"), "alias l should be shown, got " + texts);
            assertTrue(texts.contains("rb"));
            assertTrue(texts.contains("pg"));
        });
    }

    @Test
    void suggestsNativeTimeNumbersAndUnits() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co lookup -t 1"));
            assertTrue(texts.contains("1d"), "expected time unit suggestions, got " + texts);
            assertTrue(texts.contains("1h"));

            List<String> digits = texts(complete("co lookup -t "));
            assertTrue(digits.contains("0"), "expected digit suggestions, got " + digits);
            assertEquals(1, Collections.frequency(digits, "0"), "flag suggestions must not duplicate");
        });
    }

    @Test
    void suggestsNativeRadiusNumbers() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co lookup -r 1"));
            assertTrue(texts.contains("10"), "expected radius suggestions, got " + texts);
            assertTrue(texts.contains("19"));
        });
    }

    @Test
    void suggestsOnlinePlayersForTheUserFlag() {
        Player tester = mock(Player.class);
        when(tester.getName()).thenReturn("Tester");
        withMockServer(List.of(tester), () -> {
            List<String> direct = texts(complete("co lookup -u Te"));
            assertTrue(direct.contains("Tester"), "expected player suggestions, got " + direct);

            List<String> afterTime = texts(complete("co lookup -t 1h -u Te"));
            assertTrue(afterTime.contains("Tester"), "expected player suggestions after a typed flag, got " + afterTime);
        });
    }

    @Test
    void replacesOnlyTheCurrentOptionToken() {
        withMockServer(() -> {
            Suggestions suggestions = complete("co lookup -t 1h -a b");
            assertFalse(suggestions.getList().isEmpty());
            for (var suggestion : suggestions.getList()) {
                assertEquals("b".length(), suggestion.getRange().getEnd() - suggestion.getRange().getStart(),
                        "suggestion " + suggestion.getText() + " should replace only the current token");
            }
        });
    }

    private static Suggestions complete(String input) {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        dispatcher.getRoot().addChild(build("co"));
        return dispatcher.getCompletionSuggestions(dispatcher.parse(input, mockSource()), input.length()).join();
    }

    private static List<String> texts(Suggestions suggestions) {
        List<String> texts = new ArrayList<>();
        for (var suggestion : suggestions.getList()) {
            texts.add(suggestion.getText());
        }
        return texts;
    }

    private static CommandSourceStack mockSource() {
        Player player = mock(Player.class);
        when(player.getName()).thenReturn("Tester");
        when(player.hasPermission(anyString())).thenReturn(true);
        CommandSourceStack source = mock(CommandSourceStack.class);
        when(source.getSender()).thenReturn((CommandSender) player);
        return source;
    }

    private static void withMockServer(Runnable action) {
        withMockServer(Collections.emptyList(), action);
    }

    private static void withMockServer(Collection<? extends Player> onlinePlayers, Runnable action) {
        try (MockedStatic<Bukkit> bukkit = Mockito.mockStatic(Bukkit.class)) {
            Plugin plugin = mock(Plugin.class);
            when(plugin.isEnabled()).thenReturn(true);
            when(plugin.getLogger()).thenReturn(Logger.getLogger("ServerProtectTest"));
            PluginManager pluginManager = mock(PluginManager.class);
            when(pluginManager.getPlugin("ServerProtect")).thenReturn(plugin);
            when(Bukkit.getPluginManager()).thenReturn(pluginManager);
            when(Bukkit.getOnlinePlayers()).thenReturn((Collection) onlinePlayers);
            when(Bukkit.getWorlds()).thenReturn(Collections.emptyList());
            action.run();
        }
    }
}
