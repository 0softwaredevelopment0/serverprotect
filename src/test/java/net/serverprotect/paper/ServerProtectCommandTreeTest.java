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
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import io.papermc.paper.command.brigadier.CommandSourceStack;

class ServerProtectCommandTreeTest {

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
    void keepsAliasesOutOfTheLiteralList() {
        LiteralCommandNode<CommandSourceStack> root = build("co");

        List<String> literals = new ArrayList<>();
        for (CommandNode<CommandSourceStack> child : root.getChildren()) {
            if (child instanceof LiteralCommandNode) {
                literals.add(child.getName());
            }
        }
        assertEquals(List.of("apply", "cancel", "consumer", "give", "help", "inspect", "lookup", "migrate-db", "near",
                "network-debug", "page", "purge", "reload", "restore", "rollback", "status", "teleport", "undo"), literals);
        assertNull(root.getChild("l"));
        assertNull(root.getChild("rb"));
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
    void buildsSuggestionArgumentArrays() {
        assertArrayEquals(new String[] { "lookup", "" }, ServerProtectCommandTree.suggestionArguments("lookup", ""));
        assertArrayEquals(new String[] { "lookup", "" }, ServerProtectCommandTree.suggestionArguments("lookup", " "));
        assertArrayEquals(new String[] { "lookup", "u:No" }, ServerProtectCommandTree.suggestionArguments("lookup", "u:No"));
        assertArrayEquals(new String[] { "lookup", "t:1h", "" }, ServerProtectCommandTree.suggestionArguments("lookup", "t:1h "));
        assertArrayEquals(new String[] { "lookup", "t:1h", "u:No" }, ServerProtectCommandTree.suggestionArguments("lookup", "t:1h  u:No"));
    }

    @Test
    void buildsAliasSuggestionArgumentArrays() {
        assertArrayEquals(new String[] { "" }, ServerProtectCommandTree.tokenArguments(""));
        assertArrayEquals(new String[] { "l", "" }, ServerProtectCommandTree.tokenArguments("l "));
        assertArrayEquals(new String[] { "l", "u:No" }, ServerProtectCommandTree.tokenArguments("l u:No"));
    }

    @Test
    void buildsDispatchArgumentArrays() {
        assertArrayEquals(new String[] { "lookup" }, ServerProtectCommandTree.arguments("lookup", ""));
        assertArrayEquals(new String[] { "lookup", "t:1h" }, ServerProtectCommandTree.arguments("lookup", " t:1h "));
        assertArrayEquals(new String[] { "purge", "t:", "1h" }, ServerProtectCommandTree.arguments("purge", "t: 1h"));
    }

    @Test
    void suggestsLookupParametersAfterTheLiteral() {
        withMockServer(() -> {
            Suggestions suggestions = complete("co lookup ");
            List<String> texts = texts(suggestions);
            assertTrue(texts.contains("user:"), "expected parameter suggestions, got " + texts);
            assertTrue(texts.contains("time:"));
            assertFalse(texts.contains("lookup"), "the literal itself must not be suggested again");
        });
    }

    @Test
    void suggestsLookupParametersAfterTheAlias() {
        withMockServer(() -> {
            Suggestions suggestions = complete("co l ");
            List<String> texts = texts(suggestions);
            assertTrue(texts.contains("user:"), "expected parameter suggestions for the alias, got " + texts);
            assertTrue(texts.contains("time:"));
        });
    }

    @Test
    void suggestsOnlyLiteralsRightAfterTheLabel() {
        withMockServer(() -> {
            List<String> texts = texts(complete("co "));
            assertTrue(texts.contains("lookup"));
            assertTrue(texts.contains("rollback"));
            assertFalse(texts.contains("user:"), "option parameters must not be suggested at the first level");
            assertFalse(texts.contains("l"), "aliases stay out of the literal completion list");
        });
    }

    @Test
    void replacesOnlyTheCurrentOptionToken() {
        withMockServer(() -> {
            Suggestions suggestions = complete("co lookup t:1h a:b");
            assertFalse(suggestions.getList().isEmpty());
            for (var suggestion : suggestions.getList()) {
                assertEquals("a:b".length(), suggestion.getRange().getEnd() - suggestion.getRange().getStart(),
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
        try (MockedStatic<Bukkit> bukkit = Mockito.mockStatic(Bukkit.class)) {
            Plugin plugin = mock(Plugin.class);
            when(plugin.isEnabled()).thenReturn(true);
            when(plugin.getLogger()).thenReturn(Logger.getLogger("ServerProtectTest"));
            PluginManager pluginManager = mock(PluginManager.class);
            when(pluginManager.getPlugin("ServerProtect")).thenReturn(plugin);
            when(Bukkit.getPluginManager()).thenReturn(pluginManager);
            when(Bukkit.getOnlinePlayers()).thenReturn(Collections.emptyList());
            action.run();
        }
    }
}
