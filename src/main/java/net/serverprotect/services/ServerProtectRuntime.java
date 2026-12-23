package net.serverprotect.services;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;

import org.bukkit.command.CommandSender;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer.OperationStartResult;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.language.Phrase;
import net.serverprotect.services.runtime.LifecycleCoordinator;
import net.serverprotect.services.runtime.OperationCoordinator;
import net.serverprotect.services.runtime.ReadConnectionLeases;
import net.serverprotect.services.runtime.RecoveryScope;
import net.serverprotect.services.runtime.ReloadCoordinator;
import net.serverprotect.services.runtime.RuntimeState;

/**
 * Instance-scoped runtime coordinating lifecycle, read leases, operation claims,
 * database reopen fencing, reload orchestration, and bounded shutdown cleanup.
 *
 * <p>The facade keeps the public runtime API and nested value/claim types while
 * delegating lifecycle, operation-claim and reload implementation to the
 * coordinator classes in {@code net.serverprotect.services.runtime}.</p>
 */
public final class ServerProtectRuntime {

    public static final long DEFAULT_SHUTDOWN_WAIT_MILLIS = RuntimeState.DEFAULT_SHUTDOWN_WAIT_MILLIS;
    public static final long DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS = RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS;

    private static final Logger FALLBACK_LOGGER = Logger.getLogger(ServerProtectRuntime.class.getName());
    private static final ServerProtectRuntime FALLBACK_RUNTIME = new ServerProtectRuntime(null, FALLBACK_LOGGER, true, true);
    private static volatile ServerProtectRuntime activeRuntime;

    private final RuntimeState state;
    private final LifecycleCoordinator lifecycle;
    private final OperationCoordinator operations;
    private final ReloadCoordinator reloads;

    public ServerProtectRuntime() {
        this(null, FALLBACK_LOGGER, false, false);
    }

    public ServerProtectRuntime(ServerProtect plugin) {
        this(plugin, plugin != null ? safeLogger(plugin) : FALLBACK_LOGGER, false, false);
    }

    public static ServerProtectRuntime forPlugin(ServerProtect plugin) {
        return new ServerProtectRuntime(plugin, plugin != null ? safeLogger(plugin) : FALLBACK_LOGGER, true, false);
    }

    ServerProtectRuntime(Logger logger) {
        this(null, logger != null ? logger : FALLBACK_LOGGER, false, false);
    }

    private ServerProtectRuntime(ServerProtect plugin, Logger logger, boolean syncLegacyGlobals, boolean fallbackRuntime) {
        this.state = new RuntimeState(this, plugin, logger != null ? logger : FALLBACK_LOGGER, syncLegacyGlobals, fallbackRuntime);
        this.lifecycle = new LifecycleCoordinator(this, state);
        this.operations = new OperationCoordinator(this, state, lifecycle);
        this.reloads = new ReloadCoordinator(this, state, operations);
        if (fallbackRuntime) {
            this.state.enabled = true;
            this.state.shuttingDown = false;
            this.state.operationGate.openAdmission();
        }
    }

    private static Logger safeLogger(ServerProtect plugin) {
        try {
            Logger pluginLogger = plugin.getLogger();
            return pluginLogger != null ? pluginLogger : FALLBACK_LOGGER;
        }
        catch (RuntimeException e) {
            return FALLBACK_LOGGER;
        }
    }

    public static ServerProtectRuntime active() {
        ServerProtect instance = ServerProtect.getInstance();
        if (instance != null) {
            ServerProtectRuntime pluginRuntime = instance.getRuntime();
            if (pluginRuntime != null) {
                return pluginRuntime;
            }
        }
        ServerProtectRuntime bound = activeRuntime;
        return bound != null ? bound : FALLBACK_RUNTIME;
    }

    public static ServerProtectRuntime fallback() {
        return FALLBACK_RUNTIME;
    }

    public static boolean hasBoundActiveRuntime() {
        if (activeRuntime != null) {
            return true;
        }
        ServerProtect instance = ServerProtect.getInstance();
        return instance != null && instance.getRuntime() != null;
    }

    public static void bindActive(ServerProtectRuntime runtime) {
        activeRuntime = runtime;
    }

