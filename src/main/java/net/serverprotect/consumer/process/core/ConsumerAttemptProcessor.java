package net.serverprotect.consumer.process.core;

import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.BatchEntry;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.ConsumerRecord;
import net.serverprotect.consumer.EventPreparationException;
import net.serverprotect.consumer.Queue;
import net.serverprotect.consumer.QueuePayload;
import net.serverprotect.consumer.process.BlockBreakProcess;
import net.serverprotect.consumer.process.BlockPlaceProcess;
import net.serverprotect.consumer.process.ContainerBreakProcess;
import net.serverprotect.consumer.process.ContainerTransactionProcess;
import net.serverprotect.consumer.process.EntityKillProcess;
import net.serverprotect.consumer.process.EntitySpawnLogProcess;
import net.serverprotect.consumer.process.EntitySpawnProcess;
import net.serverprotect.consumer.process.ItemTransactionProcess;
import net.serverprotect.consumer.process.NaturalBlockBreakProcess;
import net.serverprotect.consumer.process.PlayerInteractionProcess;
import net.serverprotect.consumer.process.PlayerKillProcess;
import net.serverprotect.consumer.process.PlayerLoginProcess;
import net.serverprotect.consumer.process.PlayerLogoutProcess;
import net.serverprotect.consumer.process.PlayerMessageProcess;
import net.serverprotect.consumer.process.Process;
import net.serverprotect.consumer.process.RollbackUpdateProcess;
import net.serverprotect.consumer.process.SignTextProcess;
import net.serverprotect.consumer.process.SignUpdateProcess;
import net.serverprotect.consumer.process.SkullUpdateProcess;
import net.serverprotect.consumer.process.StructureGrowthProcess;
import net.serverprotect.consumer.process.core.ConsumerCommitCoordinator.CommitResult;
import net.serverprotect.consumer.process.core.ConsumerCommitCoordinator.SqliteBusySignal;
import net.serverprotect.consumer.process.core.ConsumerCommitCoordinator.TransactionOutcome;
import net.serverprotect.consumer.process.core.ConsumerEntityFinalizer.EntityContainerRollbackRetry;
import net.serverprotect.consumer.process.core.ConsumerEntityFinalizer.PendingEntityContainerTransaction;
import net.serverprotect.consumer.process.core.ConsumerEntityFinalizer.PendingEntityInteraction;
import net.serverprotect.consumer.process.core.ConsumerEntityFinalizer.PendingEntitySpawnLog;
import net.serverprotect.database.ConsumerEntitySpawnUpdates;
import net.serverprotect.database.ConsumerWriteBatch.ReferenceKind;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.Database;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.database.logger.EntityInteractionLogger;
import net.serverprotect.database.statement.EntitySpawnStatement;
import net.serverprotect.model.entity.EntityContainerRollbackUpdate;
import net.serverprotect.model.entity.EntityContainerTransaction;
import net.serverprotect.model.entity.EntityInteraction;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;
import net.serverprotect.model.rollback.RollbackUpdateTargets;
import net.serverprotect.utility.EntitySpawnSession;
import net.serverprotect.utility.ErrorReporter;
import org.bukkit.Location;

import static net.serverprotect.consumer.process.Process.*;
import org.bukkit.Material;

public class ConsumerAttemptProcessor {

    static AttemptResult processConsumerAttempt(int processId, boolean lastRun, ArrayList<Object[]> consumerData) {
        final long trackingSession = EntitySpawnSession.current();
        List<PendingEntitySpawnLog> pendingEntitySpawnLogs = new ArrayList<>();
        Map<UUID, EntitySpawnIdentity> entitySpawnIdentities = new LinkedHashMap<>();
        Map<UUID, Location> pendingEntityIdentityConfirmations = new LinkedHashMap<>();
        Set<UUID> invalidatedEntityIdentityConfirmations = new HashSet<>();
        Set<UUID> promotedEntityIdentities = new HashSet<>();
        List<PendingEntityContainerTransaction> pendingEntityContainerTransactions = new ArrayList<>();
        List<PendingEntityInteraction> pendingEntityInteractions = new ArrayList<>();
        List<EntityContainerRollbackRetry> pendingEntityContainerRollbacks = new ArrayList<>();
        ConsumerEntitySpawnUpdates entitySpawnUpdates = null;
        Map<Integer, String[]> users = null;
        Map<Integer, Object> consumerObject = null;
        List<Object[]> batchData = Collections.emptyList();
        ConsumerWriteBatch writeBatch = null;
        Connection connection = null;
        Statement statement = null;
        boolean pauseClaimed = false;
        boolean processingStarted = false;
        boolean consumerDataCleared = false;
        boolean batchedDuckDBEntityEvent = false;
        int previousLockUpdate = Process.lastLockUpdate;
        boolean lockUpdatePending = false;
        int processedThrough = 0;
        Throwable busyRetryFailure = null;
        long earliestDeferredReadyAtMillis = Long.MAX_VALUE;
        boolean hasNonDeferredWork = false;
        ConsumerRuntime.enterConsumerWriteScope();
        try {
            connection = Database.getConnection(false, 500);
            if (connection == null) {
                ConsumerQueueManager.deferUnavailableColumnarDatabase(processId);
                return AttemptResult.done();
            }
            pauseClaimed = Consumer.tryClaimConsumerPause();
            if (!pauseClaimed) {
                return AttemptResult.done();
            }

            statement = connection.createStatement();
            SqliteSupport.maybeCheckpointSqliteWal(statement, lastRun);

            int consumerDataSize;
            synchronized (Queue.class) {
                users = Consumer.consumerUsers.get(processId);
                consumerObject = Consumer.consumerObjects.get(processId);
                consumerDataSize = consumerData.size();
                if (consumerDataSize == 0) {
                    Consumer.pruneReleasedConsumerQueue(processId);
                    batchData = Collections.emptyList();
                }
                else {
                    batchData = new ArrayList<>(consumerData);
                }
            }
            ConsumerRuntime.currentConsumerSize = consumerDataSize;

            if (ConsumerRuntime.currentConsumerSize == 0) { // No data, skip processing
                boolean shouldUpdateIdleLock = ConfigHandler.databaseType == null
                        || (!DatabaseLockUpdater.shouldSkipDatabaseLockUpdate()
                                && (!ConfigHandler.databaseType.isColumnar() || DatabaseLockUpdater.isLockUpdateDue(lastRun)));
                if (shouldUpdateIdleLock) {
                    writeBatch = Database.openConsumerWriteBatch(connection);
                    if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                        ConsumerQueueManager.deferConsumerRetry();
                        return AttemptResult.done();
                    }
                    previousLockUpdate = Process.lastLockUpdate;
                    DatabaseLockUpdater.updateLockTable(writeBatch, (lastRun ? 0 : 1));
                    lockUpdatePending = Process.lastLockUpdate != previousLockUpdate;
                    CommitResult lockCommit = ConsumerCommitCoordinator.commitChecked(writeBatch);
                    if (lockCommit.outcome != TransactionOutcome.COMMITTED) {
                        if (ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, lockCommit.failure)) {
                            throw new SqliteBusySignal(lockCommit.failure, true);
                        }
                        ConsumerQueueManager.deferConsumerRetry();
                        return AttemptResult.done();
                    }
                    lockUpdatePending = false;
                }
                ConsumerQueueManager.resetConsumerBufferState(processId, consumerData);
                if (!Consumer.hasPendingConsumerData() && !DuckDBRecovery.isPending() && !DuckDBRecovery.isHalted() && !DuckDBRecovery.hasPendingWork()) {
                    DuckDBRecovery.markHealthy();
                }
                return AttemptResult.done();
            }

