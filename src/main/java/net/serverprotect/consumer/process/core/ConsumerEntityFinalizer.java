package net.serverprotect.consumer.process.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Queue;
import net.serverprotect.consumer.process.core.ConsumerCommitCoordinator.TransactionOutcome;
import net.serverprotect.database.ConsumerEntitySpawnUpdates;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.logger.EntityInteractionLogger;
import net.serverprotect.database.statement.EntitySpawnStatement;
import net.serverprotect.model.entity.EntityContainerTransaction;
import net.serverprotect.model.entity.EntityInteraction;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;
import net.serverprotect.utility.EntitySpawnSession;
import net.serverprotect.utility.EntitySpawnTracking;
import net.serverprotect.utility.ErrorReporter;
import org.bukkit.Location;

public class ConsumerEntityFinalizer {

    private static void retryEntityContainerTransaction(String user, EntityContainerTransaction transaction) {
        EntityContainerTransaction retry = transaction.retry();
        if (retry != null) {
            Queue.queueEntityContainerTransaction(user, retry);
        }
        else { // only print exception on development branch
            ErrorReporter.report(new IllegalStateException("Dropped entity container transaction without tracking row: " + transaction.getEntityUuid()), ConfigHandler.EDITION_BRANCH.contains("-dev"));
        }
    }

    private static void retryEntityInteraction(String user, EntityInteraction interaction, long trackingSession) {
        EntityInteraction retry = interaction.retry();
        if (retry != null) {
            EntitySpawnSession.applyCommit(trackingSession, () -> Queue.queueEntityInteraction(user, retry));
        }
        else {
            EntitySpawnSession.applyCommit(trackingSession, () -> cancelEntityInteractionPromotion(interaction));
            ErrorReporter.report(new IllegalStateException("Dropped entity interaction after repeated persistence failures: " + interaction.getEntityUuid()), ConfigHandler.EDITION_BRANCH.contains("-dev"));
        }
    }

    static void cancelEntityInteractionPromotion(EntityInteraction interaction) {
        if (interaction.hasIdentityPromotion()) {
            EntitySpawnTracking.cancelDatabaseIdentityPromotion(interaction.getEntityUuid(), interaction.getCurrentLocation());
        }
    }

    public static void invalidateEntityInteractionIdentityConfirmation(EntitySpawnData data, Map<UUID, Location> identityConfirmations, Set<UUID> invalidatedIdentities) {
        if (data.getOperation() != EntitySpawnData.Operation.REMOVED || data.getUuid() == null) {
            return;
        }
        identityConfirmations.remove(data.getUuid());
        invalidatedIdentities.add(data.getUuid());
    }

    private static void completeEntityInteractions(List<PendingEntityInteraction> interactions, Map<UUID, Location> identityConfirmations, Set<UUID> invalidatedIdentities, Set<UUID> promotedIdentities, Map<UUID, EntitySpawnIdentity> identities, TransactionOutcome outcome) {
        completeEntityInteractions(interactions, identityConfirmations, invalidatedIdentities, promotedIdentities, identities, outcome, EntitySpawnSession.current());
    }

