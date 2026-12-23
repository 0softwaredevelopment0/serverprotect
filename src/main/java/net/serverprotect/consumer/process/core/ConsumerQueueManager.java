package net.serverprotect.consumer.process.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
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
import net.serverprotect.consumer.process.core.ConsumerCommitCoordinator.TransactionOutcome;
import net.serverprotect.database.rollback.EntitySpawnRollbackHandler;
import net.serverprotect.model.entity.EntityContainerRollbackUpdate;
import net.serverprotect.model.entity.EntityInteraction;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;
import net.serverprotect.utility.EntitySpawnSession;
import net.serverprotect.utility.EntitySpawnTracking;
import net.serverprotect.utility.HopperTransactionUtils;
import org.bukkit.Location;
import org.bukkit.Material;

import static net.serverprotect.consumer.process.Process.*;

public class ConsumerQueueManager {

    static void bindPendingEntitySpawnIdentities(List<Object[]> consumerData, Map<Integer, Object> consumerObjects, Map<UUID, EntitySpawnIdentity> identities, Map<Integer, EntitySpawnIdentity> identitiesByRowId) {
        for (Object[] data : consumerData) {
            if (data == null || ((int) data[1] != Process.ENTITY_SPAWN_UPDATE && (int) data[1] != Process.ENTITY_CONTAINER_TRANSITION_UPDATE)) {
                continue;
            }

            Object object = QueuePayload.primary(consumerObjects.get((int) data[0]));
            EntitySpawnData spawnData = getEntitySpawnUpdate(object);
            if (spawnData == null) {
                continue;
            }
            UUID uuid = spawnData.getUuid();
            if (uuid == null) {
                continue;
            }

            EntitySpawnIdentity identity = null;
            if (spawnData.getPreviousUuid() != null) {
                identity = identities.get(spawnData.getPreviousUuid());
            }
            if (identity == null && spawnData.getTrackingRowId() > 0) {
                identity = identitiesByRowId.get(spawnData.getTrackingRowId());
            }
            if (identity != null) {
                identities.put(uuid, identity);
            }
        }
    }

    static EntitySpawnData getEntitySpawnUpdate(Object object) {
        if (object instanceof EntitySpawnData) {
            return (EntitySpawnData) object;
        }
        if (object instanceof EntityContainerRollbackUpdate) {
            return ((EntityContainerRollbackUpdate) object).getTransition();
        }
        return null;
    }

    static void deferConsumerRetry() {
        ConsumerRuntime.currentConsumerSize = 0;
    }

    private static int resolveProcessId(ArrayList<Object[]> consumerData) {
        if (consumerData == null) {
            return -1;
        }
        for (int id = 0; id < 2; id++) {
            if (Consumer.consumer.get(id) == consumerData) {
                return id;
            }
        }
        return -1;
    }

    static void resetConsumerBufferState(int processId, ArrayList<Object[]> consumerData) {
        synchronized (Queue.class) {
            Consumer.pruneReleasedConsumerQueue(processId);
            if (consumerData != null && consumerData.isEmpty()) {
                synchronized (Consumer.consumer_id) {
                    Integer[] state = Consumer.consumer_id.get(processId);
                    if (state == null || state[1] == 0) {
                        Consumer.consumer_id.put(processId, new Integer[] { 0, 0 });
                    }
                }
            }
        }
    }

    private static int indexOfIdentity(List<Object[]> list, Object[] target) {
        for (int index = 0; index < list.size(); index++) {
            if (list.get(index) == target) {
                return index;
            }
        }
        return -1;
    }

    public static void retryConsumerBatch(ArrayList<Object[]> consumerData, Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough) {
        retryConsumerBatch(resolveProcessId(consumerData), consumerData, consumerData, users, consumerObject, processedThrough);
    }

    static void retryConsumerBatch(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough) {
        discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
        deferConsumerRetry();
    }