    public static void unbindActive(ServerProtectRuntime runtime) {
        if (runtime == null || activeRuntime == runtime) {
            activeRuntime = null;
        }
    }

    public static void resetFallbackForTests() {
        FALLBACK_RUNTIME.resetForTests();
    }

    public static boolean isReadGated() {
        return hasBoundActiveRuntime();
    }

    public static DatabaseReadLease tryAcquireActiveReadLease() {
        if (!hasBoundActiveRuntime()) {
            return null;
        }
        return active().tryAcquireDatabaseRead();
    }

    public static boolean canAcquireActiveUnscopedRead() {
        return !isReadGated() || active().canAcquireUnscopedRead();
    }

    public static Connection wrapReadConnection(Connection connection, DatabaseReadLease lease) {
        return ReadConnectionLeases.wrapReadConnection(connection, lease);
    }

    public static Connection acquirePostOpenReadConnection(Connection connection) throws SQLException {
        return ReadConnectionLeases.acquirePostOpenReadConnection(connection);
    }

    public static boolean checkCommandReadiness(CommandSender sender, boolean requiresServer) {
        return ReadConnectionLeases.checkCommandReadiness(sender, requiresServer);
    }

    public OperationGate operationGate() {
        return state.operationGate;
    }

    public CommandBusyState commandBusyState() {
        return state.commandBusyState;
    }

    public RuntimeFlags runtimeFlags() {
        return state.runtimeFlags;
    }

    public void setReloadBackend(ReloadBackend reloadBackend) {
        this.state.reloadBackend = reloadBackend;
    }

    public void setShutdownCleanupAction(Runnable shutdownCleanupAction) {
        this.state.shutdownCleanupAction = shutdownCleanupAction;
    }

    public void setDatabaseHandle(Object databaseHandle) {
        this.state.databaseHandle = databaseHandle;
    }

    public Object databaseHandle() {
        return state.databaseHandle;
    }

    public boolean hasOpenDatabase() {
        return lifecycle.hasOpenDatabase();
    }

    public boolean enable(BooleanSupplier initializer) {
        return lifecycle.enable(initializer);
    }

    public boolean beginEnable() {
        return lifecycle.beginEnable();
    }

    public void setInitialSnapshot(ConfigHandler.ReloadSnapshot snapshot) {
        lifecycle.setInitialSnapshot(snapshot);
    }

    public void markEnabled() {
        lifecycle.markEnabled();
    }

    public void markEnableFailed() {
        lifecycle.markEnableFailed();
    }

    public void resetForTests() {
        lifecycle.resetForTests();
    }

    public boolean isEnabled() {
        return lifecycle.isEnabled();
    }

    public boolean isShuttingDown() {
        return lifecycle.isShuttingDown();
    }

    public boolean isReady() {
        return lifecycle.isReady();
    }

    public boolean isReadyForCommand() {
        return lifecycle.isReadyForCommand();
    }

    public boolean isServerReady() {
        return lifecycle.isServerReady();
    }

    public boolean wasEverActivated() {
        return lifecycle.wasEverActivated();
    }

    public void closeAdmission() {
        lifecycle.closeAdmission();
    }

    public void openAdmission() {
        lifecycle.openAdmission();
    }

    public boolean isAdmissionClosed() {
        return lifecycle.isAdmissionClosed();
    }

    public void beginShutdown() {
        lifecycle.beginShutdown();
    }

    public boolean disable() {
        return lifecycle.disable();
    }

    public boolean disable(long maintenanceWaitMillis, boolean logDisableSuccess) {
        return lifecycle.disable(maintenanceWaitMillis, logDisableSuccess);
    }

    public void completeLegacyShutdownCleanup() {
        lifecycle.completeLegacyShutdownCleanup();
    }

    boolean completeShutdownResourceCleanup(boolean logDisableSuccess) {
        return lifecycle.completeShutdownResourceCleanup(logDisableSuccess);
    }

    public static void runDeferredCleanup(Runnable cleanup) {
        LifecycleCoordinator.runDeferredCleanup(cleanup);
    }

    public Thread deferredCleanupThread() {
        return lifecycle.deferredCleanupThread();
    }

    public ShutdownCleanupState.CleanupState cleanupState() {
        return lifecycle.cleanupState();
    }