    static void completeEntityInteractions(List<PendingEntityInteraction> interactions, Map<UUID, Location> identityConfirmations, Set<UUID> invalidatedIdentities, Set<UUID> promotedIdentities, Map<UUID, EntitySpawnIdentity> identities, TransactionOutcome outcome, long trackingSession) {
        if (outcome == TransactionOutcome.COMMITTED) {
            for (Map.Entry<UUID, Location> entry : identityConfirmations.entrySet()) {
                if (invalidatedIdentities.contains(entry.getKey())) {
                    continue;
                }
                try {
                    EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.confirmDatabaseIdentity(entry.getKey(), entry.getValue()));
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
            Set<UUID> clearedIdentities = new HashSet<>(invalidatedIdentities);
            for (PendingEntityInteraction pending : interactions) {
                if (!pending.retryRequired && !pending.identityActive) {
                    clearedIdentities.add(pending.interaction.getEntityUuid());
                }
            }
            for (UUID uuid : clearedIdentities) {
                try {
                    EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.clearTracking(uuid));
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
        }
        else if (outcome == TransactionOutcome.DISCARDED) {
            Set<UUID> verifiedIdentities = new HashSet<>();
            for (PendingEntityInteraction pending : interactions) {
                if (pending.retryRequired) {
                    EntitySpawnSession.applyCommit(trackingSession, () -> cancelEntityInteractionPromotion(pending.interaction));
                    continue;
                }
                UUID uuid = pending.interaction.getEntityUuid();
                if (!verifiedIdentities.add(uuid)) {
                    continue;
                }
                try {
                    EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.verifyPendingDatabaseIdentity(uuid, pending.interaction.getCurrentLocation()));
                }
                catch (Exception e) {
                    verifiedIdentities.remove(uuid);
                    ErrorReporter.report(e);
                }
            }
            for (PendingEntityInteraction pending : interactions) {
                if (!pending.retryRequired && verifiedIdentities.contains(pending.interaction.getEntityUuid())) {
                    EntitySpawnSession.applyCommit(trackingSession, () -> cancelEntityInteractionPromotion(pending.interaction));
                }
            }
        }
        if (outcome == TransactionOutcome.COMMITTED || outcome == TransactionOutcome.RETRY) {
            for (PendingEntityInteraction pending : interactions) {
                if (outcome == TransactionOutcome.COMMITTED && !pending.retryRequired) {
                    continue;
                }
                try {
                    retryEntityInteraction(pending.user, pending.interaction, trackingSession);
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
        }
        if (outcome != TransactionOutcome.COMMITTED) {
            for (UUID uuid : promotedIdentities) {
                identities.remove(uuid);
            }
        }
        interactions.clear();
        identityConfirmations.clear();
        invalidatedIdentities.clear();
        promotedIdentities.clear();
    }

    private static void retryEntityContainerRollbacks(List<EntityContainerRollbackRetry> updates, TransactionOutcome outcome) {
        if (outcome == TransactionOutcome.COMMITTED || outcome == TransactionOutcome.RETRY) {
            for (EntityContainerRollbackRetry update : updates) {
                if (outcome == TransactionOutcome.COMMITTED && !update.retryRequired) {
                    continue;
                }
                try {
                    Queue.queueEntityContainerRollbackUpdate(update.user, update.location, update.rows, update.rollbackType, update.inventoryRollback);
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
        }
        updates.clear();
    }

    static void logEntityInteraction(ConsumerWriteBatch batch,
            EntityInteraction interaction, EntityInteractionLogger.LogContext context,
            EntitySpawnIdentity[] identity, boolean[] active) throws Exception {
        batch.executeAtomically("entity_interaction_log", () -> {
            if (identity[0] == null) {
                identity[0] = EntitySpawnStatement.insertIdentity(batch, interaction.getTime(), interaction.getEntityUuid(), interaction.getOrigin(), interaction.getCurrentLocation());
            }
            active[0] = EntityInteractionLogger.log(batch, identity[0], interaction, context);
        });
    }

    private static void completeEntityContainerTransactions(List<PendingEntityContainerTransaction> transactions, TransactionOutcome outcome) {
        if (outcome == TransactionOutcome.COMMITTED || outcome == TransactionOutcome.RETRY) {
            for (PendingEntityContainerTransaction pending : transactions) {
                if (outcome == TransactionOutcome.COMMITTED && !pending.retryRequired) {
                    continue;
                }
                try {
                    retryEntityContainerTransaction(pending.user, pending.transaction);
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
        }
        transactions.clear();
    }

    private static void completeEntitySpawnLogs(List<PendingEntitySpawnLog> pendingEntitySpawnLogs, TransactionOutcome outcome) {
        completeEntitySpawnLogs(pendingEntitySpawnLogs, outcome, EntitySpawnSession.current());
    }

    static void completeEntitySpawnLogs(List<PendingEntitySpawnLog> pendingEntitySpawnLogs, TransactionOutcome outcome, long trackingSession) {
        for (PendingEntitySpawnLog pending : pendingEntitySpawnLogs) {
            EntitySpawnData spawnData = pending.data;
            if (outcome == TransactionOutcome.COMMITTED) {
                if (pending.retryRequired) {
                    retryEntitySpawnLog(pending, trackingSession);
                }
                else {
                    try {
                        if (pending.confirmIdentity) {
                            EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.confirmDatabaseIdentity(spawnData.getUuid(), spawnData.getLocation()));
                        }
                        else {
                            EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.clearTracking(spawnData.getUuid()));
                        }
                    }
                    catch (Exception e) {
                        ErrorReporter.report(e);
                    }
                }
            }
            else if (outcome != TransactionOutcome.RETAINED) {
                try {
                    EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.reverifyDatabaseRow(spawnData.getUuid(), spawnData.getLocation()));
                }
                catch (Exception e) {
                    ErrorReporter.report(e);
                }
            }
        }
        pendingEntitySpawnLogs.clear();
    }

    private static void retryEntitySpawnLog(PendingEntitySpawnLog pending, long trackingSession) {
        EntitySpawnData spawnData = pending.data;
        try {
            EntitySpawnData retry = spawnData.retryLog();
            if (retry != null) {
                EntitySpawnSession.applyCommit(trackingSession, () -> Queue.queueEntitySpawnLog(pending.user, retry));
            }
            else {
                EntitySpawnSession.applyCommit(trackingSession, () -> EntitySpawnTracking.clearTracking(spawnData.getUuid()));
                ErrorReporter.report(new IllegalStateException("Dropped entity spawn log after repeated persistence failures: " + spawnData.getUuid()), ConfigHandler.EDITION_BRANCH.contains("-dev"));
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }

    static void completeTransactionState(ConsumerEntitySpawnUpdates entitySpawnUpdates, List<PendingEntityContainerTransaction> pendingEntityContainerTransactions, List<EntityContainerRollbackRetry> pendingEntityContainerRollbacks, List<PendingEntityInteraction> pendingEntityInteractions, Map<UUID, Location> pendingEntityIdentityConfirmations, Set<UUID> invalidatedEntityIdentityConfirmations, Set<UUID> promotedEntityIdentities, Map<UUID, EntitySpawnIdentity> entitySpawnIdentities, List<PendingEntitySpawnLog> pendingEntitySpawnLogs, TransactionOutcome outcome, long trackingSession) {
        try {
            if (entitySpawnUpdates != null) {
                if (outcome == TransactionOutcome.RETAINED) {
                    entitySpawnUpdates.afterRetain();
                }
                else if (outcome == TransactionOutcome.DISCARDED) {
                    entitySpawnUpdates.afterDiscard();
                }
                else {
                    entitySpawnUpdates.afterCommit(outcome == TransactionOutcome.COMMITTED);
                }
            }
        }
        finally {
            try {
                completeEntityContainerTransactions(pendingEntityContainerTransactions, outcome);
            }
            finally {
                try {
                    retryEntityContainerRollbacks(pendingEntityContainerRollbacks, outcome);
                }
                finally {
                    try {
                        completeEntityInteractions(pendingEntityInteractions, pendingEntityIdentityConfirmations, invalidatedEntityIdentityConfirmations, promotedEntityIdentities, entitySpawnIdentities, outcome, trackingSession);
                    }
                    finally {
                        completeEntitySpawnLogs(pendingEntitySpawnLogs, outcome, trackingSession);
                    }
                }
            }
        }
    }

    static final class PendingEntityContainerTransaction {

        final String user;
        final EntityContainerTransaction transaction;
        final boolean retryRequired;

        PendingEntityContainerTransaction(String user, EntityContainerTransaction transaction, boolean retryRequired) {
            this.user = user;
            this.transaction = transaction;
            this.retryRequired = retryRequired;
        }
    }

    static final class EntityContainerRollbackRetry {

        final String user;
        final Location location;
        final List<Object[]> rows;
        final int rollbackType;
        final boolean inventoryRollback;
        final boolean retryRequired;

        EntityContainerRollbackRetry(String user, Location location, List<Object[]> rows, int rollbackType, boolean inventoryRollback, boolean retryRequired) {
            this.user = user;
            this.location = location == null ? null : location.clone();
            this.rows = new ArrayList<>(rows.size());
            for (Object[] row : rows) {
                if (row != null && row.length > 9 && row[0] instanceof Long && row[9] instanceof Integer) {
                    Object[] copy = new Object[10];
                    copy[0] = row[0];
                    copy[9] = row[9];
                    this.rows.add(copy);
                }
            }
            this.rollbackType = rollbackType;
            this.inventoryRollback = inventoryRollback;
            this.retryRequired = retryRequired;
        }
    }

    static final class PendingEntitySpawnLog {

        final String user;
        final EntitySpawnData data;
        final boolean confirmIdentity;
        final boolean retryRequired;

        PendingEntitySpawnLog(String user, EntitySpawnData data, boolean confirmIdentity, boolean retryRequired) {
            this.user = user;
            this.data = data;
            this.confirmIdentity = confirmIdentity;
            this.retryRequired = retryRequired;
        }
    }

    static final class PendingEntityInteraction {

        final String user;
        final EntityInteraction interaction;
        final boolean identityActive;
        final boolean retryRequired;

        PendingEntityInteraction(String user, EntityInteraction interaction, boolean identityActive, boolean retryRequired) {
            this.user = user;
            this.interaction = interaction;
            this.identityActive = identityActive;
            this.retryRequired = retryRequired;
        }
    }

}
