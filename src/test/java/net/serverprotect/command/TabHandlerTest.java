package net.serverprotect.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class TabHandlerTest {

    private TabHandler tabHandler;
    private Player player;

    @BeforeEach
    void setUp() {
        tabHandler = new TabHandler(CommandRouter.createDefault());
        player = mock(Player.class);
        when(player.getName()).thenReturn("Tester");
        when(player.hasPermission(anyString())).thenReturn(true);
    }

    /**
     * Without any arguments the command label itself is all that has been typed, so the first-level subcommands are
     * the valid completions.
     */
    @Test
    void offersSubcommandsForEmptyArguments() {
        List<String> completions = tabHandler.onTabComplete(player, null, "co", new String[0]);

        assertTrue(completions.contains("help"));
        assertTrue(completions.contains("inspect"));
        assertTrue(completions.contains("lookup"));
    }

    @Test
    void filtersSubcommandsWhileTyping() {
        List<String> completions = tabHandler.onTabComplete(player, null, "co", new String[] { "h" });

        assertEquals(List.of("help"), completions);
    }
}