    public CompletableFuture<Void> shutdownSignal() {
        return lifecycle.shutdownSignal();
    }

    public DatabaseReadLease tryAcquireDatabaseRead() {
        return operations.tryAcquireDatabaseRead();
    }

    private DatabaseReadLease tryAcquireDatabaseRead(OperationClaim operationClaim) {
        return operations.tryAcquireDatabaseRead(operationClaim);
    }

    public boolean canAcquireUnscopedRead() {
        return operations.canAcquireUnscopedRead();
    }

    public boolean canAllocateInMemoryIdentifier() {
        return operations.canAllocateInMemoryIdentifier();
    }

    public ClaimOutcome tryBeginRollbackOperation() {
        return operations.tryBeginRollbackOperation();
    }

    public ClaimOutcome tryBeginRollbackOperation(String ownerKey, boolean requiresPersistence) {
        return operations.tryBeginRollbackOperation(ownerKey, requiresPersistence);
    }

    public ClaimOutcome tryBeginMaintenanceOperation(MaintenanceKind kind, boolean allowActiveRollbacks) {
        return operations.tryBeginMaintenanceOperation(kind, allowActiveRollbacks);
    }

    public ClaimOutcome awaitBeginMaintenanceOperation(MaintenanceKind kind, long timeoutMillis, boolean allowActiveRollbacks) {
        return operations.awaitBeginMaintenanceOperation(kind, timeoutMillis, allowActiveRollbacks);
    }

    public void releaseRollbackOwner(String ownerKey) {
        operations.releaseRollbackOwner(ownerKey);
    }

    public void registerRollbackPublications(int count) {
        operations.registerRollbackPublications(count);
    }

    public void completeRollbackPublications(int count) {
        operations.completeRollbackPublications(count);
    }

    public boolean trySetManualPause(boolean paused) {
        return operations.trySetManualPause(paused);
    }

    public ConsumerPauseResult setConsumerPausedFromCommand(boolean paused) {
        return operations.setConsumerPausedFromCommand(paused);
    }

    public void haltPersistence() {
        lifecycle.haltPersistence();
    }

    public boolean isPersistenceHalted() {
        return lifecycle.isPersistenceHalted();
    }

    public OperationStartResult beginLegacyReload(boolean allowActiveRollbacks) {
        return operations.beginLegacyReload(allowActiveRollbacks);
    }

    public void endLegacyReload(boolean resumePersistence) {
        operations.endLegacyReload(resumePersistence);
    }

    public OperationStartResult beginLegacyPurge(boolean background) {
        return operations.beginLegacyPurge(background);
    }

    public OperationStartResult beginLegacyPurge(boolean background, long readDrainTimeoutMillis) {
        return operations.beginLegacyPurge(background, readDrainTimeoutMillis);
    }

    public boolean isLegacyPurgeBlockedOnlyByReads() {
        return operations.isLegacyPurgeBlockedOnlyByReads();
    }

    public OperationStartResult awaitPurgeReadDrain(long timeoutMillis) {
        return operations.awaitPurgeReadDrain(timeoutMillis);
    }

    public void endLegacyPurge(boolean background) {
        operations.endLegacyPurge(background);
    }

    public OperationStartResult beginLegacyRollback(String ownerKey, boolean requiresPersistence) {
        return operations.beginLegacyRollback(ownerKey, requiresPersistence);
    }

    public ClaimOutcome claimLegacyRollback(String ownerKey, boolean requiresPersistence) {
        return operations.claimLegacyRollback(ownerKey, requiresPersistence);
    }

    public void endLegacyRollback(String ownerKey) {
        operations.endLegacyRollback(ownerKey);
    }

    public void markReloadDatabaseCutover() {
        operations.markReloadDatabaseCutover();
    }

    public static boolean isAutomaticRecoveryInitializationActive() {
        return RecoveryScope.isActive();
    }

    public static ConfigHandler.ReloadSnapshot automaticRecoverySnapshot() {
        return RecoveryScope.snapshot();
    }

    public boolean isLegacyShutdownSignalDone() {
        return operations.isLegacyShutdownSignalDone();
    }

    public void clearLegacyShutdownForInitialize() {
        operations.clearLegacyShutdownForInitialize();
    }

