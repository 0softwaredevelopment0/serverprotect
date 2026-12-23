package net.serverprotect.consumer.process;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Location;

import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.consumer.process.core.ConsumerCommitCoordinator;
import net.serverprotect.consumer.process.core.ConsumerEntityFinalizer;
import net.serverprotect.consumer.process.core.ConsumerPreparation;
import net.serverprotect.consumer.process.core.ConsumerProcessor;
import net.serverprotect.consumer.process.core.ConsumerQueueManager;
import net.serverprotect.consumer.process.core.ConsumerRuntime;
import net.serverprotect.consumer.process.core.DatabaseLockUpdater;
import net.serverprotect.consumer.process.core.SqliteSupport;
import net.serverprotect.model.entity.EntitySpawnData;

public class Process {

    public static final int BLOCK_BREAK = 0;
    public static final int BLOCK_PLACE = 1;
    public static final int SIGN_TEXT = 2;
    public static final int CONTAINER_BREAK = 3;
    public static final int PLAYER_INTERACTION = 4;
    public static final int CONTAINER_TRANSACTION = 5;
    public static final int STRUCTURE_GROWTH = 6;
    public static final int ROLLBACK_UPDATE = 7;
    public static final int CONTAINER_ROLLBACK_UPDATE = 8;
    public static final int WORLD_INSERT = 9;
    public static final int SIGN_UPDATE = 10;
    public static final int SKULL_UPDATE = 11;
    public static final int PLAYER_CHAT = 12;
    public static final int PLAYER_COMMAND = 13;
    public static final int PLAYER_LOGIN = 14;
    public static final int PLAYER_LOGOUT = 15;
    public static final int ENTITY_KILL = 16;
    public static final int ENTITY_SPAWN = 17;
    public static final int NATURAL_BLOCK_BREAK = 20;
    public static final int MATERIAL_INSERT = 21;
    public static final int ART_INSERT = 22;
    public static final int ENTITY_INSERT = 23;
    public static final int PLAYER_KILL = 24;
    public static final int BLOCKDATA_INSERT = 25;
    public static final int ITEM_TRANSACTION = 26;
    public static final int INVENTORY_ROLLBACK_UPDATE = 27;
    public static final int INVENTORY_CONTAINER_ROLLBACK_UPDATE = 28;
    public static final int BLOCK_INVENTORY_ROLLBACK_UPDATE = 29;
    public static final int ENTITY_SPAWN_LOG = 30;
    public static final int ENTITY_SPAWN_UPDATE = 31;
    public static final int ENTITY_CONTAINER_TRANSACTION = 32;
    public static final int ENTITY_CONTAINER_ROLLBACK_UPDATE = 33;
    public static final int ENTITY_CONTAINER_TRANSITION_UPDATE = 34;
    public static final int ENTITY_INTERACTION = 35;
    public static final int SIGN_ROLLBACK_UPDATE = 36;

    public static int lastLockUpdate = 0;

    public static int getCurrentConsumerSize() {
        return ConsumerRuntime.getCurrentConsumerSize();
    }

    public static boolean isConsumerWriteFailurePropagationActive() {
        return ConsumerRuntime.isConsumerWriteFailurePropagationActive();
    }

    protected static void resetPreparationFailures() {
        ConsumerRuntime.resetPreparationFailures();
    }

    public static void resetSqliteCheckpointTimer() {
        SqliteSupport.resetSqliteCheckpointTimer();
    }

    public static void maybeCheckpointSqliteWal(Statement statement, boolean lastRun) {
        SqliteSupport.maybeCheckpointSqliteWal(statement, lastRun);
    }

    public static void maybeCheckpointSqliteWal(Statement statement, boolean lastRun, long nowNanos) {
        SqliteSupport.maybeCheckpointSqliteWal(statement, lastRun, nowNanos);
    }

    public static boolean isSqliteBusy(Throwable failure) {
        return SqliteSupport.isSqliteBusy(failure);
    }

    public static boolean isSqliteBusyException(Throwable failure) {
        return SqliteSupport.isSqliteBusyException(failure);
    }

    public static int consumerDelay(boolean backlog) {
        return ConsumerRuntime.consumerDelay(backlog);
    }

    public static int consumerDelay(boolean backlog, boolean stalled) {
        return ConsumerRuntime.consumerDelay(backlog, stalled);
    }

    public static boolean isRollbackPublication(int action, Object object) {
        return ConsumerRuntime.isRollbackPublication(action, object);
    }

    protected static void updateLockTable(ConsumerWriteBatch batch, int locked) {
        DatabaseLockUpdater.updateLockTable(batch, locked);
    }

    public static void processConsumer(int processId, boolean lastRun) {
        ConsumerProcessor.processConsumer(processId, lastRun);
    }

    protected static long processConsumerWithDeferredUntil(int processId, boolean lastRun) {
        return ConsumerProcessor.processConsumerWithDeferredUntil(processId, lastRun);
    }

    static void invalidateEntityInteractionIdentityConfirmation(EntitySpawnData data, Map<UUID, Location> identityConfirmations, Set<UUID> invalidatedIdentities) {
        ConsumerEntityFinalizer.invalidateEntityInteractionIdentityConfirmation(data, identityConfirmations, invalidatedIdentities);
    }

    static void preflightUser(ConsumerWriteBatch batch, Object[] data, Map<Integer, String[]> users) throws Exception {
        ConsumerPreparation.preflightUser(batch, data, users);
    }

    static void retryConsumerBatch(ArrayList<Object[]> consumerData, Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough) {
        ConsumerQueueManager.retryConsumerBatch(consumerData, users, consumerObject, processedThrough);
    }

    static void failConsumerBatch(ArrayList<Object[]> consumerData, Map<Integer, String[]> users, Map<Integer, Object> consumerObject, int processedThrough, int discardThrough) {
        ConsumerQueueManager.failConsumerBatch(consumerData, users, consumerObject, processedThrough, discardThrough);
    }

    static void completeFailedConsumerBatch(ArrayList<Object[]> consumerData, Map<Integer, String[]> users,
            Map<Integer, Object> consumerObject, int processedThrough, int attemptedThrough, boolean retainAttemptedRows) {
        ConsumerQueueManager.completeFailedConsumerBatch(consumerData, users, consumerObject, processedThrough, attemptedThrough, retainAttemptedRows);
    }

    static Integer inventoryTransactionGeneration(int processId, Object[] data, int action, String loggingId) {
        return ConsumerQueueManager.inventoryTransactionGeneration(processId, data, action, loggingId);
    }
}
