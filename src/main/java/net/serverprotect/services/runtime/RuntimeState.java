package net.serverprotect.services.runtime;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Logger;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.services.ServerProtectRuntime;

/**
 * Shared mutable state for a {@link ServerProtectRuntime} instance and its
 * runtime coordinators. Access outside {@code operationMonitor} is limited to
 * the volatile fields and to state object references that are published once.
 */
public final class RuntimeState {

    public static final long DEFAULT_SHUTDOWN_WAIT_MILLIS = 30_000L;
    public static final long DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS = 60_000L;
    public static final long DEFAULT_PURGE_READ_DRAIN_TIMEOUT_MILLIS = 5_000L;

    public final ServerProtect plugin;
    public final Logger logger;
    public final boolean syncLegacyGlobals;
    public final boolean fallbackRuntime;

    public final Object operationMonitor = new Object();
    public final ReentrantLock reloadExecutionLock = new ReentrantLock();
    public final AtomicBoolean reloadInProgress = new AtomicBoolean(false);

    public final ServerProtectRuntime.OperationGate operationGate;
    public final ServerProtectRuntime.CommandBusyState commandBusyState = new ServerProtectRuntime.CommandBusyState();
    public final ServerProtectRuntime.RuntimeFlags runtimeFlags = new ServerProtectRuntime.RuntimeFlags();
    public final ServerProtectRuntime.ShutdownCleanupState shutdownCleanupState = new ServerProtectRuntime.ShutdownCleanupState();

    public boolean enabled;
    public boolean everActivated;
    public volatile boolean shuttingDown = true;
    public boolean persistenceHalted;
    public volatile boolean databaseReopenRequired;
    public volatile long databaseFenceGeneration;
    public ServerProtectRuntime.RetainedDatabaseLockTarget retainedDatabaseLockTarget;
    public boolean databaseReloadPaused;
    public volatile boolean databaseReloadRunning;
    public volatile boolean reloadDatabaseCutoverStarted;
    public boolean databaseReloadBlockedForShutdown;
    public boolean backgroundPurgeRunning;
    public boolean backgroundPurgePausesPersistence;
    public boolean operationPaused;
    public boolean maintenancePaused;
    public boolean manualPause;
    public boolean legacyShutdownExecuted;
    public ServerProtectRuntime.OperationClaim activeMaintenanceOperation;
    public CompletableFuture<Void> shutdownSignal = new CompletableFuture<>();
    public Thread deferredCleanupThread;

    public volatile Object databaseHandle;
    public volatile ConfigHandler.ReloadSnapshot lastSnapshot;
    public volatile ServerProtectRuntime.ReloadBackend reloadBackend;
    public volatile Runnable shutdownCleanupAction;

    public RuntimeState(ServerProtectRuntime runtime, ServerProtect plugin, Logger logger,
            boolean syncLegacyGlobals, boolean fallbackRuntime) {
        this.plugin = plugin;
        this.logger = logger;
        this.syncLegacyGlobals = syncLegacyGlobals;
        this.fallbackRuntime = fallbackRuntime;
        this.operationGate = runtime.new OperationGate();
    }

    public boolean isEffectivePersistenceHaltedLocked() {
        return persistenceHalted || (syncLegacyGlobals && Consumer.isLegacyPersistenceHalted());
    }

    public boolean isEffectiveDatabaseReloadPausedLocked() {
        return databaseReloadPaused || (syncLegacyGlobals && Consumer.isLegacyDatabaseReloadPaused());
    }

    public boolean isEffectiveDatabaseReloadRunningLocked() {
        return databaseReloadRunning || (syncLegacyGlobals && Consumer.isLegacyDatabaseReloadRunning());
    }

    public boolean isEffectivePurgeRunningLocked() {
        return commandBusyState.isPurgeRunning() || (syncLegacyGlobals && ConfigHandler.purgeRunning);
    }

    public boolean isEffectiveBackgroundPurgeRunningLocked() {
        return backgroundPurgeRunning || (syncLegacyGlobals && Consumer.isLegacyBackgroundPurgeRunning());
    }

    public boolean shutdownCleanupBlockedLocked() {
        return operationGate.hasActiveDatabaseOperation() || reloadExecutionLock.isLocked();
    }

    public boolean shouldFinishDeferredShutdownLocked() {
        return shutdownCleanupState.isDeferred() && !shutdownCleanupBlockedLocked();
    }

    public void applyDatabaseReopenFenceLocked(ServerProtectRuntime.RetainedDatabaseLockTarget retainedTarget) {
        databaseFenceGeneration++;
        databaseReopenRequired = true;
        databaseReloadPaused = true;
        runtimeFlags.setDatabaseReachable(false);
        if (retainedTarget != null) {
            retainedDatabaseLockTarget = retainedTarget;
        }
        if (syncLegacyGlobals) {
            ConfigHandler.databaseReachable = false;
        }
        operationMonitor.notifyAll();
    }

    public void clearRollbackSessionsIfSyncLegacy() {
        if (syncLegacyGlobals) {
            ConfigHandler.clearRollbackSessions();
        }
    }
}
