package net.serverprotect.listener.player.inspector;

import java.util.List;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.lookup.SignMessageLookup;
import net.serverprotect.utility.Chat;

public class SignInspector extends BaseInspector {

    public void performSignLookup(Player player, Location location) {
        int rows = lookupRows(player, location);
        long inspectGeneration = ConfigHandler.inspectSessionStore().generation();
        startInspection(player, () -> withStatement(player, (connection, statement) -> {
            List<String> results = SignMessageLookup.performLookup(null, statement, location, player, 1, rows, inspectGeneration);
            Chat.sendSignLookupComponents(player, results);
        }));
    }

    private static int lookupRows(Player player, Location location) {
        World world = null;
        if (location != null) {
            try {
                world = location.getWorld();
            }
            catch (IllegalArgumentException ignored) {
            }
        }
        if (world == null && player != null) {
            world = player.getWorld();
        }
        int rows = Config.lookupRows(world);
        return rows > 0 ? rows : Config.DEFAULT_LOOKUP_ROWS;
    }
}