            ConsumerWriteBatch batch = Database.openConsumerWriteBatch(connection);
            writeBatch = batch;

            boolean coalesceDuckDBPreflight = ConfigHandler.databaseType != null && ConfigHandler.databaseType.isDuckDB();
            if (!coalesceDuckDBPreflight && !ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                ConsumerQueueManager.deferConsumerRetry();
                return AttemptResult.done();
            }

            boolean hasUserPreflight = false;
            boolean hasEntitySpawnUpdates = false;
            boolean hasEntitySpawnLogs = false;
            boolean hasEntityContainerTransactions = false;
            boolean hasEntityInteractions = false;
            List<EntitySpawnData> entitySpawnUpdateData = new ArrayList<>();
            List<Integer> entitySpawnUpdateIndexes = new ArrayList<>();
            Set<UUID> entityIdentityUuids = new HashSet<>();
            Set<Integer> entityIdentityRowIds = new HashSet<>();
            for (int index = 0; index < consumerDataSize; index++) {
                Object[] data = batchData.get(index);
                if (data == null) {
                    continue;
                }
                try {
                    if (coalesceDuckDBPreflight) {
                        hasUserPreflight |= ConsumerPreparation.needsUserPreflight(data, users);
                    }
                    else {
                        ConsumerPreparation.preflightUser(writeBatch, data, users);
                        if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isClickHouse() && writeBatch.shouldCommit()) {
                            if (ConsumerCommitCoordinator.commit(writeBatch) != TransactionOutcome.COMMITTED) {
                                ConsumerQueueManager.failConsumerBatch(processId, consumerData, batchData, users, consumerObject, 0, 0);
                                return AttemptResult.done();
                            }
                            if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                                ConsumerQueueManager.deferConsumerRetry();
                                return AttemptResult.done();
                            }
                        }
                    }
                    int action = (int) data[1];
                    hasEntitySpawnUpdates |= action == Process.ENTITY_SPAWN_UPDATE || action == Process.ENTITY_CONTAINER_TRANSITION_UPDATE;
                    hasEntitySpawnLogs |= action == Process.ENTITY_SPAWN_LOG;
                    hasEntityContainerTransactions |= action == Process.ENTITY_CONTAINER_TRANSACTION;
                    hasEntityInteractions |= action == Process.ENTITY_INTERACTION;