    public boolean hasActiveRuntimeContentionForReads() {
        return operations.hasActiveRuntimeContentionForReads();
    }

    public boolean isLegacyReloadBlocked() {
        return operations.isLegacyReloadBlocked();
    }

    public void requireDatabaseReopen() {
        operations.requireDatabaseReopen();
    }

    public void requireDatabaseReopenWithRetainedActiveLock(Path duckdbFile, String tablePrefix, Long lockTime) {
        operations.requireDatabaseReopenWithRetainedActiveLock(duckdbFile, tablePrefix, lockTime);
    }

    public void requireDatabaseReopenWithRetainedActiveLock(DatabaseType databaseType, Path duckdbFile, String tablePrefix, Long lockTime) {
        operations.requireDatabaseReopenWithRetainedActiveLock(databaseType, duckdbFile, tablePrefix, lockTime);
    }

    public void captureRetainedLockTarget(DatabaseType databaseType, Path duckdbFile, String tablePrefix, Long lockTime) {
        operations.captureRetainedLockTarget(databaseType, duckdbFile, tablePrefix, lockTime);
    }

    public void fenceDatabase(Throwable failure) {
        operations.fenceDatabase(failure);
    }

    public boolean isDatabaseReopenRequired() {
        return operations.isDatabaseReopenRequired();
    }

    public long databaseFenceGeneration() {
        return operations.databaseFenceGeneration();
    }

    public RetainedDatabaseLockTarget retainedDatabaseLockTarget() {
        return operations.retainedDatabaseLockTarget();
    }

    public static boolean canReleaseDatabaseFence(boolean reopenRequired, long expectedGeneration, long currentGeneration) {
        return reopenRequired && expectedGeneration == currentGeneration;
    }

    public int activeDatabaseReads() {
        return operations.activeDatabaseReads();
    }

    public int activeRollbackOperations() {
        return operations.activeRollbackOperations();
    }

    public long pendingRollbackPublications() {
        return operations.pendingRollbackPublications();
    }

    public boolean isMaintenanceOperationActive() {
        return operations.isMaintenanceOperationActive();
    }

    public boolean hasActiveDatabaseOperation() {
        return operations.hasActiveDatabaseOperation();
    }

    public boolean hasPendingPersistenceWork() {
        return operations.hasPendingPersistenceWork();
    }

    public boolean isDatabaseReloadRunning() {
        return reloads.isDatabaseReloadRunning();
    }

    public CompletableFuture<ReloadOutcome> reloadAsync() {
        return reloads.reloadAsync();
    }

    public CompletableFuture<RecoveryReloadResult> reloadAfterDatabaseFailureAsync() {
        return reloads.reloadAfterDatabaseFailureAsync();
    }

    public ReloadOutcome reloadSync(boolean automaticRecovery, boolean allowAlreadyPaused) {
        return reloads.reloadSync(automaticRecovery, allowAlreadyPaused);
    }

    public boolean performLegacyReload(CommandSender sender) throws InterruptedException {
        return reloads.performLegacyReload(sender);
    }

    public boolean performLegacyReload(CommandSender sender, Runnable beforeCompletionOutput) throws InterruptedException {
        return reloads.performLegacyReload(sender, beforeCompletionOutput);
    }

    public static Phrase mapStartResultPhrase(OperationStartResult startResult) {
        return ReloadCoordinator.mapStartResultPhrase(startResult);
    }

    public static boolean sameDatabaseTarget(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        return ReloadCoordinator.sameDatabaseTarget(previous, next);
    }

    public static boolean sameDatabaseConnectionSettings(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        return ReloadCoordinator.sameDatabaseConnectionSettings(previous, next);
    }

    public static boolean requiresDatabaseRestart(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        return ReloadCoordinator.requiresDatabaseRestart(previous, next);
    }

    public static boolean requiresConsumerTimingRefresh(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        return ReloadCoordinator.requiresConsumerTimingRefresh(previous, next);
    }

    public enum OperationKind {
        ROLLBACK,
        MAINTENANCE
    }

    public enum MaintenanceKind {
        RELOAD,
        RECOVERY,
        PURGE,
        BACKGROUND_PURGE,
        MIGRATION,
        CONVERTER
    }

