package net.serverprotect.services.runtime;

import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.Consumer.OperationStartResult;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.services.ServerProtectRuntime.ClaimOutcome;
import net.serverprotect.services.ServerProtectRuntime.MaintenanceKind;
import net.serverprotect.services.ServerProtectRuntime.OperationClaim;
import net.serverprotect.services.ServerProtectRuntime.OperationGate;
import net.serverprotect.services.ServerProtectRuntime.OperationKind;
import net.serverprotect.services.ServerProtectRuntime.RetainedDatabaseLockTarget;

/**
 * Operation admission, rollback/maintenance claim bookkeeping, database fencing
 * and legacy reload/purge/rollback gate lifecycle.
 */
public final class OperationCoordinator {

    private static final Object LEGACY_ROLLBACK_TOKEN = new Object();

    private final ServerProtectRuntime runtime;
    private final RuntimeState state;
    private final LifecycleCoordinator lifecycle;

    public OperationCoordinator(ServerProtectRuntime runtime, RuntimeState state, LifecycleCoordinator lifecycle) {
        this.runtime = runtime;
        this.state = state;
        this.lifecycle = lifecycle;
    }

    public boolean canAcquireUnscopedRead() {
        synchronized (state.operationMonitor) {
            return !state.shuttingDown && !state.operationGate.isAdmissionClosed()
                    && !state.databaseReopenRequired && !state.operationGate.consumerCleanupPending
                    && !state.operationGate.maintenanceClaimed && !state.operationGate.isMaintenanceDrainingLocked();
        }
    }

    public boolean canAllocateInMemoryIdentifier() {
        synchronized (state.operationMonitor) {
            if ((state.shuttingDown || state.operationGate.isAdmissionClosed() || state.operationGate.consumerCleanupPending)
                    && !state.runtimeFlags.isShutdownDrainRunning()
                    && !ConfigHandler.shutdownDrainRunning) {
                return false;
            }
            if (state.operationGate.maintenanceClaimed
                    && (state.operationGate.activeMaintenanceKind == MaintenanceKind.RELOAD
                            || state.operationGate.activeMaintenanceKind == MaintenanceKind.MIGRATION
                            || state.operationGate.activeMaintenanceKind == MaintenanceKind.CONVERTER)) {
                return false;
            }
            return true;
        }
    }

    public ServerProtectRuntime.DatabaseReadLease tryAcquireDatabaseRead() {
        return tryAcquireDatabaseRead(null);
    }

