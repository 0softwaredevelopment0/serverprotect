package net.serverprotect.listener.player.inspector;

import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.lookup.InteractionLookup;
import net.serverprotect.utility.Chat;

public class InteractionInspector extends BaseInspector {

    public void performInteractionLookup(Player player, Block block) {
        World world = block != null ? block.getWorld() : null;
        if (world == null && player != null) {
            world = player.getWorld();
        }
        int rows = lookupRows(world);
        long inspectGeneration = ConfigHandler.inspectSessionStore().generation();
        startInspection(player, () -> withStatement(player, (connection, statement) -> {
            String results = InteractionLookup.performLookup(null, statement, block, player, 0, 1, rows, inspectGeneration);
            Chat.sendLookupComponents(player, results);
        }));
    }

    private static int lookupRows(World world) {
        int rows = Config.lookupRows(world);
        return rows > 0 ? rows : Config.DEFAULT_LOOKUP_ROWS;
    }
}
