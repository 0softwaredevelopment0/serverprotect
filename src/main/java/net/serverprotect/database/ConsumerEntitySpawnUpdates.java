package net.serverprotect.database;

import java.util.List;
import java.util.UUID;

import net.serverprotect.model.entity.EntityContainerRollbackUpdate;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;

public interface ConsumerEntitySpawnUpdates extends AutoCloseable {

    default void prefetch(List<EntitySpawnData> updates) throws Exception {
    }

    EntitySpawnIdentity apply(EntitySpawnData data);

    void applyCombined(EntityContainerRollbackUpdate update, Database.SavepointOperation rowUpdate);

    void identityFound(UUID uuid);

    void afterCommit(boolean committed);

    void afterRetain();

    void afterDiscard();

    @Override
    void close() throws Exception;

}