    static void deferUnavailableColumnarDatabase(int processId) {
        if (!ConfigHandler.databaseType.isColumnar()) {
            return;
        }
        synchronized (Queue.class) {
            ArrayList<Object[]> consumerData = Consumer.consumer.get(processId);
            if (consumerData != null) {
                ConsumerRuntime.currentConsumerSize = consumerData.size();
            }
        }
    }

    public static void failConsumerBatch(ArrayList<Object[]> consumerData, Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough, int discardThrough) {
        failConsumerBatch(resolveProcessId(consumerData), consumerData, consumerData, users, consumerObject, processedThrough, discardThrough);
    }

    static void failConsumerBatch(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough, int discardThrough) {
        int remainingDiscard = Math.max(0, discardThrough - processedThrough);
        discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
        discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, remainingDiscard);
        deferConsumerRetry();
    }

    public static void completeFailedConsumerBatch(ArrayList<Object[]> consumerData, Map<Integer, String[]> users,
            Map<Integer, Object> consumerObject, int processedThrough, int attemptedThrough, boolean retainAttemptedRows) {
        completeFailedConsumerBatch(resolveProcessId(consumerData), consumerData, consumerData, users, consumerObject, processedThrough, attemptedThrough, retainAttemptedRows);
    }

    static void completeFailedConsumerBatch(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough, int attemptedThrough, boolean retainAttemptedRows) {
        if (retainAttemptedRows) {
            retryConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough);
        }
        else {
            failConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough, attemptedThrough);
        }
    }

    static boolean discardProcessedConsumerData(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int count) {
        synchronized (Queue.class) {
            int processed = Math.min(count, batchData.size());
            if (processed <= 0) {
                if (processId >= 0) {
                    Consumer.pruneReleasedConsumerQueue(processId);
                }
                return consumerData.isEmpty();
            }
            if (batchData == consumerData) {
                releaseConsumerEntries(consumerData, batchData, users, consumerObject, 0, processed, false);
                consumerData.subList(0, processed).clear();
            }
            else {
                List<Object[]> removing = new ArrayList<>(batchData.subList(0, processed));
                releaseConsumerEntries(consumerData, batchData, users, consumerObject, 0, processed, false);
                batchData.subList(0, processed).clear();
                removeBatchEntriesFromConsumerData(consumerData, removing);
            }
            if (processId >= 0) {
                Consumer.pruneReleasedConsumerQueue(processId);
            }
            return consumerData.isEmpty();
        }
    }

    private static void removeBatchEntriesFromConsumerData(ArrayList<Object[]> consumerData, List<Object[]> removing) {
        int count = removing.size();
        if (count == 0 || consumerData.isEmpty()) {
            return;
        }
        if (consumerData.size() >= count) {
            boolean exactPrefixMatch = true;
            for (int index = 0; index < count; index++) {
                if (consumerData.get(index) != removing.get(index)) {
                    exactPrefixMatch = false;
                    break;
                }
            }
            if (exactPrefixMatch) {
                consumerData.subList(0, count).clear();
                return;
            }
        }
        for (int index = 0; index < count; index++) {
            Object[] target = removing.get(index);
            int consumerIndex = indexOfIdentity(consumerData, target);
            if (consumerIndex >= 0) {
                consumerData.remove(consumerIndex);
            }
        }
    }

    static void releaseProcessedConsumerData(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int fromIndex, int toIndex) {
        synchronized (Queue.class) {
            releaseConsumerEntries(consumerData, batchData, users, consumerObject, fromIndex, toIndex, true);
            if (processId >= 0) {
                Consumer.pruneReleasedConsumerQueue(processId);
            }
        }
    }

    private static void releaseConsumerEntries(ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int fromIndex, int toIndex, boolean nullConsumerSlots) {
        for (int index = fromIndex; index < toIndex; index++) {
            Object[] data = batchData.get(index);
            if (data == null) {
                continue;
            }
            UUID token = ConsumerRuntime.removeStorageToken(data);
            if (token != null) {
                ConsumerRuntime.eventFailures.remove(token);
                ConsumerRuntime.transactionFailures.remove(token);
            }
            Integer id = (Integer) data[0];
            discardConsumerData(users, consumerObject, id, (int) data[1]);
            if (batchData != consumerData) {
                batchData.set(index, null);
            }
            if (nullConsumerSlots) {
                if (batchData == consumerData) {
                    consumerData.set(index, null);
                }
                else if (index < consumerData.size() && consumerData.get(index) == data) {
                    consumerData.set(index, null);
                }
                else {
                    int consumerIndex = indexOfIdentity(consumerData, data);
                    if (consumerIndex >= 0) {
                        consumerData.set(consumerIndex, null);
                    }
                }
            }
        }
    }

    static boolean discardFailedConsumerData(int processId, ArrayList<Object[]> consumerData, Map<Integer, String[]> users,
            Map<Integer, Object> consumerObject, Object[] failedEvent, Exception failure, long trackingSession) {
        int failedIndex;
        Set<Integer> failedIds;
        int action = failedEvent.length > 1 && failedEvent[1] instanceof Integer ? (int) failedEvent[1] : -1;
        Map<Integer, Object> primaryObjects = new LinkedHashMap<>();
        Map<Integer, String[]> failedUsers = new LinkedHashMap<>();
        boolean emptyAfterDiscard;
        synchronized (Queue.class) {
            failedIndex = indexOfIdentity(consumerData, failedEvent);
            if (failedIndex == -1) {
                return consumerData.isEmpty();
            }
            consumerData.remove(failedIndex);
            UUID token = ConsumerRuntime.removeStorageToken(failedEvent);
            if (token != null) {
                ConsumerRuntime.eventFailures.remove(token);
                ConsumerRuntime.transactionFailures.remove(token);
            }
            Consumer.removeConsumerRecordFromQueue(processId, failedEvent);
            if (failedEvent.length > 0 && failedEvent[0] instanceof Integer) {
                failedIds = Collections.singleton((Integer) failedEvent[0]);
            }
            else {
                failedIds = new HashSet<>(users.keySet());
                failedIds.addAll(consumerObject.keySet());
                for (Object[] data : consumerData) {
                    if (data != null && data.length > 0 && data[0] instanceof Integer) {
                        failedIds.remove((Integer) data[0]);
                    }
                }
            }
            for (int id : failedIds) {
                primaryObjects.put(id, QueuePayload.primary(consumerObject.get(id)));
                failedUsers.put(id, users.get(id));
            }
            emptyAfterDiscard = consumerData.isEmpty();
        }
        for (int id : failedIds) {
            Object object = primaryObjects.get(id);
            try {
                String[] userData = failedUsers.get(id);
                if (object instanceof Location && userData != null && userData.length > 0 && userData[0] != null
                        && failedEvent.length > 6 && failedEvent[6] instanceof Integer) {
                    if (action == CONTAINER_TRANSACTION) {
                        Material type = failedEvent[2] instanceof Material ? (Material) failedEvent[2] : null;
                        ContainerTransactionProcess.discard(processId, failedIndex, type, (int) failedEvent[6], userData[0], (Location) object);
                    }
                    else if (action == ITEM_TRANSACTION) {
                        ItemTransactionProcess.discard((int) failedEvent[6], userData[0], (Location) object);
                    }
                }
                if (object instanceof EntityInteraction) {
                    EntitySpawnSession.applyCommit(trackingSession, () -> ConsumerEntityFinalizer.cancelEntityInteractionPromotion((EntityInteraction) object));
                }
                EntitySpawnData spawnData = getEntitySpawnUpdate(object);
                if (spawnData != null) {
                    int trackingRowId = spawnData.getTrackingRowId();
                    if (trackingRowId > 0) {
                        synchronized (Queue.class) {
                            if (!hasRetainedTrackingRow(consumerObject, failedIds, trackingRowId)) {
                                EntitySpawnRollbackHandler.releaseTrackingRow(trackingRowId);
                            }
                        }
                    }
                    if (spawnData.getOperation() == null) {
                        EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.reverifyDatabaseRow(spawnData.getUuid(), spawnData.getLocation()));
                    }
                    else if (spawnData.getOperation() == EntitySpawnData.Operation.VERIFY) {
                        EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.abandonDatabaseIdentityVerification(spawnData.getUuid(), spawnData.getVerificationEpoch()));
                    }
                }
            }
            catch (Exception cleanupException) {
                failure.addSuppressed(cleanupException);
            }
            finally {
                synchronized (Queue.class) {
                    discardConsumerData(users, consumerObject, id, action);
                    emptyAfterDiscard = consumerData.isEmpty();
                }
            }
        }
        return emptyAfterDiscard;
    }

    public static Integer inventoryTransactionGeneration(int processId, Object[] data, int action, String loggingId) {
        if (data == null || data.length < 7 || !(data[0] instanceof Integer) || !(data[1] instanceof Integer)
                || (int) data[1] != action || !(data[6] instanceof Integer)) {
            return null;
        }
        int id = (int) data[0];
        String[] userData = Consumer.consumerUsers.get(processId).get(id);
        Object object = QueuePayload.primary(Consumer.consumerObjects.get(processId).get(id));
        if (userData == null || userData.length == 0 || userData[0] == null || !(object instanceof Location)) {
            return null;
        }
        Location location = (Location) object;
        if (action == CONTAINER_TRANSACTION && location.getWorld() == null) {
            return null;
        }
        Material type = data[2] instanceof Material ? (Material) data[2] : null;
        String candidate = action == CONTAINER_TRANSACTION ? HopperTransactionUtils.getLoggingId(userData[0], type, location)
                : ItemTransactionProcess.getLoggingId(userData[0], location);
        return loggingId.equals(candidate) ? (Integer) data[6] : null;
    }

    private static boolean hasRetainedTrackingRow(Map<Integer, Object> consumerObject, Set<Integer> failedIds, int trackingRowId) {
        for (Map.Entry<Integer, Object> entry : consumerObject.entrySet()) {
            if (!failedIds.contains(entry.getKey())) {
                EntitySpawnData data = getEntitySpawnUpdate(entry.getValue());
                if (data != null && data.getTrackingRowId() == trackingRowId) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void discardConsumerData(Map<Integer, String[]> users, Map<Integer, Object> consumerObject, Integer id, int action) {
        Object object = QueuePayload.primary(consumerObject.get(id));
        if (action == -1) {
            if (object instanceof EntityContainerRollbackUpdate) {
                action = ENTITY_CONTAINER_TRANSITION_UPDATE;
            }
            else if (object instanceof EntitySpawnData) {
                action = ENTITY_SPAWN_UPDATE;
            }
        }
        if (ConsumerRuntime.isRollbackPublication(action, object)) {
            Consumer.completeRollbackPublications(1);
        }
        users.remove(id);
        consumerObject.remove(id);
    }

    static void completeFailedSubbatch(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject,
            int processedThrough, int attemptedThrough, CommitResult commitResult, long trackingSession) {
        if (commitResult.outcome == TransactionOutcome.RETAINED) {
            completeFailedConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough, attemptedThrough, true);
            return;
        }
        if (commitResult.isolatedPoisonEntry != null) {
            discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, processedThrough);
            Exception failure = commitResult.failure instanceof Exception
                    ? (Exception) commitResult.failure
                    : new IllegalStateException("Consumer transaction failed", commitResult.failure);
            discardFailedConsumerData(processId, consumerData, users, consumerObject, commitResult.isolatedPoisonEntry, failure, trackingSession);
            ConsumerRuntime.retrySubbatchLimits.remove(processId);
            deferConsumerRetry();
            return;
        }
        completeFailedConsumerBatch(processId, consumerData, batchData, users, consumerObject, processedThrough, attemptedThrough, false);
    }

    static boolean clearConsumerData(int processId, ArrayList<Object[]> consumerData, List<Object[]> batchData,
            Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int count) {
        synchronized (Queue.class) {
            boolean empty = discardProcessedConsumerData(processId, consumerData, batchData, users, consumerObject, count);
            if (empty) {
                users.clear();
                consumerObject.clear();
            }
            return empty;
        }
    }

}