    public enum ReloadResult {
        SUCCESS,
        BUSY,
        FAILED
    }

    public enum RecoveryReloadResult {
        SUCCESS,
        FAILED,
        BUSY
    }

    public enum ConsumerPauseResult {
        CHANGED,
        UNCHANGED,
        BUSY,
        UNAVAILABLE
    }

    public final class OperationGate {

        public volatile boolean admissionClosed = true;
        public boolean maintenanceClaimed;
        public int maintenanceDrainWaiters;
        public MaintenanceKind activeMaintenanceKind;
        public int activeDatabaseReads;
        public int activeRollbackOperations;
        public final Set<String> activeRollbackOwners = new HashSet<>();
        public final Map<String, Object> activeRollbackOwnerTokens = new HashMap<>();
        public long pendingRollbackPublications;
        public boolean consumerCleanupPending;

        public OperationGate() {
        }

        public void openAdmission() {
            synchronized (state.operationMonitor) {
                admissionClosed = false;
                state.operationMonitor.notifyAll();
            }
        }

        public void closeAdmission() {
            synchronized (state.operationMonitor) {
                admissionClosed = true;
                state.operationMonitor.notifyAll();
            }
        }

        public boolean isAdmissionClosed() {
            return admissionClosed;
        }

        public boolean isMaintenanceClaimed() {
            synchronized (state.operationMonitor) {
                return maintenanceClaimed;
            }
        }

        public boolean isMaintenanceDraining() {
            synchronized (state.operationMonitor) {
                return isMaintenanceDrainingLocked();
            }
        }

        public boolean isMaintenanceDrainingLocked() {
            return maintenanceDrainWaiters > 0;
        }

        public boolean hasActiveDatabaseOperation() {
            synchronized (state.operationMonitor) {
                return activeDatabaseReads > 0 || activeRollbackOperations > 0
                        || pendingRollbackPublications > 0 || maintenanceClaimed || consumerCleanupPending;
            }
        }

        public void reset(boolean closed) {
            admissionClosed = closed;
            maintenanceClaimed = false;
            maintenanceDrainWaiters = 0;
            activeMaintenanceKind = null;
            activeDatabaseReads = 0;
            activeRollbackOperations = 0;
            activeRollbackOwners.clear();
            activeRollbackOwnerTokens.clear();
            pendingRollbackPublications = 0L;
            consumerCleanupPending = false;
        }
    }

    public static final class CommandBusyState {

        private volatile boolean converterRunning;
        private volatile boolean purgeRunning;
        private volatile boolean migrationRunning;

        public boolean isConverterRunning() {
            return converterRunning;
        }

        public void setConverterRunning(boolean converterRunning) {
            this.converterRunning = converterRunning;
        }

        public boolean isPurgeRunning() {
            return purgeRunning;
        }

        public void setPurgeRunning(boolean purgeRunning) {
            this.purgeRunning = purgeRunning;
        }

        public boolean isMigrationRunning() {
            return migrationRunning;
        }

        public void setMigrationRunning(boolean migrationRunning) {
            this.migrationRunning = migrationRunning;
        }

        public void reset() {
            converterRunning = false;
            purgeRunning = false;
            migrationRunning = false;
        }
    }

    public static final class RuntimeFlags {

        private volatile boolean serverRunning;
        private volatile boolean databaseReachable = true;
        private volatile boolean shutdownDrainRunning;

        public boolean isServerRunning() {
            return serverRunning;
        }

        public void setServerRunning(boolean serverRunning) {
            this.serverRunning = serverRunning;
        }

        public boolean isDatabaseReachable() {
            return databaseReachable;
        }

        public void setDatabaseReachable(boolean databaseReachable) {
            this.databaseReachable = databaseReachable;
        }

        public boolean isShutdownDrainRunning() {
            return shutdownDrainRunning;
        }

        public void setShutdownDrainRunning(boolean shutdownDrainRunning) {
            this.shutdownDrainRunning = shutdownDrainRunning;
        }

        public void reset() {
            serverRunning = false;
            databaseReachable = true;
            shutdownDrainRunning = false;
        }
    }

    public final class OperationClaim implements AutoCloseable {

