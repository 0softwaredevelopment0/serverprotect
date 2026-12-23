package net.serverprotect.consumer.process.core;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.EventPreparationException;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.Database;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.model.entity.EntitySpawnData;
import net.serverprotect.model.entity.EntitySpawnIdentity;
import net.serverprotect.utility.ErrorReporter;

import static net.serverprotect.consumer.process.Process.*;

public class ConsumerCommitCoordinator {

    enum TransactionOutcome {
        COMMITTED,
        RETRY,
        RETAINED,
        DISCARDED
    }

    static boolean beginConsumerTransaction(ConsumerWriteBatch batch) {
        try {
            batch.begin();
            return true;
        }
        catch (Exception e) {
            if (Database.isLockOwnershipFailure(e)) {
                Consumer.haltPersistence();
            }
            if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isSQLite() && SqliteSupport.isSqliteBusy(e)) {
                throw new SqliteBusySignal(e, false);
            }
            Database.reportDatabaseFailure(e);
            return false;
        }
    }

    static boolean shouldRetrySqliteBusy(ConsumerWriteBatch writeBatch, Throwable failure) {
        return ConfigHandler.databaseType != null
                && ConfigHandler.databaseType.isSQLite()
                && SqliteSupport.isSqliteBusy(failure)
                && !writeBatch.wasCommitAttempted()
                && !Consumer.isPersistenceHalted()
                && !Consumer.isShutdownDrainStopped()
                && !Thread.currentThread().isInterrupted();
    }

    private static int countNonNullEntries(List<Object[]> data, int fromIndex, int toIndex) {
        int count = 0;
        for (int index = fromIndex; index < toIndex; index++) {
            if (data.get(index) != null) {
                count++;
            }
        }
        return count;
    }

    private static Object[] firstNonNullEntry(List<Object[]> data, int fromIndex, int toIndex) {
        for (int index = fromIndex; index < toIndex; index++) {
            Object[] event = data.get(index);
            if (event != null) {
                return event;
            }
        }
        return null;
    }

    static boolean isDuckDBEntityBatchAction(int action) {
        return action == ENTITY_CONTAINER_TRANSACTION || action == ENTITY_INTERACTION || action == ENTITY_CONTAINER_ROLLBACK_UPDATE || action == ENTITY_SPAWN_LOG || action == ENTITY_SPAWN_UPDATE;
    }

    static boolean requiresIsolatedDuckDBTransaction(int action, Object object, Map<UUID, EntitySpawnIdentity> identities) {
        if (!ConfigHandler.databaseType.isDuckDB()) {
            return false;
        }
        if (action == ENTITY_CONTAINER_TRANSITION_UPDATE) {
            return true;
        }
        if (action == ENTITY_SPAWN_UPDATE && object instanceof EntitySpawnData) {
            EntitySpawnData update = (EntitySpawnData) object;
            if (ConsumerRuntime.isRollbackPublication(action, update) || update.getOperation() == EntitySpawnData.Operation.REVIVED) {
                return true;
            }
            EntitySpawnIdentity identity = identities.get(update.getUuid());
            return update.getOperation() == EntitySpawnData.Operation.REMOVED && identity != null && !identity.getUuid().equals(update.getUuid());
        }
        return false;
    }

    private static TransactionOutcome failedCommitOutcome(ConsumerWriteBatch batch, Throwable failure) {
        if (ConfigHandler.databaseType != null && ConfigHandler.databaseType.isSQLite() && SqliteSupport.isSqliteBusy(failure)) {
            return TransactionOutcome.RETAINED;
        }
        return !batch.wasCommitAttempted() || batch.wasCommitDefinitelyRejected() ? TransactionOutcome.RETAINED : TransactionOutcome.DISCARDED;
    }

    static TransactionOutcome commit(ConsumerWriteBatch batch) {
        return commitChecked(batch).outcome;
    }

    static CommitResult commitChecked(ConsumerWriteBatch batch) {
        try {
            boolean committed = batch.commit();
            if (committed) {
                return CommitResult.committed();
            }
            Throwable failure = batch.getCommitFailure();
            if (Database.isLockOwnershipFailure(failure)) {
                Consumer.haltPersistence();
            }
            return new CommitResult(failedCommitOutcome(batch, failure), failure, null);
        }
        catch (Exception e) {
            if (Database.isLockOwnershipFailure(e)) {
                Consumer.haltPersistence();
            }
            boolean sqliteBusy = ConfigHandler.databaseType != null && ConfigHandler.databaseType.isSQLite() && SqliteSupport.isSqliteBusy(e);
            if (!sqliteBusy || batch.wasCommitAttempted()) {
                Database.reportDatabaseFailure(e);
            }
            batch.rollback();
            return new CommitResult(failedCommitOutcome(batch, e), e, null);
        }
    }

    static CommitResult commitSubbatch(int processId, ConsumerWriteBatch batch, List<Object[]> data, int fromIndex, int toIndex) {
        CommitResult result = commitChecked(batch);
        return applySubbatchBisection(processId, data, fromIndex, toIndex, result);
    }

    static CommitResult failDeferredFlushSubbatch(int processId, ConsumerWriteBatch batch, List<Object[]> data, int fromIndex, int toIndex, Throwable failure) {
        if (Database.isLockOwnershipFailure(failure)) {
            Consumer.haltPersistence();
        }
        boolean recoveryRequested = DuckDBRecovery.request(failure);
        if (Consumer.transacting) {
            batch.rollback();
        }
        boolean sqliteBusy = !recoveryRequested
                && ConfigHandler.databaseType != null
                && ConfigHandler.databaseType.isSQLite()
                && SqliteSupport.isSqliteBusy(failure);
        if (!sqliteBusy) {
            Database.reportDatabaseFailure(failure);
        }
        CommitResult result = new CommitResult(TransactionOutcome.RETAINED, failure, null);
        return applySubbatchBisection(processId, data, fromIndex, toIndex, result);
    }

    private static CommitResult applySubbatchBisection(int processId, List<Object[]> data, int fromIndex, int toIndex, CommitResult result) {
        if (result.outcome == TransactionOutcome.RETAINED
                && (ConfigHandler.databaseType == null || !ConfigHandler.databaseType.isClickHouse())
                && !DuckDBRecovery.isPending()
                && !Consumer.isPersistenceHalted()
                && !Database.isLockOwnershipFailure(result.failure)
                && EventPreparationException.shouldLimitRetries(result.failure, ConfigHandler.databaseType)) {
            int subbatchCount = countNonNullEntries(data, fromIndex, toIndex);
            if (subbatchCount > 1) {
                ConsumerRuntime.retrySubbatchLimits.put(processId, Math.max(1, subbatchCount / 2));
                return result;
            }
            Object[] isolatedEvent = firstNonNullEntry(data, fromIndex, toIndex);
            UUID isolatedToken = ConsumerRuntime.resolveStorageToken(isolatedEvent);
            if (isolatedEvent != null && isolatedToken != null
                    && ConsumerRuntime.transactionFailures.merge(isolatedToken, 1, Integer::sum) >= ConsumerRuntime.MAX_TRANSACTION_FAILURES) {
                ErrorReporter.report(new IllegalStateException("Dropped consumer record after " + ConsumerRuntime.MAX_TRANSACTION_FAILURES
                        + " failed transaction attempts", result.failure));
                return new CommitResult(TransactionOutcome.DISCARDED, result.failure, isolatedEvent);
            }
        }
        return result;
    }

    static final class CommitResult {

        final TransactionOutcome outcome;
        final Throwable failure;
        final Object[] isolatedPoisonEntry;

        CommitResult(TransactionOutcome outcome, Throwable failure, Object[] isolatedPoisonEntry) {
            this.outcome = outcome;
            this.failure = failure;
            this.isolatedPoisonEntry = isolatedPoisonEntry;
        }

        static CommitResult committed() {
            return new CommitResult(TransactionOutcome.COMMITTED, null, null);
        }
    }

    static final class SqliteBusySignal extends RuntimeException {

        private static final long serialVersionUID = 1L;
        final boolean handled;

        SqliteBusySignal(Throwable cause, boolean handled) {
            super(null, cause, false, false);
            this.handled = handled;
        }
    }

}
