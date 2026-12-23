package net.serverprotect.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.mockito.MockedStatic;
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
        List<String> completions = tabHandler.suggest(player, new String[0]);

        assertTrue(completions.contains("help"));
        assertTrue(completions.contains("inspect"));
        assertTrue(completions.contains("lookup"));
    }

    @Test
    void filtersSubcommandsWhileTyping() {
        List<String> completions = tabHandler.suggest(player, new String[] { "h" });

        assertEquals(List.of("help"), completions);
    }

    @Test
    void suggestsDashFlagValuesWithoutAColonPrefix() {
        List<String> time = tabHandler.suggest(player, new String[] { "lookup", "-t", "" });
        assertTrue(time.contains("0"), "expected time digit suggestions, got " + time);
        assertTrue(time.contains("1"), "expected time digit suggestions, got " + time);

        List<String> timeUnits = tabHandler.suggest(player, new String[] { "lookup", "-t", "1" });
        assertTrue(timeUnits.contains("1s"), "expected time unit suggestions, got " + timeUnits);
        assertTrue(timeUnits.contains("1h"), "expected time unit suggestions, got " + timeUnits);
    }

    @Test
    void suggestsRemainingDashFlagsAfterAValue() {
        List<String> completions = tabHandler.suggest(player, new String[] { "rollback", "-t", "1s", "" });
        assertTrue(completions.contains("-r"), "expected remaining dash flags, got " + completions);
        assertTrue(completions.contains("-u"), "expected remaining dash flags, got " + completions);
        assertTrue(!completions.contains("-t"), "already used flag must not be suggested again");

        assertTrue(completions.contains("-c"), "expected coordinate flag, got " + completions);
    }

    @Test
    void suggestsAllOnlinePlayersAgainAfterEachCommaInUserList() {
        Player online = mock(Player.class);
        when(online.getName()).thenReturn("Rizer001");
        try (MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(Bukkit::getOnlinePlayers).thenReturn(List.of(player, online));

            List<String> afterComma = tabHandler.suggest(player, new String[] { "lookup", "-u", "rizer001," });
            assertEquals(List.of("rizer001,Tester", "rizer001,Rizer001"), afterComma);

            List<String> secondComma = tabHandler.suggest(player, new String[] { "lookup", "-u", "rizer001,tester," });
            assertEquals(List.of("rizer001,tester,Tester", "rizer001,tester,Rizer001"), secondComma);

            List<String> filtered = tabHandler.suggest(player, new String[] { "lookup", "-u", "rizer001,tester,ri" });
            assertEquals(List.of("rizer001,tester,Rizer001"), filtered);
        }
    }
}
