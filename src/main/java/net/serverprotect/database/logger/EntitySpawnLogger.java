package net.serverprotect.database.logger;


import org.bukkit.Location;
import org.bukkit.entity.EntityType;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.statement.BlockStatement;
import net.serverprotect.database.statement.EntitySpawnStatement;
import net.serverprotect.database.statement.UserStatement;
import net.serverprotect.event.ServerProtectPreLogEvent;
import net.serverprotect.model.action.LookupActions;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;
import net.serverprotect.utility.EntityUtils;
import net.serverprotect.utility.WorldUtils;

public final class EntitySpawnLogger {

    private EntitySpawnLogger() {
        throw new IllegalStateException("Database class");
    }

    public static EntitySpawnIdentity logIdentity(ConsumerWriteBatch batch, String user, EntitySpawnData data, EntitySpawnIdentity existingIdentity) throws Exception {
        if (existingIdentity != null && existingIdentity.hasSpawnLog()) {
            return existingIdentity;
        }
        if (ConfigHandler.isBlacklisted(user)) {
            return null;
        }

        EntityType type = data.getEntityType();
        if (type == null || ConfigHandler.isBlacklisted(user, type.getKey().toString())) {
            return null;
        }

        Location initialLocation = data.getLocation();
        ServerProtectPreLogEvent event = LoggerPreLog.fire(user, initialLocation, ServerProtectPreLogEvent.Action.ENTITY_SPAWN, LookupActions.ENTITY_SPAWN, null, type, null);
        if (event == null || ConfigHandler.isFilterBlacklisted(event.getUser(), type.getKey().toString())) {
            return null;
        }

        int time = (int) (System.currentTimeMillis() / 1000L);
        int userId = UserStatement.getId(batch, event.getUser(), true);
        Location location = event.getLocation();
        int worldId = WorldUtils.getWorldId(location.getWorld().getName());
        int entityId = EntityUtils.getEntityId(type);

        EntitySpawnIdentity[] identity = { existingIdentity };
        batch.executeAtomically("entity_spawn_log", () -> {
            if (identity[0] == null) {
                int trackingRowId = EntitySpawnStatement.insert(batch, time, data, location);
                identity[0] = new EntitySpawnIdentity(trackingRowId, data.getUuid(), worldId, location.getX(), location.getY(), location.getZ());
            }
            long blockRowId = BlockStatement.insertImmediate(batch, time, userId, worldId, location.getBlockX(), location.getBlockY(), location.getBlockZ(), entityId, identity[0].getRowId(), null, null, LookupActions.ENTITY_SPAWN, 0);
            EntitySpawnStatement.linkBlock(batch, identity[0].getRowId(), blockRowId);
        });
        identity[0].markSpawnLogged();
        return identity[0];
    }
}