                    if (action == Process.ENTITY_CONTAINER_TRANSACTION) {
                        Object object = QueuePayload.primary(consumerObject.get((int) data[0]));
                        if (object instanceof EntityContainerTransaction) {
                            entityIdentityUuids.add(((EntityContainerTransaction) object).getEntityUuid());
                        }
                    }
                    else if (action == Process.ENTITY_INTERACTION) {
                        Object object = QueuePayload.primary(consumerObject.get((int) data[0]));
                        if (object instanceof EntityInteraction) {
                            entityIdentityUuids.add(((EntityInteraction) object).getEntityUuid());
                        }
                    }
                    else if (action == Process.ENTITY_SPAWN_LOG) {
                        Object object = QueuePayload.primary(consumerObject.get((int) data[0]));
                        if (object instanceof EntitySpawnData) {
                            UUID uuid = ((EntitySpawnData) object).getUuid();
                            if (uuid != null) {
                                entityIdentityUuids.add(uuid);
                            }
                        }
                    }
                    else if (action == Process.ENTITY_SPAWN_UPDATE || action == Process.ENTITY_CONTAINER_TRANSITION_UPDATE) {
                        Object object = QueuePayload.primary(consumerObject.get((int) data[0]));
                        EntitySpawnData spawnData = ConsumerQueueManager.getEntitySpawnUpdate(object);
                        if (spawnData == null) {
                            continue;
                        }
                        entitySpawnUpdateData.add(spawnData);
                        entitySpawnUpdateIndexes.add(index);
                        if (spawnData.getPreviousUuid() != null) {
                            entityIdentityUuids.add(spawnData.getPreviousUuid());
                        }
                        if (spawnData.getTrackingRowId() > 0 && spawnData.getUuid() != null) {
                            entityIdentityRowIds.add(spawnData.getTrackingRowId());
                        }
                    }
                }
                catch (SqliteBusySignal | EventPreparationException e) {
                    throw e;
                }
                catch (Exception e) {
                    throw new EventPreparationException(ConsumerRuntime.preparationEntry(data), e);
                }
            }

            if (!coalesceDuckDBPreflight || hasUserPreflight) {
                if (coalesceDuckDBPreflight) {
                    if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                        ConsumerQueueManager.deferConsumerRetry();
                        return AttemptResult.done();
                    }
                    for (int index = 0; index < consumerDataSize; index++) {
                        Object[] data = batchData.get(index);
                        if (data == null) {
                            continue;
                        }
                        try {
                            ConsumerPreparation.preflightUser(writeBatch, data, users);
                        }
                        catch (SqliteBusySignal | EventPreparationException e) {
                            throw e;
                        }
                        catch (Exception e) {
                            throw new EventPreparationException(ConsumerRuntime.preparationEntry(data), e);
                        }
                    }
                }
                previousLockUpdate = Process.lastLockUpdate;
                DatabaseLockUpdater.updateLockTable(writeBatch, (lastRun ? 0 : 1));
                lockUpdatePending = Process.lastLockUpdate != previousLockUpdate;
                CommitResult preflightCommit = ConsumerCommitCoordinator.commitChecked(writeBatch);
                if (preflightCommit.outcome != TransactionOutcome.COMMITTED) {
                    if (ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, preflightCommit.failure)) {
                        throw new SqliteBusySignal(preflightCommit.failure, true);
                    }
                    ConsumerQueueManager.failConsumerBatch(processId, consumerData, batchData, users, consumerObject, 0, 0);
                    return AttemptResult.done();
                }
                lockUpdatePending = false;
            }
            if (hasEntityContainerTransactions || hasEntityInteractions || hasEntitySpawnLogs || !entityIdentityUuids.isEmpty() || !entityIdentityRowIds.isEmpty()) {
                entitySpawnIdentities.putAll(EntitySpawnStatement.loadIdentities(connection, entityIdentityUuids));
                Map<Integer, EntitySpawnIdentity> identitiesByRowId = EntitySpawnStatement.loadIdentitiesByRowIds(connection, entityIdentityRowIds);
                ConsumerQueueManager.bindPendingEntitySpawnIdentities(batchData, consumerObject, entitySpawnIdentities, identitiesByRowId);
            }

            // Scan through consumer data
            if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                ConsumerQueueManager.deferConsumerRetry();
                return AttemptResult.done();
            }
            if (coalesceDuckDBPreflight && !hasUserPreflight) {
                previousLockUpdate = Process.lastLockUpdate;
                DatabaseLockUpdater.updateLockTable(writeBatch, (lastRun ? 0 : 1));
                lockUpdatePending = Process.lastLockUpdate != previousLockUpdate;
            }
            entitySpawnUpdates = hasEntitySpawnUpdates ? writeBatch.entitySpawnUpdates() : null;
            if (entitySpawnUpdates != null) {
                entitySpawnUpdates.prefetch(entitySpawnUpdateData);
            }
            processingStarted = true;
            int subbatchLimit = ConsumerRuntime.retrySubbatchLimits.getOrDefault(processId, 0);
            int subbatchEventCount = 0;
            for (int i = 0; i < consumerDataSize; i++) {
                Object[] data = batchData.get(i);
                if (data != null) {
                    int id;
                    int action;
                    Material blockType;
                    int blockData;
                    Material replaceType;
                    int replaceData;
                    int forceData;
                    boolean isolatedTransaction;
                    try {
                        id = (int) data[0];
                        action = (int) data[1];
                        blockType = (Material) data[2];
                        blockData = (int) data[3];
                        replaceType = (Material) data[4];
                        replaceData = (int) data[5];
                        forceData = (int) data[6];
                        isolatedTransaction = ConsumerCommitCoordinator.requiresIsolatedDuckDBTransaction(action, action == ENTITY_SPAWN_UPDATE ? consumerObject.get(id) : null, entitySpawnIdentities);
                    }
                    catch (EventPreparationException e) {
                        throw e;
                    }
                    catch (Exception e) {
                        throw new EventPreparationException(ConsumerRuntime.preparationEntry(data), e);
                    }

                    if (isolatedTransaction && i > processedThrough) {
                        CommitResult commitResult = ConsumerCommitCoordinator.commitSubbatch(processId, writeBatch, batchData, processedThrough, i);
                        if (commitResult.outcome == TransactionOutcome.COMMITTED) {
                            lockUpdatePending = false;
                            processedThrough = i;
                            subbatchEventCount = 0;
                            batchedDuckDBEntityEvent = false;
                        }
                        ConsumerEntityFinalizer.completeTransactionState(entitySpawnUpdates, pendingEntityContainerTransactions, pendingEntityContainerRollbacks, pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, pendingEntitySpawnLogs, commitResult.outcome, trackingSession);
                        if (commitResult.outcome != TransactionOutcome.COMMITTED) {
                            if (commitResult.outcome == TransactionOutcome.RETAINED && ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, commitResult.failure)) {
                                consumerDataCleared = ConsumerQueueManager.discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
                                throw new SqliteBusySignal(commitResult.failure, true);
                            }
                            ConsumerQueueManager.completeFailedSubbatch(processId, consumerData, batchData, users, consumerObject, processedThrough, i, commitResult, trackingSession);
                            return AttemptResult.done();
                        }
                        if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                            ConsumerQueueManager.retryConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough);
                            return AttemptResult.done();
                        }
                    }

                    subbatchEventCount++;
                    Object payload;
                    String[] userData;
                    boolean processEntry;
                    String user = null;
                    Object object = null;
                    try {
                        payload = consumerObject.get(id);
                        userData = users.get(id);
                        processEntry = userData != null && payload != null;
                        if (processEntry) {
                            user = userData[0];
                            object = QueuePayload.primary(payload);
                        }
                    }
                    catch (EventPreparationException e) {
                        throw e;
                    }
                    catch (Exception e) {
                        throw new EventPreparationException(ConsumerRuntime.preparationEntry(data), e);
                    }

                    if (processEntry) {
                        try {
                            switch (action) {
                                case Process.BLOCK_BREAK:
                                    BlockBreakProcess.process(writeBatch, writeBatch, i, processId, id, blockType, blockData, replaceType, forceData, user, object, (String) data[7]);
                                    break;
                                case Process.BLOCK_PLACE:
                                    Object placeDetail = QueuePayload.detail(payload);
                                    if (placeDetail instanceof String) {
                                        BlockPlaceProcess.process(writeBatch, writeBatch, i, blockType, blockData, replaceType, replaceData, forceData, user, object, (String) data[7], (String) data[8], (String) placeDetail);
                                    }
                                    else {
                                        BlockPlaceProcess.process(writeBatch, writeBatch, i, blockType, blockData, replaceType, replaceData, forceData, user, object, (String) data[7], (String) data[8]);
                                    }
                                    break;
                                case Process.SIGN_TEXT:
                                    SignTextProcess.process(writeBatch, i, processId, id, forceData, user, object, replaceData, blockData);
                                    break;
                                case Process.CONTAINER_BREAK:
                                    ContainerBreakProcess.process(writeBatch, i, processId, id, blockType, user, object);
                                    break;
                                case Process.PLAYER_INTERACTION:
                                    PlayerInteractionProcess.process(writeBatch, i, user, object, blockType, (String) data[7]);
                                    break;
                                case Process.CONTAINER_TRANSACTION:
                                    ContainerTransactionProcess.process(writeBatch, writeBatch, i, processId, id, blockType, forceData, user, object);
                                    break;
                                case Process.ENTITY_CONTAINER_TRANSACTION:
                                    EntityContainerTransaction transaction = (EntityContainerTransaction) object;
                                    EntitySpawnIdentity identity = entitySpawnIdentities.get(transaction.getEntityUuid());
                                    boolean processedEntityContainerTransaction;
                                    try {
                                        processedEntityContainerTransaction = ContainerTransactionProcess.processEntity(writeBatch, i, user, transaction, identity);
                                    }
                                    catch (Exception e) {
                                        pendingEntityContainerTransactions.add(new PendingEntityContainerTransaction(user, transaction, true));
                                        throw e;
                                    }
                                    if (!processedEntityContainerTransaction) {
                                        pendingEntityContainerTransactions.add(new PendingEntityContainerTransaction(user, transaction, true));
                                    }
                                    else if (ConfigHandler.databaseType.isColumnar()) {
                                        pendingEntityContainerTransactions.add(new PendingEntityContainerTransaction(user, transaction, false));
                                    }
                                    break;
                                case Process.ENTITY_INTERACTION:
                                    EntityInteraction interaction = (EntityInteraction) object;
                                    EntityInteractionLogger.LogContext logContext = EntityInteractionLogger.prepare(user, interaction);
                                    if (logContext == null) {
                                        EntitySpawnSession.applyCommit(trackingSession, () -> ConsumerEntityFinalizer.cancelEntityInteractionPromotion(interaction));
                                        break;
                                    }

                                    EntitySpawnIdentity existingIdentity = entitySpawnIdentities.get(interaction.getEntityUuid());
                                    EntitySpawnIdentity[] loggedIdentity = { existingIdentity };
                                    boolean[] identityActive = new boolean[1];
                                    try {
                                        ConsumerEntityFinalizer.logEntityInteraction(writeBatch, interaction, logContext, loggedIdentity, identityActive);
                                    }
                                    catch (Exception e) {
                                        pendingEntityInteractions.add(new PendingEntityInteraction(user, interaction, false, true));
                                        throw e;
                                    }

                                    entitySpawnIdentities.put(interaction.getEntityUuid(), loggedIdentity[0]);
                                    pendingEntityInteractions.add(new PendingEntityInteraction(user, interaction, identityActive[0], false));
                                    if (existingIdentity == null) {
                                        promotedEntityIdentities.add(interaction.getEntityUuid());
                                    }
                                    if (identityActive[0]) {
                                        pendingEntityIdentityConfirmations.put(interaction.getEntityUuid(), interaction.getCurrentLocation());
                                        if (entitySpawnUpdates != null) {
                                            entitySpawnUpdates.identityFound(interaction.getEntityUuid());
                                        }
                                    }
                                    break;
                                case Process.ITEM_TRANSACTION:
                                    long itemResult = ItemTransactionProcess.process(writeBatch, i, processId, id, forceData, replaceData, blockData, user, object, lastRun);
                                    if (itemResult > 0L) {
                                        earliestDeferredReadyAtMillis = Math.min(earliestDeferredReadyAtMillis, itemResult);
                                    }
                                    else if (itemResult == 0L) {
                                        hasNonDeferredWork = true;
                                    }
                                    break;
                                case Process.STRUCTURE_GROWTH:
                                    StructureGrowthProcess.process(statement, writeBatch, i, processId, id, user, object, forceData);
                                    break;
                                case Process.ROLLBACK_UPDATE:
                                    RollbackUpdateProcess.process(writeBatch, processId, id, forceData, RollbackUpdateTargets.BLOCK);
                                    break;
                                case Process.SIGN_ROLLBACK_UPDATE:
                                    RollbackUpdateProcess.process(writeBatch, processId, id, forceData, RollbackUpdateTargets.SIGN);
                                    break;
                                case Process.CONTAINER_ROLLBACK_UPDATE:
                                    RollbackUpdateProcess.process(writeBatch, processId, id, forceData, RollbackUpdateTargets.CONTAINER);
                                    break;
                                case Process.INVENTORY_ROLLBACK_UPDATE:
                                    RollbackUpdateProcess.process(writeBatch, processId, id, forceData, RollbackUpdateTargets.INVENTORY_ITEM);
                                    break;
                                case Process.INVENTORY_CONTAINER_ROLLBACK_UPDATE:
                                    RollbackUpdateProcess.process(writeBatch, processId, id, forceData, RollbackUpdateTargets.INVENTORY_CONTAINER);
                                    break;
                                case Process.BLOCK_INVENTORY_ROLLBACK_UPDATE:
                                    RollbackUpdateProcess.process(writeBatch, processId, id, forceData, RollbackUpdateTargets.BLOCK_INVENTORY);
                                    break;
                                case Process.ENTITY_CONTAINER_ROLLBACK_UPDATE:
                                    List<Object[]> entityContainerRows = QueuePayload.detail(payload);
                                    if (entityContainerRows != null) {
                                        try {
                                            writeBatch.executeAtomically("entity_container_rollback", () -> RollbackUpdateProcess.processChecked(batch, entityContainerRows, forceData, RollbackUpdateTargets.ENTITY_CONTAINER, blockData == 1));
                                            pendingEntityContainerRollbacks.add(new EntityContainerRollbackRetry(user, object instanceof Location ? (Location) object : null, entityContainerRows, forceData, blockData == 1, false));
                                        }
                                        catch (Exception e) {
                                            pendingEntityContainerRollbacks.add(new EntityContainerRollbackRetry(user, object instanceof Location ? (Location) object : null, entityContainerRows, forceData, blockData == 1, true));
                                            throw e;
                                        }
                                    }
                                    break;
                                case Process.ENTITY_CONTAINER_TRANSITION_UPDATE:
                                    EntityContainerRollbackUpdate containerUpdate = (EntityContainerRollbackUpdate) object;
                                    entitySpawnUpdates.applyCombined(containerUpdate, () -> RollbackUpdateProcess.processChecked(batch, containerUpdate.getRows(), containerUpdate.getRollbackType(), RollbackUpdateTargets.ENTITY_CONTAINER, containerUpdate.isInventoryRollback()));
                                    break;
                                case Process.WORLD_INSERT:
                                    ConfigHandler.insertQueuedIdentifier(writeBatch, statement, ReferenceKind.WORLD, i, object, forceData);
                                    break;
                                case Process.SIGN_UPDATE:
                                    SignUpdateProcess.process(connection, object, replaceData, blockData, forceData);
                                    break;
                                case Process.SKULL_UPDATE:
                                    SkullUpdateProcess.process(statement, object, forceData);
                                    break;
                                case Process.PLAYER_CHAT:
                                    PlayerMessageProcess.process(writeBatch, i, object, user, QueuePayload.detail(payload), false);
                                    break;
                                case Process.PLAYER_COMMAND:
                                    PlayerMessageProcess.process(writeBatch, i, object, user, QueuePayload.detail(payload), true);
                                    break;
                                case Process.PLAYER_LOGIN:
                                    PlayerLoginProcess.process(writeBatch, i, processId, id, object, blockData, replaceData, forceData, user);
                                    break;
                                case Process.PLAYER_LOGOUT:
                                    PlayerLogoutProcess.process(writeBatch, i, object, forceData, user);
                                    break;
                                case Process.ENTITY_KILL:
                                    EntityKillProcess.process(writeBatch, writeBatch, writeBatch, i, processId, id, object, user);
                                    break;
                                case Process.ENTITY_SPAWN:
                                    EntitySpawnProcess.process(statement, object, forceData);
                                    break;
                                case Process.NATURAL_BLOCK_BREAK:
                                    String deferredArtName = data.length > 8 && data[8] instanceof String ? (String) data[8] : null;
                                    if (deferredArtName != null) {
                                        NaturalBlockBreakProcess.process(statement, writeBatch, i, processId, id, user, object, blockType, blockData, (String) data[7], deferredArtName);
                                    }
                                    else {
                                        NaturalBlockBreakProcess.process(statement, writeBatch, i, processId, id, user, object, blockType, blockData, (String) data[7]);
                                    }
                                    break;
                                case Process.MATERIAL_INSERT:
                                    ConfigHandler.insertQueuedIdentifier(writeBatch, statement, ReferenceKind.MATERIAL, i, object, forceData);
                                    break;
                                case Process.ART_INSERT:
                                    ConfigHandler.insertQueuedIdentifier(writeBatch, statement, ReferenceKind.ART, i, object, forceData);
                                    break;
                                case Process.ENTITY_INSERT:
                                    ConfigHandler.insertQueuedIdentifier(writeBatch, statement, ReferenceKind.ENTITY, i, object, forceData);
                                    break;
                                case Process.PLAYER_KILL:
                                    PlayerKillProcess.process(writeBatch, i, id, object, user);
                                    break;
                                case Process.BLOCKDATA_INSERT:
                                    ConfigHandler.insertQueuedIdentifier(writeBatch, statement, ReferenceKind.BLOCK_DATA, i, object, forceData);
                                    break;
                                case Process.ENTITY_SPAWN_LOG:
                                    if (!(object instanceof EntitySpawnData)) {
                                        break;
                                    }
                                    EntitySpawnData spawnData = (EntitySpawnData) object;
                                    EntitySpawnIdentity existingSpawnIdentity = entitySpawnIdentities.get(spawnData.getUuid());
                                    EntitySpawnIdentity spawnIdentity;
                                    try {
                                        spawnIdentity = EntitySpawnLogProcess.process(writeBatch, spawnData, user, existingSpawnIdentity);
                                    }
                                    catch (Exception e) {
                                        pendingEntitySpawnLogs.add(new PendingEntitySpawnLog(user, spawnData, false, true));
                                        throw e;
                                    }
                                    if (spawnIdentity != null) {
                                        entitySpawnIdentities.put(spawnData.getUuid(), spawnIdentity);
                                        if (existingSpawnIdentity == null) {
                                            pendingEntitySpawnLogs.add(new PendingEntitySpawnLog(user, spawnData, true, false));
                                            if (entitySpawnUpdates != null) {
                                                entitySpawnUpdates.identityFound(spawnData.getUuid());
                                            }
                                        }
                                    }
                                    else if (existingSpawnIdentity == null) {
                                        pendingEntitySpawnLogs.add(new PendingEntitySpawnLog(user, spawnData, false, false));
                                    }
                                    break;
                                case Process.ENTITY_SPAWN_UPDATE:
                                    if (object instanceof EntitySpawnData) {
                                        EntitySpawnData update = (EntitySpawnData) object;
                                        ConsumerEntityFinalizer.invalidateEntityInteractionIdentityConfirmation(update, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations);
                                        if (update.getPreviousUuid() != null) {
                                            EntitySpawnIdentity previousIdentity = entitySpawnIdentities.get(update.getPreviousUuid());
                                            if (previousIdentity != null) {
                                                entitySpawnIdentities.putIfAbsent(update.getUuid(), previousIdentity);
                                            }
                                        }
                                        EntitySpawnIdentity createdIdentity = entitySpawnUpdates.apply(update);
                                        if (createdIdentity != null) {
                                            entitySpawnIdentities.put(createdIdentity.getUuid(), createdIdentity);
                                            promotedEntityIdentities.add(createdIdentity.getUuid());
                                        }
                                    }
                                    break;
                            }
                            if (action != Process.ITEM_TRANSACTION) {
                                hasNonDeferredWork = true;
                            }
                            if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isDuckDB() && !isolatedTransaction && ConsumerCommitCoordinator.isDuckDBEntityBatchAction(action)) {
                                batchedDuckDBEntityEvent = true;
                            }
                        }
                        catch (SqliteBusySignal | EventPreparationException e) {
                            throw e;
                        }
                        catch (Exception e) {
                            Throwable deferredFailure = writeBatch.getDeferredFlushFailure();
                            if (deferredFailure != null) {
                                CommitResult commitResult = ConsumerCommitCoordinator.failDeferredFlushSubbatch(processId, writeBatch, batchData, processedThrough, i + 1, deferredFailure);
                                ConsumerEntityFinalizer.completeTransactionState(entitySpawnUpdates, pendingEntityContainerTransactions, pendingEntityContainerRollbacks, pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, pendingEntitySpawnLogs, commitResult.outcome, trackingSession);
                                if (commitResult.outcome == TransactionOutcome.RETAINED && ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, commitResult.failure)) {
                                    consumerDataCleared = ConsumerQueueManager.discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
                                    throw new SqliteBusySignal(commitResult.failure, true);
                                }
                                ConsumerQueueManager.completeFailedSubbatch(processId, consumerData, batchData, users, consumerObject, processedThrough, i + 1, commitResult, trackingSession);
                                return AttemptResult.done();
                            }
                            throw new EventPreparationException(ConsumerRuntime.preparationEntry(data), e);
                        }
                    }

                    // Commit full or interrupted batches before continuing.
                    boolean interrupted = Consumer.interrupt;
                    boolean subbatchLimitReached = subbatchLimit > 0 && subbatchEventCount >= subbatchLimit && i + 1 < consumerDataSize;
                    boolean batchLimitReached = writeBatch.shouldCommit()
                            || subbatchLimitReached
                            || (batchedDuckDBEntityEvent && i + 1 - processedThrough >= ConsumerRuntime.DUCKDB_ENTITY_BATCH_SIZE);
                    if ((interrupted || batchLimitReached) && !isolatedTransaction) {
                        int batchStart = processedThrough;
                        CommitResult commitResult = ConsumerCommitCoordinator.commitSubbatch(processId, writeBatch, batchData, processedThrough, i + 1);
                        if (commitResult.outcome == TransactionOutcome.COMMITTED) {
                            lockUpdatePending = false;
                            processedThrough = i + 1;
                            subbatchEventCount = 0;
                            batchedDuckDBEntityEvent = false;
                        }
                        ConsumerEntityFinalizer.completeTransactionState(entitySpawnUpdates, pendingEntityContainerTransactions, pendingEntityContainerRollbacks, pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, pendingEntitySpawnLogs, commitResult.outcome, trackingSession);
                        if (commitResult.outcome != TransactionOutcome.COMMITTED) {
                            if (commitResult.outcome == TransactionOutcome.RETAINED && ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, commitResult.failure)) {
                                consumerDataCleared = ConsumerQueueManager.discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
                                throw new SqliteBusySignal(commitResult.failure, true);
                            }
                            ConsumerQueueManager.completeFailedSubbatch(processId, consumerData, batchData, users, consumerObject, processedThrough, i + 1, commitResult, trackingSession);
                            return AttemptResult.done();
                        }
                        if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isClickHouse()) {
                            ConsumerQueueManager.releaseProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, batchStart, processedThrough);
                        }
                        boolean backlog = batchLimitReached && ConfigHandler.databaseType != null && ConfigHandler.databaseType.isClickHouse() && i + 1 < consumerDataSize;
                        int continuationDelay = interrupted ? ConsumerRuntime.consumerDelay(true, true) : (backlog ? ConsumerRuntime.consumerDelay(true) : 0);
                        if (continuationDelay > 0) {
                            try {
                                Thread.sleep(continuationDelay);
                            }
                            catch (InterruptedException exception) {
                                Thread.currentThread().interrupt();
                                ConsumerQueueManager.retryConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough);
                                return AttemptResult.done();
                            }
                        }
                        if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                            ConsumerQueueManager.retryConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough);
                            return AttemptResult.done();
                        }
                        if (entitySpawnUpdates != null) {
                            int firstRemaining = 0;
                            while (firstRemaining < entitySpawnUpdateIndexes.size() && entitySpawnUpdateIndexes.get(firstRemaining) <= i) {
                                firstRemaining++;
                            }
                            if (firstRemaining > 0) {
                                entitySpawnUpdateIndexes.subList(0, firstRemaining).clear();
                                entitySpawnUpdateData.subList(0, firstRemaining).clear();
                            }
                            if (!entitySpawnUpdateData.isEmpty()) {
                                entitySpawnUpdates.prefetch(entitySpawnUpdateData);
                            }
                        }
                    }

                    // If database connection goes missing, abort and roll back the transaction
                    if (statement.isClosed()) {
                        throw new IllegalStateException("Database connection closed during consumer processing");
                    }

                    if (isolatedTransaction) {
                        CommitResult commitResult = ConsumerCommitCoordinator.commitSubbatch(processId, writeBatch, batchData, processedThrough, i + 1);
                        if (commitResult.outcome == TransactionOutcome.COMMITTED) {
                            lockUpdatePending = false;
                            processedThrough = i + 1;
                            subbatchEventCount = 0;
                            batchedDuckDBEntityEvent = false;
                        }
                        ConsumerEntityFinalizer.completeTransactionState(entitySpawnUpdates, pendingEntityContainerTransactions, pendingEntityContainerRollbacks, pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, pendingEntitySpawnLogs, commitResult.outcome, trackingSession);
                        if (commitResult.outcome != TransactionOutcome.COMMITTED) {
                            if (commitResult.outcome == TransactionOutcome.RETAINED && ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, commitResult.failure)) {
                                consumerDataCleared = ConsumerQueueManager.discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
                                throw new SqliteBusySignal(commitResult.failure, true);
                            }
                            ConsumerQueueManager.completeFailedSubbatch(processId, consumerData, batchData, users, consumerObject, processedThrough, i + 1, commitResult, trackingSession);
                            return AttemptResult.done();
                        }
                        if (!ConsumerCommitCoordinator.beginConsumerTransaction(writeBatch)) {
                            ConsumerQueueManager.retryConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough);
                            return AttemptResult.done();
                        }
                    }
                }
                ConsumerRuntime.currentConsumerSize--;
            }

            // commit data to database
            CommitResult commitResult = ConsumerCommitCoordinator.commitSubbatch(processId, writeBatch, batchData, processedThrough, consumerDataSize);
            if (commitResult.outcome == TransactionOutcome.COMMITTED) {
                lockUpdatePending = false;
                processedThrough = consumerDataSize;
            }
            ConsumerEntityFinalizer.completeTransactionState(entitySpawnUpdates, pendingEntityContainerTransactions, pendingEntityContainerRollbacks, pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, pendingEntitySpawnLogs, commitResult.outcome, trackingSession);
            if (commitResult.outcome != TransactionOutcome.COMMITTED) {
                if (commitResult.outcome == TransactionOutcome.RETAINED && ConsumerCommitCoordinator.shouldRetrySqliteBusy(writeBatch, commitResult.failure)) {
                    consumerDataCleared = ConsumerQueueManager.discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
                    throw new SqliteBusySignal(commitResult.failure, true);
                }
                ConsumerQueueManager.completeFailedSubbatch(processId, consumerData, batchData, users, consumerObject, processedThrough, consumerDataSize, commitResult, trackingSession);
                return AttemptResult.done();
            }
            consumerDataCleared = ConsumerQueueManager.clearConsumerData(processId, consumerData, batchData, users, consumerObject, consumerDataSize);
            ConsumerRuntime.retrySubbatchLimits.remove(processId);
        }
        catch (Exception e) {
            if (e instanceof SqliteBusySignal && ((SqliteBusySignal) e).handled) {
                busyRetryFailure = e.getCause();
            }
            else {
                Throwable failure = e instanceof SqliteBusySignal && e.getCause() != null ? e.getCause() : e;
                if (Database.isLockOwnershipFailure(failure)) {
                    Consumer.haltPersistence();
                }
                boolean recoveryRequested = DuckDBRecovery.request(failure);
                if (writeBatch != null && Consumer.transacting) {
                    writeBatch.rollback();
                }
                if (processingStarted && !consumerDataCleared && consumerData != null && users != null && consumerObject != null) {
                    try {
                        ConsumerEntityFinalizer.completeTransactionState(entitySpawnUpdates, pendingEntityContainerTransactions, pendingEntityContainerRollbacks, pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, pendingEntitySpawnLogs, TransactionOutcome.RETAINED, trackingSession);
                        consumerDataCleared = ConsumerQueueManager.discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
                    }
                    catch (Exception cleanupException) {
                        failure.addSuppressed(cleanupException);
                    }
                }
                boolean sqliteBusy = !recoveryRequested
                        && ConfigHandler.databaseType != null
                        && ConfigHandler.databaseType.isSQLite()
                        && SqliteSupport.isSqliteBusy(failure);
                if (sqliteBusy && !Consumer.isPersistenceHalted()
                        && !Consumer.isShutdownDrainStopped()
                        && !Thread.currentThread().isInterrupted()) {
                    busyRetryFailure = failure;
                }
                else if (!recoveryRequested) {
                    EventPreparationException preparation = EventPreparationException.find(failure);
                    Object failedEntry = preparation != null ? preparation.entry() : null;
                    Object[] failedEvent = failedEntry instanceof ConsumerRecord
                            ? ((ConsumerRecord) failedEntry).data()
                            : (failedEntry instanceof Object[] ? (Object[]) failedEntry : null);
                    UUID failedToken = failedEntry instanceof BatchEntry
                            ? ((BatchEntry) failedEntry).storageToken()
                            : ConsumerRuntime.resolveStorageToken(failedEvent);
                    if (!DuckDBRecovery.isPending() && !Consumer.isPersistenceHalted()
                            && !Database.isLockOwnershipFailure(failure)
                            && failedEvent != null && failedToken != null
                            && EventPreparationException.shouldLimitRetries(failure, ConfigHandler.databaseType)
                            && ConsumerRuntime.eventFailures.merge(failedToken, 1, Integer::sum) >= ConsumerRuntime.MAX_EVENT_FAILURES) {
                        try {
                            consumerDataCleared = ConsumerQueueManager.discardFailedConsumerData(processId, consumerData, users, consumerObject, failedEvent, failure instanceof Exception ? (Exception) failure : e, trackingSession);
                            ErrorReporter.report(new IllegalStateException("Dropped consumer record after " + ConsumerRuntime.MAX_EVENT_FAILURES + " failed attempts", failure));
                        }
                        catch (Exception cleanupException) {
                            failure.addSuppressed(cleanupException);
                        }
                    }
                    Database.reportDatabaseFailure(failure);
                }
            }
        }
        finally {
            ConsumerRuntime.exitConsumerWriteScope();
            if (lockUpdatePending) {
                Process.lastLockUpdate = previousLockUpdate;
            }
            if (statement != null) {
                try {
                    statement.close();
                }
                catch (Exception e) {
                    Database.reportDatabaseFailure(e);
                }
            }
            if (writeBatch != null) {
                try {
                    writeBatch.close();
                }
                catch (Exception e) {
                    Database.reportDatabaseFailure(e);
                }
            }
            if (connection != null) {
                try {
                    connection.close();
                }
                catch (Exception e) {
                    Database.reportDatabaseFailure(e);
                }
            }
            if (pauseClaimed) {
                Consumer.releaseOperationPause();
            }
        }
        TransactionOutcome cleanupOutcome = TransactionOutcome.RETRY;
        ConsumerEntityFinalizer.completeEntityInteractions(pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, cleanupOutcome, trackingSession);
        ConsumerEntityFinalizer.completeEntitySpawnLogs(pendingEntitySpawnLogs, cleanupOutcome, trackingSession);

        if (consumerDataCleared) {
            ConsumerRuntime.currentConsumerSize = 0;
            ConsumerQueueManager.resetConsumerBufferState(processId, consumerData);
            if (!Consumer.hasPendingConsumerData() && !DuckDBRecovery.isPending() && !DuckDBRecovery.isHalted() && !DuckDBRecovery.hasPendingWork()) {
                DuckDBRecovery.markHealthy();
            }
            if (earliestDeferredReadyAtMillis != Long.MAX_VALUE && !hasNonDeferredWork) {
                return AttemptResult.deferredUntil(earliestDeferredReadyAtMillis);
            }
        }
        else if (!Consumer.isPersistenceHalted()) {
            ConsumerQueueManager.deferConsumerRetry();
        }
        return busyRetryFailure != null ? AttemptResult.retry(busyRetryFailure) : AttemptResult.done();
    }

    static final class AttemptResult {

        final boolean retrySqliteBusy;
        final Throwable busyFailure;
        final long deferredReadyAtMillis;

        AttemptResult(boolean retrySqliteBusy, Throwable busyFailure, long deferredReadyAtMillis) {
            this.retrySqliteBusy = retrySqliteBusy;
            this.busyFailure = busyFailure;
            this.deferredReadyAtMillis = deferredReadyAtMillis;
        }

        static AttemptResult done() {
            return new AttemptResult(false, null, -1L);
        }

        static AttemptResult deferredUntil(long readyAtMillis) {
            return new AttemptResult(false, null, readyAtMillis);
        }

        static AttemptResult retry(Throwable busyFailure) {
            return new AttemptResult(true, busyFailure, -1L);
        }
    }
}
