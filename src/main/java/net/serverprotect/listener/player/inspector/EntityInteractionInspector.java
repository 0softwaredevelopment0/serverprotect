package net.serverprotect.listener.player.inspector;

import java.util.List;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.lookup.EntityInteractionLookup;
import net.serverprotect.database.statement.EntitySpawnStatement;
import net.serverprotect.model.lookup.LookupSession;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.LookupThrottle;

public class EntityInteractionInspector extends BaseInspector {

    public void performLookup(Player player, UUID entityUuid, Location location) {
        int rows = lookupRows(player, location);
        long inspectGeneration = ConfigHandler.inspectSessionStore().generation();
        startInspection(player, () -> {
            String name = ConfigHandler.sessionIdentity(player);
            LookupThrottle.publish(name, () -> {
                if (!ConfigHandler.inspectSessionStore().removeIfCurrent(inspectGeneration, name)) {
                    return;
                }
                ConfigHandler.lookupEntityInteraction.remove(name);
                ConfigHandler.lookupEntityContainer.remove(name);
                if (!Integer.valueOf(LookupSession.STANDARD_LOOKUP).equals(ConfigHandler.lookupType.get(name))) {
                    ConfigHandler.lookupType.remove(name);
                }
            });
            withStatement(player, (connection, statement) -> {
                Integer entitySpawnRowId = EntitySpawnStatement.findRowIdByUuid(connection, entityUuid);
                List<String> results = EntityInteractionLookup.performLookup(null, statement, player, 1, rows, entitySpawnRowId, location, inspectGeneration);
                Chat.sendLookupComponents(player, results);
            });
        });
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