    public ServerProtectRuntime.DatabaseReadLease tryAcquireDatabaseRead(OperationClaim operationClaim) {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReopenRequired
                    || state.operationGate.consumerCleanupPending) {
                return null;
            }
            if (operationClaim == null) {
                if (state.operationGate.maintenanceClaimed || state.operationGate.isMaintenanceDrainingLocked()) {
                    return null;
                }
            }
            else if (!operationClaim.isActive()
                    || (operationClaim.kind == OperationKind.MAINTENANCE && state.activeMaintenanceOperation != operationClaim)
                    || (operationClaim.kind == OperationKind.ROLLBACK && !operationClaim.isActiveRollbackClaim())) {
                return null;
            }
            state.operationGate.activeDatabaseReads++;
            return runtime.new DatabaseReadLease(state.databaseHandle, state.lastSnapshot);
        }
    }

    public ClaimOutcome tryBeginRollbackOperation() {
        return tryBeginRollbackOperation(null, true);
    }

    public ClaimOutcome tryBeginRollbackOperation(String ownerKey, boolean requiresPersistence) {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.operationGate.consumerCleanupPending) {
                return new ClaimOutcome(null, OperationStartResult.INTERRUPTED);
            }
            if (requiresPersistence && state.isEffectivePersistenceHaltedLocked()) {
                return new ClaimOutcome(null, OperationStartResult.PERSISTENCE_HALTED);
            }
            if (state.databaseReopenRequired || state.isEffectiveDatabaseReloadPausedLocked()
                    || state.operationGate.activeMaintenanceKind == MaintenanceKind.RELOAD
                    || state.operationGate.activeMaintenanceKind == MaintenanceKind.RECOVERY) {
                return new ClaimOutcome(null, OperationStartResult.RELOAD_RUNNING);
            }
            if (state.isEffectivePurgeRunningLocked() || state.isEffectiveBackgroundPurgeRunningLocked()
                    || state.operationGate.activeMaintenanceKind == MaintenanceKind.PURGE
                    || state.operationGate.activeMaintenanceKind == MaintenanceKind.BACKGROUND_PURGE) {
                return new ClaimOutcome(null, OperationStartResult.PURGE_RUNNING);
            }
            if (state.operationGate.maintenanceClaimed || state.operationGate.isMaintenanceDrainingLocked()) {
                return new ClaimOutcome(null, OperationStartResult.RELOAD_RUNNING);
            }
            if (ownerKey != null) {
                if (state.operationGate.activeRollbackOwners.contains(ownerKey)
                        || (state.syncLegacyGlobals && ConfigHandler.activeRollbacks.containsKey(ownerKey))) {
                    return new ClaimOutcome(null, OperationStartResult.ROLLBACK_RUNNING);
                }
            }
            else if (state.operationGate.activeRollbackOperations > 0
                    || (state.syncLegacyGlobals && !ConfigHandler.activeRollbacks.isEmpty())) {
                return new ClaimOutcome(null, OperationStartResult.ROLLBACK_RUNNING);
            }

            OperationClaim claim = runtime.new OperationClaim(OperationKind.ROLLBACK, null, ownerKey);
            state.operationGate.activeRollbackOperations++;
            if (ownerKey != null) {
                state.operationGate.activeRollbackOwners.add(ownerKey);
                state.operationGate.activeRollbackOwnerTokens.put(ownerKey, claim);
                if (state.syncLegacyGlobals) {
                    ConfigHandler.activeRollbacks.put(ownerKey, true);
                }
            }
            return new ClaimOutcome(claim, OperationStartResult.STARTED);
        }
    }

    public ClaimOutcome tryBeginMaintenanceOperation(MaintenanceKind kind, boolean allowActiveRollbacks) {
        return awaitBeginMaintenanceOperation(kind, 0L, allowActiveRollbacks);
    }

    public ClaimOutcome awaitBeginMaintenanceOperation(MaintenanceKind kind, long timeoutMillis, boolean allowActiveRollbacks) {
        Objects.requireNonNull(kind, "kind");
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
        boolean draining = false;
        synchronized (state.operationMonitor) {
            try {
                while (true) {
                    OperationStartResult rejection = maintenanceContentionLocked(kind, allowActiveRollbacks);
                    if (rejection != null) {
                        return new ClaimOutcome(null, rejection);
                    }
                    if (state.operationGate.activeDatabaseReads == 0) {
                        break;
                    }
                    long remainingNanos = deadline - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        return new ClaimOutcome(null, maintenanceContentionCode(kind));
                    }
                    if (!draining) {
                        state.operationGate.maintenanceDrainWaiters++;
                        draining = true;
                    }
                    long waitMillis = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                    try {
                        state.operationMonitor.wait(waitMillis);
                    }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return new ClaimOutcome(null, OperationStartResult.INTERRUPTED);
                    }
                }

                OperationClaim claim = runtime.new OperationClaim(OperationKind.MAINTENANCE, kind, null);
                state.operationGate.maintenanceClaimed = true;
                state.operationGate.activeMaintenanceKind = kind;
                state.activeMaintenanceOperation = claim;
                if (kind == MaintenanceKind.RELOAD || kind == MaintenanceKind.RECOVERY) {
                    state.databaseReloadRunning = true;
                    state.databaseReloadPaused = true;
                }
                else if (kind == MaintenanceKind.PURGE) {
                    state.commandBusyState.setPurgeRunning(true);
                    if (state.syncLegacyGlobals) {
                        ConfigHandler.purgeRunning = true;
                    }
                }
                else if (kind == MaintenanceKind.BACKGROUND_PURGE) {
                    state.backgroundPurgeRunning = true;
                }
                else if (kind == MaintenanceKind.MIGRATION) {
                    state.commandBusyState.setMigrationRunning(true);
                    if (state.syncLegacyGlobals) {
                        ConfigHandler.migrationRunning = true;
                    }
                }
                else if (kind == MaintenanceKind.CONVERTER) {
                    state.commandBusyState.setConverterRunning(true);
                    if (state.syncLegacyGlobals) {
                        ConfigHandler.converterRunning = true;
                    }
                }
                state.operationMonitor.notifyAll();
                return new ClaimOutcome(claim, OperationStartResult.STARTED);
            }
            finally {
                if (draining) {
                    if (state.operationGate.maintenanceDrainWaiters > 0) {
                        state.operationGate.maintenanceDrainWaiters--;
                    }
                    state.operationMonitor.notifyAll();
                }
            }
        }
    }

    private OperationStartResult maintenanceContentionLocked(MaintenanceKind kind, boolean allowActiveRollbacks) {
        if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                || state.operationGate.consumerCleanupPending) {
            return OperationStartResult.INTERRUPTED;
        }
        if (state.isEffectivePersistenceHaltedLocked()) {
            return OperationStartResult.PERSISTENCE_HALTED;
        }
        if (state.operationGate.maintenanceClaimed) {
            return maintenanceContentionCode(state.operationGate.activeMaintenanceKind);
        }
        if (state.isEffectiveDatabaseReloadRunningLocked()) {
            return OperationStartResult.RELOAD_RUNNING;
        }
        if (state.isEffectivePurgeRunningLocked() || state.isEffectiveBackgroundPurgeRunningLocked()) {
            return OperationStartResult.PURGE_RUNNING;
        }
        if (kind != MaintenanceKind.RELOAD && kind != MaintenanceKind.RECOVERY
                && (state.databaseReopenRequired || state.isEffectiveDatabaseReloadPausedLocked())) {
            return OperationStartResult.RELOAD_RUNNING;
        }
        if (!allowActiveRollbacks && (state.operationGate.activeRollbackOperations > 0
                || state.operationGate.pendingRollbackPublications > 0
                || (state.syncLegacyGlobals && !ConfigHandler.activeRollbacks.isEmpty()))) {
            return OperationStartResult.ROLLBACK_RUNNING;
        }
        return null;
    }

    private static OperationStartResult maintenanceContentionCode(MaintenanceKind kind) {
        if (kind == MaintenanceKind.PURGE || kind == MaintenanceKind.BACKGROUND_PURGE) {
            return OperationStartResult.PURGE_RUNNING;
        }
        return OperationStartResult.RELOAD_RUNNING;
    }

    public void releaseRollbackOwner(String ownerKey) {
        boolean finishDeferred = false;
        synchronized (state.operationMonitor) {
            if (ownerKey != null) {
                state.operationGate.activeRollbackOwnerTokens.remove(ownerKey);
                boolean removed = state.operationGate.activeRollbackOwners.remove(ownerKey);
                if (removed && state.operationGate.activeRollbackOperations > 0) {
                    state.operationGate.activeRollbackOperations--;
                }
                if (state.syncLegacyGlobals) {
                    ConfigHandler.activeRollbacks.remove(ownerKey);
                }
                finishDeferred = state.shouldFinishDeferredShutdownLocked();
                state.operationMonitor.notifyAll();
            }
        }
        if (finishDeferred) {
            lifecycle.scheduleDeferredShutdownCleanup();
        }
    }

    public void registerRollbackPublications(int count) {
        if (count <= 0) {
            return;
        }
        synchronized (state.operationMonitor) {
            state.operationGate.pendingRollbackPublications += count;
        }
    }

    public void completeRollbackPublications(int count) {
        if (count <= 0) {
            return;
        }
        boolean finishDeferred;
        synchronized (state.operationMonitor) {
            if (state.operationGate.pendingRollbackPublications < count) {
                throw new IllegalStateException("Invalid rollback publication completion");
            }
            state.operationGate.pendingRollbackPublications -= count;
            finishDeferred = state.shouldFinishDeferredShutdownLocked();
            state.operationMonitor.notifyAll();
        }
        if (finishDeferred) {
            lifecycle.scheduleDeferredShutdownCleanup();
        }
    }

    public boolean trySetManualPause(boolean paused) {
        synchronized (state.operationMonitor) {
            if (state.databaseReopenRequired || state.isEffectiveDatabaseReloadPausedLocked()
                    || state.isEffectivePersistenceHaltedLocked()
                    || state.commandBusyState.isConverterRunning() || state.commandBusyState.isMigrationRunning()
                    || state.isEffectivePurgeRunningLocked()
                    || (state.syncLegacyGlobals && (ConfigHandler.converterRunning || ConfigHandler.migrationRunning))) {
                return false;
            }
            state.manualPause = paused;
            if (state.syncLegacyGlobals) {
                ConfigHandler.pauseConsumer = paused;
            }
            return true;
        }
    }

    public ServerProtectRuntime.ConsumerPauseResult setConsumerPausedFromCommand(boolean paused) {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed() || !state.enabled) {
                return ServerProtectRuntime.ConsumerPauseResult.UNAVAILABLE;
            }
            if (state.databaseReopenRequired || state.isEffectiveDatabaseReloadPausedLocked()
                    || state.isEffectivePersistenceHaltedLocked()
                    || state.commandBusyState.isConverterRunning() || state.commandBusyState.isMigrationRunning()
                    || state.isEffectivePurgeRunningLocked()
                    || (state.syncLegacyGlobals && (ConfigHandler.converterRunning || ConfigHandler.migrationRunning))) {
                return ServerProtectRuntime.ConsumerPauseResult.BUSY;
            }
            boolean current = state.syncLegacyGlobals ? ConfigHandler.pauseConsumer : state.manualPause;
            if (current == paused) {
                return ServerProtectRuntime.ConsumerPauseResult.UNCHANGED;
            }
            state.manualPause = paused;
            if (state.syncLegacyGlobals) {
                ConfigHandler.pauseConsumer = paused;
            }
            return ServerProtectRuntime.ConsumerPauseResult.CHANGED;
        }
    }

    public OperationStartResult beginLegacyReload(boolean allowActiveRollbacks) {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                    || state.operationGate.consumerCleanupPending) {
                return OperationStartResult.INTERRUPTED;
            }
            if (state.isEffectivePersistenceHaltedLocked()) {
                return OperationStartResult.PERSISTENCE_HALTED;
            }
            if (state.operationGate.maintenanceClaimed) {
                return maintenanceContentionCode(state.operationGate.activeMaintenanceKind);
            }
            if (!allowActiveRollbacks && (state.operationGate.activeRollbackOperations > 0
                    || state.operationGate.pendingRollbackPublications > 0)) {
                return OperationStartResult.ROLLBACK_RUNNING;
            }
            state.databaseReloadRunning = true;
            state.databaseReloadPaused = true;
            state.operationGate.maintenanceClaimed = true;
            state.operationGate.activeMaintenanceKind = allowActiveRollbacks ? MaintenanceKind.RECOVERY : MaintenanceKind.RELOAD;
            state.operationMonitor.notifyAll();
            return OperationStartResult.STARTED;
        }
    }

    public void endLegacyReload(boolean resumePersistence) {
        boolean finishDeferred;
        synchronized (state.operationMonitor) {
            state.databaseReloadRunning = false;
            if (resumePersistence && !state.isEffectivePersistenceHaltedLocked()) {
                state.databaseReloadPaused = false;
                state.databaseReopenRequired = false;
                state.retainedDatabaseLockTarget = null;
                state.runtimeFlags.setDatabaseReachable(true);
            }
            if (state.operationGate.activeMaintenanceKind == MaintenanceKind.RELOAD
                    || state.operationGate.activeMaintenanceKind == MaintenanceKind.RECOVERY) {
                state.operationGate.maintenanceClaimed = false;
                state.operationGate.activeMaintenanceKind = null;
            }
            finishDeferred = state.shouldFinishDeferredShutdownLocked();
            state.operationMonitor.notifyAll();
        }
        if (finishDeferred) {
            lifecycle.scheduleDeferredShutdownCleanup();
        }
    }

    public OperationStartResult beginLegacyPurge(boolean background) {
        return beginLegacyPurge(background, RuntimeState.DEFAULT_PURGE_READ_DRAIN_TIMEOUT_MILLIS);
    }

    public OperationStartResult beginLegacyPurge(boolean background, long readDrainTimeoutMillis) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, readDrainTimeoutMillis));
        boolean draining = false;
        synchronized (state.operationMonitor) {
            try {
                while (true) {
                    OperationStartResult rejection = legacyPurgeContentionLocked();
                    if (rejection != null) {
                        return rejection;
                    }
                    if (state.operationGate.activeDatabaseReads == 0) {
                        break;
                    }
                    long remainingNanos = deadline - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        return OperationStartResult.RELOAD_RUNNING;
                    }
                    if (!draining) {
                        state.operationGate.maintenanceDrainWaiters++;
                        draining = true;
                    }
                    long waitMillis = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                    try {
                        state.operationMonitor.wait(waitMillis);
                    }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return OperationStartResult.INTERRUPTED;
                    }
                }
                if (background) {
                    state.backgroundPurgeRunning = true;
                }
                else {
                    state.commandBusyState.setPurgeRunning(true);
                }
                state.operationGate.maintenanceClaimed = true;
                state.operationGate.activeMaintenanceKind = background ? MaintenanceKind.BACKGROUND_PURGE : MaintenanceKind.PURGE;
                state.operationMonitor.notifyAll();
                return OperationStartResult.STARTED;
            }
            finally {
                if (draining) {
                    if (state.operationGate.maintenanceDrainWaiters > 0) {
                        state.operationGate.maintenanceDrainWaiters--;
                    }
                    state.operationMonitor.notifyAll();
                }
            }
        }
    }

    public boolean isLegacyPurgeBlockedOnlyByReads() {
        synchronized (state.operationMonitor) {
            return legacyPurgeContentionLocked() == null && state.operationGate.activeDatabaseReads > 0;
        }
    }

    public OperationStartResult awaitPurgeReadDrain(long timeoutMillis) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
        boolean draining = false;
        synchronized (state.operationMonitor) {
            try {
                while (true) {
                    OperationStartResult rejection = legacyPurgeContentionLocked();
                    if (rejection != null) {
                        return rejection;
                    }
                    if (state.operationGate.activeDatabaseReads == 0) {
                        return OperationStartResult.STARTED;
                    }
                    long remainingNanos = deadline - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        return OperationStartResult.RELOAD_RUNNING;
                    }
                    if (!draining) {
                        state.operationGate.maintenanceDrainWaiters++;
                        draining = true;
                    }
                    long waitMillis = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                    try {
                        state.operationMonitor.wait(waitMillis);
                    }
                    catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return OperationStartResult.INTERRUPTED;
                    }
                }
            }
            finally {
                if (draining) {
                    if (state.operationGate.maintenanceDrainWaiters > 0) {
                        state.operationGate.maintenanceDrainWaiters--;
                    }
                    state.operationMonitor.notifyAll();
                }
            }
        }
    }

    private OperationStartResult legacyPurgeContentionLocked() {
        if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                || state.operationGate.consumerCleanupPending) {
            return OperationStartResult.INTERRUPTED;
        }
        if (state.isEffectivePersistenceHaltedLocked()) {
            return OperationStartResult.PERSISTENCE_HALTED;
        }
        if (state.databaseReopenRequired) {
            return OperationStartResult.RELOAD_RUNNING;
        }
        if (state.operationGate.maintenanceClaimed) {
            return maintenanceContentionCode(state.operationGate.activeMaintenanceKind);
        }
        if (state.operationGate.activeRollbackOperations > 0 || state.operationGate.pendingRollbackPublications > 0) {
            return OperationStartResult.ROLLBACK_RUNNING;
        }
        return null;
    }

    public void endLegacyPurge(boolean background) {
        boolean finishDeferred;
        synchronized (state.operationMonitor) {
            if (background) {
                state.backgroundPurgeRunning = false;
            }
            else {
                state.commandBusyState.setPurgeRunning(false);
            }
            if (state.operationGate.activeMaintenanceKind == (background ? MaintenanceKind.BACKGROUND_PURGE : MaintenanceKind.PURGE)) {
                state.operationGate.maintenanceClaimed = false;
                state.operationGate.activeMaintenanceKind = null;
            }
            finishDeferred = state.shouldFinishDeferredShutdownLocked();
            state.operationMonitor.notifyAll();
        }
        if (finishDeferred) {
            lifecycle.scheduleDeferredShutdownCleanup();
        }
    }

    public OperationStartResult beginLegacyRollback(String ownerKey, boolean requiresPersistence) {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.operationGate.consumerCleanupPending) {
                return OperationStartResult.INTERRUPTED;
            }
            if (requiresPersistence && state.isEffectivePersistenceHaltedLocked()) {
                return OperationStartResult.PERSISTENCE_HALTED;
            }
            if (state.databaseReopenRequired) {
                return OperationStartResult.RELOAD_RUNNING;
            }
            if (state.operationGate.maintenanceClaimed || state.operationGate.isMaintenanceDrainingLocked()) {
                return maintenanceContentionCode(state.operationGate.activeMaintenanceKind);
            }
            if (ownerKey != null && state.operationGate.activeRollbackOwners.contains(ownerKey)) {
                return OperationStartResult.ROLLBACK_RUNNING;
            }
            state.operationGate.activeRollbackOperations++;
            if (ownerKey != null) {
                state.operationGate.activeRollbackOwners.add(ownerKey);
                state.operationGate.activeRollbackOwnerTokens.put(ownerKey, LEGACY_ROLLBACK_TOKEN);
            }
            state.operationMonitor.notifyAll();
            return OperationStartResult.STARTED;
        }
    }

    public ClaimOutcome claimLegacyRollback(String ownerKey, boolean requiresPersistence) {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.operationGate.consumerCleanupPending) {
                return new ClaimOutcome(null, OperationStartResult.INTERRUPTED);
            }
            if (requiresPersistence && state.isEffectivePersistenceHaltedLocked()) {
                return new ClaimOutcome(null, OperationStartResult.PERSISTENCE_HALTED);
            }
            if (state.databaseReopenRequired) {
                return new ClaimOutcome(null, OperationStartResult.RELOAD_RUNNING);
            }
            if (state.operationGate.maintenanceClaimed || state.operationGate.isMaintenanceDrainingLocked()) {
                return new ClaimOutcome(null, maintenanceContentionCode(state.operationGate.activeMaintenanceKind));
            }
            if (ownerKey != null && state.operationGate.activeRollbackOwners.contains(ownerKey)) {
                return new ClaimOutcome(null, OperationStartResult.ROLLBACK_RUNNING);
            }
            OperationClaim claim = runtime.new OperationClaim(OperationKind.ROLLBACK, null, ownerKey);
            state.operationGate.activeRollbackOperations++;
            if (ownerKey != null) {
                state.operationGate.activeRollbackOwners.add(ownerKey);
                state.operationGate.activeRollbackOwnerTokens.put(ownerKey, claim);
            }
            state.operationMonitor.notifyAll();
            return new ClaimOutcome(claim, OperationStartResult.STARTED);
        }
    }

    public void endLegacyRollback(String ownerKey) {
        releaseRollbackOwner(ownerKey);
    }

    public void markReloadDatabaseCutover() {
        state.reloadDatabaseCutoverStarted = true;
    }

    public boolean isLegacyShutdownSignalDone() {
        synchronized (state.operationMonitor) {
            return state.shutdownSignal.isDone();
        }
    }

    public void clearLegacyShutdownForInitialize() {
        synchronized (state.operationMonitor) {
            state.shuttingDown = false;
            state.persistenceHalted = false;
            state.databaseReloadBlockedForShutdown = false;
            state.databaseReloadPaused = false;
            state.databaseReloadRunning = false;
            state.databaseReopenRequired = false;
            state.retainedDatabaseLockTarget = null;
            state.backgroundPurgeRunning = false;
            state.backgroundPurgePausesPersistence = false;
            state.operationGate.openAdmission();
            state.operationGate.maintenanceClaimed = false;
            state.operationGate.maintenanceDrainWaiters = 0;
            state.operationGate.activeMaintenanceKind = null;
            state.operationGate.activeRollbackOperations = 0;
            state.operationGate.activeRollbackOwners.clear();
            state.operationGate.activeRollbackOwnerTokens.clear();
            state.operationGate.pendingRollbackPublications = 0L;
            state.commandBusyState.setPurgeRunning(false);
            state.shutdownSignal.complete(null);
            state.shutdownSignal = new CompletableFuture<>();
            state.operationMonitor.notifyAll();
        }
    }

    public boolean hasActiveRuntimeContentionForReads() {
        synchronized (state.operationMonitor) {
            return state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReopenRequired;
        }
    }

    public boolean isLegacyReloadBlocked() {
        synchronized (state.operationMonitor) {
            return state.databaseReopenRequired || state.databaseReloadPaused;
        }
    }

    public void requireDatabaseReopen() {
        requireDatabaseReopenWithRetainedActiveLock(null, null, null);
    }

    public void requireDatabaseReopenWithRetainedActiveLock(Path duckdbFile, String tablePrefix, Long lockTime) {
        synchronized (state.operationMonitor) {
            DatabaseType type = state.lastSnapshot != null && state.lastSnapshot.databaseType() != null
                    ? state.lastSnapshot.databaseType()
                    : ConfigHandler.databaseType;
            state.applyDatabaseReopenFenceLocked(RetainedDatabaseLockTarget.capture(type, duckdbFile, tablePrefix, lockTime));
        }
        state.clearRollbackSessionsIfSyncLegacy();
    }

    public void requireDatabaseReopenWithRetainedActiveLock(DatabaseType databaseType, Path duckdbFile, String tablePrefix, Long lockTime) {
        synchronized (state.operationMonitor) {
            state.applyDatabaseReopenFenceLocked(RetainedDatabaseLockTarget.capture(databaseType, duckdbFile, tablePrefix, lockTime));
        }
        state.clearRollbackSessionsIfSyncLegacy();
    }

    public void captureRetainedLockTarget(DatabaseType databaseType, Path duckdbFile, String tablePrefix, Long lockTime) {
        synchronized (state.operationMonitor) {
            RetainedDatabaseLockTarget captured = RetainedDatabaseLockTarget.capture(databaseType, duckdbFile, tablePrefix, lockTime);
            if (captured != null) {
                state.retainedDatabaseLockTarget = captured;
            }
        }
    }

    public void fenceDatabase(Throwable failure) {
        synchronized (state.operationMonitor) {
            state.applyDatabaseReopenFenceLocked(null);
        }
        state.clearRollbackSessionsIfSyncLegacy();
    }

    public boolean isDatabaseReopenRequired() {
        return state.databaseReopenRequired;
    }

    public long databaseFenceGeneration() {
        return state.databaseFenceGeneration;
    }

    public RetainedDatabaseLockTarget retainedDatabaseLockTarget() {
        synchronized (state.operationMonitor) {
            return state.retainedDatabaseLockTarget;
        }
    }

    public int activeDatabaseReads() {
        synchronized (state.operationMonitor) {
            return state.operationGate.activeDatabaseReads;
        }
    }

    public int activeRollbackOperations() {
        synchronized (state.operationMonitor) {
            return state.operationGate.activeRollbackOperations;
        }
    }

    public long pendingRollbackPublications() {
        synchronized (state.operationMonitor) {
            return state.operationGate.pendingRollbackPublications;
        }
    }

    public boolean isMaintenanceOperationActive() {
        synchronized (state.operationMonitor) {
            return state.operationGate.maintenanceClaimed;
        }
    }

    public boolean hasActiveDatabaseOperation() {
        synchronized (state.operationMonitor) {
            return state.operationGate.hasActiveDatabaseOperation();
        }
    }

    public boolean hasPendingPersistenceWork() {
        return Consumer.hasPendingConsumerData();
    }

    public boolean isEffectivePersistenceHaltedLocked() {
        return state.isEffectivePersistenceHaltedLocked();
    }

    public OperationGate operationGate() {
        return state.operationGate;
    }
}