        public final OperationKind kind;
        private final MaintenanceKind maintenanceKind;
        private final String ownerKey;
        private final AtomicBoolean active = new AtomicBoolean(true);
        private final MaintenanceCancellation cancellation;

        public OperationClaim(OperationKind kind, MaintenanceKind maintenanceKind, String ownerKey) {
            this.kind = kind;
            this.maintenanceKind = maintenanceKind;
            this.ownerKey = ownerKey;
            this.cancellation = kind == OperationKind.MAINTENANCE ? new MaintenanceCancellation() : null;
        }

        public boolean isActive() {
            return active.get();
        }

        public boolean isActiveRollbackClaim() {
            return kind == OperationKind.ROLLBACK && active.get();
        }

        public MaintenanceKind maintenanceKind() {
            return maintenanceKind;
        }

        public boolean isCancellationRequested() {
            return cancellation != null && cancellation.isRequested();
        }

        public void requireContinuing() {
            if (cancellation != null && (cancellation.isRequested() || state.shuttingDown)) {
                throw new CancellationException("Database maintenance cancelled by shutdown");
            }
        }

        public DatabaseReadLease tryAcquireDatabaseRead() {
            return ServerProtectRuntime.this.tryAcquireDatabaseRead(this);
        }

        public <T> T execute(Callable<T> operation) throws Exception {
            if (kind != OperationKind.MAINTENANCE) {
                throw new IllegalStateException("Only maintenance claims can execute maintenance work");
            }
            try {
                return Objects.requireNonNull(cancellation).execute(() -> {
                    requireContinuing();
                    return operation.call();
                });
            }
            finally {
                close();
            }
        }

        public void requestCancellation() {
            if (cancellation != null) {
                cancellation.request();
            }
        }

        @Override
        public void close() {
            if (!active.compareAndSet(true, false)) {
                return;
            }
            boolean finishDeferredShutdown;
            synchronized (state.operationMonitor) {
                if (kind == OperationKind.ROLLBACK) {
                    boolean ownsOperation = ownerKey == null || state.operationGate.activeRollbackOwnerTokens.get(ownerKey) == this;
                    if (ownsOperation && state.operationGate.activeRollbackOperations > 0) {
                        state.operationGate.activeRollbackOperations--;
                    }
                    if (ownerKey != null && ownsOperation) {
                        state.operationGate.activeRollbackOwnerTokens.remove(ownerKey);
                        state.operationGate.activeRollbackOwners.remove(ownerKey);
                        if (state.syncLegacyGlobals) {
                            ConfigHandler.activeRollbacks.remove(ownerKey);
                        }
                    }
                }
                else {
                    state.operationGate.maintenanceClaimed = false;
                    state.operationGate.activeMaintenanceKind = null;
                    if (state.activeMaintenanceOperation == this) {
                        state.activeMaintenanceOperation = null;
                    }
                    if (maintenanceKind == MaintenanceKind.RELOAD || maintenanceKind == MaintenanceKind.RECOVERY) {
                        state.databaseReloadRunning = false;
                        if (!state.databaseReopenRequired) {
                            state.databaseReloadPaused = false;
                        }
                    }
                    else if (maintenanceKind == MaintenanceKind.PURGE) {
                        state.commandBusyState.setPurgeRunning(false);
                        if (state.syncLegacyGlobals) {
                            ConfigHandler.purgeRunning = false;
                        }
                    }
                    else if (maintenanceKind == MaintenanceKind.BACKGROUND_PURGE) {
                        state.backgroundPurgeRunning = false;
                    }
                    else if (maintenanceKind == MaintenanceKind.MIGRATION) {
                        state.commandBusyState.setMigrationRunning(false);
                        if (state.syncLegacyGlobals) {
                            ConfigHandler.migrationRunning = false;
                        }
                    }
                    else if (maintenanceKind == MaintenanceKind.CONVERTER) {
                        state.commandBusyState.setConverterRunning(false);
                        if (state.syncLegacyGlobals) {
                            ConfigHandler.converterRunning = false;
                        }
                    }
                }
                finishDeferredShutdown = state.shouldFinishDeferredShutdownLocked();
                state.operationMonitor.notifyAll();
            }
            if (finishDeferredShutdown) {
                lifecycle.scheduleDeferredShutdownCleanup();
            }
        }
    }

