package net.serverprotect.consumer.process;

import net.serverprotect.database.ConsumerWriteBatch;

import net.serverprotect.database.logger.EntitySpawnLogger;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;

public final class EntitySpawnLogProcess {

    private EntitySpawnLogProcess() {
    }

    public static EntitySpawnIdentity process(ConsumerWriteBatch batch, Object object, String user, EntitySpawnIdentity identity) throws Exception {
        if (object instanceof EntitySpawnData) {
            EntitySpawnData data = (EntitySpawnData) object;
            return EntitySpawnLogger.logIdentity(batch, user, data, identity);
        }
        return null;
    }
}