    public final class DatabaseReadLease implements AutoCloseable {

        private final Object databaseHandle;
        private final ConfigHandler.ReloadSnapshot configSnapshot;
        private final AtomicBoolean active = new AtomicBoolean(true);

        public DatabaseReadLease(Object databaseHandle, ConfigHandler.ReloadSnapshot configSnapshot) {
            this.databaseHandle = databaseHandle;
            this.configSnapshot = configSnapshot;
        }

        public Object databaseHandle() {
            return databaseHandle;
        }

        public ConfigHandler.ReloadSnapshot configSnapshot() {
            return configSnapshot;
        }

        public boolean isActive() {
            return active.get();
        }

        @Override
        public void close() {
            if (!active.compareAndSet(true, false)) {
                return;
            }
            boolean finishDeferredShutdown;
            synchronized (state.operationMonitor) {
                if (state.operationGate.activeDatabaseReads > 0) {
                    state.operationGate.activeDatabaseReads--;
                }
                finishDeferredShutdown = state.shouldFinishDeferredShutdownLocked();
                state.operationMonitor.notifyAll();
            }
            if (finishDeferredShutdown) {
                lifecycle.scheduleDeferredShutdownCleanup();
            }
        }
    }

    public static final class ClaimOutcome {

        private final OperationClaim claim;
        private final OperationStartResult result;

        public ClaimOutcome(OperationClaim claim, OperationStartResult result) {
            this.claim = claim;
            this.result = Objects.requireNonNull(result, "result");
        }

        public boolean isStarted() {
            return result == OperationStartResult.STARTED && claim != null;
        }

        public OperationClaim claim() {
            return claim;
        }

        public OperationStartResult result() {
            return result;
        }
    }

    public static final class ReloadOutcome {

        private final ReloadResult result;
        private final List<String> notes;
        private final Phrase failurePhrase;
        private final Throwable failure;

        private ReloadOutcome(ReloadResult result, List<String> notes, Phrase failurePhrase, Throwable failure) {
            this.result = Objects.requireNonNull(result, "result");
            this.notes = notes == null ? Collections.emptyList() : Collections.unmodifiableList(notes);
            this.failurePhrase = failurePhrase;
            this.failure = failure;
        }

        public static ReloadOutcome success(List<String> notes) {
            return new ReloadOutcome(ReloadResult.SUCCESS, notes, null, null);
        }

        public static ReloadOutcome busy(Phrase failurePhrase) {
            return new ReloadOutcome(ReloadResult.BUSY, Collections.emptyList(), failurePhrase, null);
        }

        public static ReloadOutcome failure(Phrase failurePhrase, Throwable failure) {
            return new ReloadOutcome(ReloadResult.FAILED, Collections.emptyList(), failurePhrase, failure);
        }

        public ReloadResult result() {
            return result;
        }

        public List<String> notes() {
            return notes;
        }

        public Phrase failurePhrase() {
            return failurePhrase;
        }

        public Throwable failure() {
            return failure;
        }
    }

    public static final class RetainedDatabaseLockTarget {

        private final Path file;
        private final String tablePrefix;
        private final Long lockTime;

        private RetainedDatabaseLockTarget(Path file, String tablePrefix, Long lockTime) {
            this.file = file;
            this.tablePrefix = tablePrefix;
            this.lockTime = lockTime;
        }

        private static Path normalizeTargetPath(Path duckdbFile) {
            if (duckdbFile.isAbsolute() || duckdbFile.toString().isBlank()) {
                return duckdbFile.toAbsolutePath().normalize();
            }
            return ConfigHandler.resolveDatabasePath(duckdbFile.toString());
        }

        public static RetainedDatabaseLockTarget capture(DatabaseType databaseType, Path duckdbFile, String tablePrefix, Long lockTime) {
            if (databaseType == null || !databaseType.isDuckDB() || duckdbFile == null) {
                return null;
            }
            return new RetainedDatabaseLockTarget(normalizeTargetPath(duckdbFile), tablePrefix, lockTime);
        }

        public boolean matches(DatabaseType databaseType, Path duckdbFile, String tablePrefix) {
            if (databaseType == null || !databaseType.isDuckDB() || duckdbFile == null) {
                return false;
            }
            if (!Objects.equals(this.tablePrefix, tablePrefix)) {
                return false;
            }
            return this.file.equals(normalizeTargetPath(duckdbFile));
        }

        public boolean matchesSnapshot(ConfigHandler.ReloadSnapshot snapshot) {
            if (snapshot == null || snapshot.databaseType() == null || !snapshot.databaseType().isDuckDB()) {
                return false;
            }
            Path candidate = normalizeFile(snapshot.duckdbFile());
            if (candidate == null || !Objects.equals(this.tablePrefix, snapshot.tablePrefix())) {
                return false;
            }
            return this.file.equals(candidate);
        }

        public Path file() {
            return file;
        }

        public String tablePrefix() {
            return tablePrefix;
        }

        public Long lockTime() {
            return lockTime;
        }

        private static Path normalizeFile(String filename) {
            if (filename == null || filename.isBlank()) {
                return null;
            }
            return ConfigHandler.resolveDatabasePath(filename);
        }
    }

    public static final class MaintenanceCancellation {

        private volatile boolean requested;
        private Thread worker;

        public boolean isRequested() {
            return requested;
        }

        public synchronized void request() {
            requested = true;
            if (worker != null) {
                worker.interrupt();
            }
        }

        public <T> T execute(Callable<T> operation) throws Exception {
            Objects.requireNonNull(operation, "operation");
            Thread currentThread = Thread.currentThread();
            synchronized (this) {
                if (worker != null) {
                    throw new IllegalStateException("Database maintenance is already running");
                }
                if (requested) {
                    throw new CancellationException("Database maintenance cancelled by shutdown");
                }
                worker = currentThread;
            }
            try {
                return operation.call();
            }
            finally {
                synchronized (this) {
                    worker = null;
                }
            }
        }
    }

    public static final class ShutdownCleanupState {

        private CleanupState state = CleanupState.READY;

        public synchronized boolean prepareForEnable(boolean operationsActive) {
            if (operationsActive || state == CleanupState.PENDING || state == CleanupState.DEFERRED || state == CleanupState.IN_PROGRESS) {
                return false;
            }
            state = CleanupState.READY;
            return true;
        }

        public synchronized void startShutdown() {
            if (state == CleanupState.READY) {
                state = CleanupState.PENDING;
            }
        }

        public synchronized boolean deferForOperations(boolean operationsActive) {
            if (state == CleanupState.IN_PROGRESS || state == CleanupState.COMPLETE) {
                return false;
            }
            if (operationsActive) {
                state = CleanupState.DEFERRED;
                return true;
            }
            if (state == CleanupState.READY) {
                state = CleanupState.PENDING;
            }
            return false;
        }

        public synchronized boolean begin(boolean operationsActive) {
            if (state == CleanupState.COMPLETE || state == CleanupState.IN_PROGRESS) {
                return false;
            }
            if (operationsActive) {
                state = CleanupState.DEFERRED;
                return false;
            }
            if (state != CleanupState.PENDING && state != CleanupState.DEFERRED) {
                return false;
            }
            state = CleanupState.IN_PROGRESS;
            return true;
        }

        public synchronized boolean isDeferred() {
            return state == CleanupState.DEFERRED;
        }

        public synchronized boolean isComplete() {
            return state == CleanupState.COMPLETE;
        }

        public synchronized CleanupState currentState() {
            return state;
        }

        public synchronized void finish() {
            state = CleanupState.COMPLETE;
        }

        public synchronized void resetForTests() {
            state = CleanupState.READY;
        }

        public enum CleanupState {
            READY,
            PENDING,
            DEFERRED,
            IN_PROGRESS,
            COMPLETE
        }
    }

    public interface ReloadBackend {

        ConfigHandler.ReloadSnapshot loadCandidateSnapshot() throws Exception;

        Object bootstrapDatabase(ConfigHandler.ReloadSnapshot snapshot, Long retainedLockTime) throws Exception;

        void validateHealth(Object databaseHandle) throws Exception;

        boolean applyPatches(Object databaseHandle, ConfigHandler.ReloadSnapshot snapshot) throws Exception;

        void afterReloadApplied(ConfigHandler.ReloadSnapshot snapshot);
    }
}
