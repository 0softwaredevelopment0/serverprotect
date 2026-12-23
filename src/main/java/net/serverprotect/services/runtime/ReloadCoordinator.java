package net.serverprotect.services.runtime;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

import org.bukkit.command.CommandSender;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.Consumer.OperationStartResult;
import net.serverprotect.database.Database;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.database.DuckDBRecovery;
import net.serverprotect.language.Phrase;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.services.ServerProtectRuntime.ClaimOutcome;
import net.serverprotect.services.ServerProtectRuntime.MaintenanceKind;
import net.serverprotect.services.ServerProtectRuntime.OperationClaim;
import net.serverprotect.services.ServerProtectRuntime.ReloadBackend;
import net.serverprotect.services.ServerProtectRuntime.ReloadOutcome;
import net.serverprotect.services.ServerProtectRuntime.ReloadResult;
import net.serverprotect.services.UpdateCheckService;
import net.serverprotect.thread.NetworkHandler;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.EntitySpawnTracking;
import net.serverprotect.utility.Util;
import net.serverprotect.utility.VersionUtils;

/**
 * Database reload and automatic recovery orchestration, including legacy
 * config-based and backend-based reopen paths.
 */
public final class ReloadCoordinator {

    private final ServerProtectRuntime runtime;
    private final RuntimeState state;
    private final OperationCoordinator operations;

    public ReloadCoordinator(ServerProtectRuntime runtime, RuntimeState state, OperationCoordinator operations) {
        this.runtime = runtime;
        this.state = state;
        this.operations = operations;
    }

    public boolean isDatabaseReloadRunning() {
        return state.reloadInProgress.get() || state.databaseReloadRunning;
    }

    public CompletableFuture<ReloadOutcome> reloadAsync() {
        if (!state.reloadInProgress.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(ReloadOutcome.busy(Phrase.RELOAD_IN_PROGRESS));
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                return executeReload(false, false, null);
            }
            finally {
                state.reloadInProgress.set(false);
            }
        });
    }

    public CompletableFuture<ServerProtectRuntime.RecoveryReloadResult> reloadAfterDatabaseFailureAsync() {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || !state.enabled || state.operationGate.isAdmissionClosed()
                    || state.databaseReloadBlockedForShutdown) {
                return CompletableFuture.failedFuture(new CancellationException("DuckDB recovery was cancelled during shutdown."));
            }
            if (state.isEffectivePersistenceHaltedLocked()) {
                return CompletableFuture.failedFuture(new CancellationException("Database persistence is halted."));
            }
        }
        if (!state.reloadInProgress.compareAndSet(false, true)) {
            synchronized (state.operationMonitor) {
                if (state.shuttingDown || !state.enabled || state.operationGate.isAdmissionClosed()
                        || state.databaseReloadBlockedForShutdown) {
                    return CompletableFuture.failedFuture(new CancellationException("DuckDB recovery was cancelled during shutdown."));
                }
                if (state.isEffectivePersistenceHaltedLocked()) {
                    return CompletableFuture.failedFuture(new CancellationException("Database persistence is halted."));
                }
            }
            return CompletableFuture.completedFuture(ServerProtectRuntime.RecoveryReloadResult.BUSY);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                ReloadOutcome outcome = executeReload(true, true, null);
                if (outcome.result() == ReloadResult.SUCCESS) {
                    return ServerProtectRuntime.RecoveryReloadResult.SUCCESS;
                }
                if (outcome.result() == ReloadResult.BUSY) {
                    return ServerProtectRuntime.RecoveryReloadResult.BUSY;
                }
                if (outcome.failure() != null) {
                    throw new CompletionException(outcome.failure());
                }
                return ServerProtectRuntime.RecoveryReloadResult.FAILED;
            }
            finally {
                state.reloadInProgress.set(false);
            }
        });
    }

    public ReloadOutcome reloadSync(boolean automaticRecovery, boolean allowAlreadyPaused) {
        if (!state.reloadInProgress.compareAndSet(false, true)) {
            return ReloadOutcome.busy(Phrase.RELOAD_IN_PROGRESS);
        }
        try {
            return executeReload(automaticRecovery, allowAlreadyPaused, null);
        }
        finally {
            state.reloadInProgress.set(false);
        }
    }

    private boolean abortLegacyReloadIfShuttingDown(OperationClaim claim) {
        boolean aborted;
        synchronized (state.operationMonitor) {
            aborted = state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                    || (claim != null && claim.isCancellationRequested());
            if (aborted) {
                state.databaseHandle = null;
                state.retainedDatabaseLockTarget = null;
                state.applyDatabaseReopenFenceLocked(null);
            }
        }
        if (aborted) {
            state.clearRollbackSessionsIfSyncLegacy();
            Database.closeConnection();
        }
        return aborted;
    }

    private boolean shouldResumePersistenceOnPreInitFailure(boolean resumePersistenceAfterCancellation) {
        synchronized (state.operationMonitor) {
            if (state.isEffectivePersistenceHaltedLocked() || state.databaseReopenRequired) {
                return false;
            }
            return resumePersistenceAfterCancellation;
        }
    }

    public boolean performLegacyReload(CommandSender sender) throws InterruptedException {
        return performLegacyReload(sender, null);
    }

    public boolean performLegacyReload(CommandSender sender, Runnable beforeCompletionOutput) throws InterruptedException {
        Util.SenderConnection connection = Util.captureSenderConnection(sender);
        if (state.commandBusyState.isConverterRunning() || state.commandBusyState.isMigrationRunning()
                || (state.syncLegacyGlobals && (ConfigHandler.converterRunning || ConfigHandler.migrationRunning))) {
            sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.UPGRADE_IN_PROGRESS));
            return false;
        }
        final boolean reopenRequiredBeforeStart;
        synchronized (state.operationMonitor) {
            reopenRequiredBeforeStart = state.databaseReopenRequired;
        }
        final boolean resumePersistenceAfterCancellation = !Consumer.isDatabaseReloadPaused() && !reopenRequiredBeforeStart;
        boolean resumePersistence = resumePersistenceAfterCancellation;
        boolean endedReload = false;
        OperationStartResult startResult = Consumer.beginDatabaseReload();
        if (startResult != OperationStartResult.STARTED) {
            Phrase phrase = mapStartResultPhrase(startResult);
            sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(phrase));
            return false;
        }
        long deadline = System.nanoTime() + RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS * 1_000_000L;
        try {
            sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_STARTED));
            if (!awaitDatabaseReadDrain(remainingMillis(deadline))) {
                resumePersistence = shouldResumePersistenceOnPreInitFailure(resumePersistenceAfterCancellation);
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            if (!Consumer.lockDatabaseReload(RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS)) {
                resumePersistence = shouldResumePersistenceOnPreInitFailure(resumePersistenceAfterCancellation);
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            if (!Database.awaitConnectionDrain(remainingMillis(deadline))) {
                resumePersistence = shouldResumePersistenceOnPreInitFailure(resumePersistenceAfterCancellation);
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            resumePersistence = false;
            state.reloadDatabaseCutoverStarted = false;
            ConfigHandler.ReloadSnapshot previousSnapshot = ConfigHandler.captureReloadSnapshot();
            boolean initialized;
            try {
                initialized = ConfigHandler.performInitialization(false);
            }
            catch (CancellationException e) {
                boolean abortFence;
                synchronized (state.operationMonitor) {
                    boolean cutoverOrUnsafe = state.databaseReopenRequired || state.reloadDatabaseCutoverStarted;
                    abortFence = cutoverOrUnsafe
                            && (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                                    || state.databaseReopenRequired);
                    if (abortFence) {
                        state.databaseHandle = null;
                        state.retainedDatabaseLockTarget = null;
                        state.applyDatabaseReopenFenceLocked(null);
                    }
                }
                if (abortFence) {
                    state.clearRollbackSessionsIfSyncLegacy();
                    Database.closeConnection();
                    resumePersistence = false;
                }
                else {
                    resumePersistence = resumePersistenceAfterCancellation;
                }
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            if (!initialized) {
                synchronized (state.operationMonitor) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                }
                state.clearRollbackSessionsIfSyncLegacy();
                Database.closeConnection();
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            if (abortLegacyReloadIfShuttingDown(null)) {
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            ConfigHandler.ReloadSnapshot nextSnapshot = ConfigHandler.captureReloadSnapshot();
            List<String> notes = ConfigHandler.configNotes(previousSnapshot, nextSnapshot);
            boolean abortedForShutdown = false;
            synchronized (state.operationMonitor) {
                if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                    abortedForShutdown = true;
                }
                else {
                    state.lastSnapshot = nextSnapshot;
                    state.databaseReopenRequired = false;
                    state.retainedDatabaseLockTarget = null;
                    state.runtimeFlags.setDatabaseReachable(true);
                    if (state.syncLegacyGlobals) {
                        ConfigHandler.databaseReachable = true;
                    }
                }
            }
            if (abortedForShutdown) {
                state.clearRollbackSessionsIfSyncLegacy();
                Database.closeConnection();
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            if (state.syncLegacyGlobals) {
                ConfigHandler.clearLookupSessions();
                ConfigHandler.clearRollbackSessions();
            }
            EntitySpawnTracking.invalidateDatabaseVerification();
            NetworkHandler.stopThreads(2_000L);
            if (abortLegacyReloadIfShuttingDown(null)) {
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            DuckDBRecovery.reset();
            Consumer.notifyConfigReloaded();
            if (abortLegacyReloadIfShuttingDown(null)) {
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            if (abortLegacyReloadIfShuttingDown(null)) {
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_FAILED));
                return false;
            }
            resumePersistence = true;
            Consumer.endDatabaseReload(true);
            endedReload = true;
            if (beforeCompletionOutput != null) {
                beforeCompletionOutput.run();
            }
            sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_SUCCESS));
            for (String note : notes) {
                sendConnectedMessage(connection, sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + note);
            }
            UpdateCheckService.configure(Config.getGlobal().CHECK_UPDATES, VersionUtils.getPluginVersion());
            NetworkHandler.startThread(new NetworkHandler(false, Config.getGlobal().CHECK_UPDATES));
            return true;
        }
        finally {
            if (!endedReload) {
                Consumer.endDatabaseReload(resumePersistence);
            }
        }
    }

    private static void sendConnectedMessage(Util.SenderConnection connection, CommandSender sender, String message) {
        connection.runIfConnected(() -> Chat.sendMessage(sender, message));
    }

    private ReloadOutcome executeReload(boolean automaticRecovery, boolean allowAlreadyPaused, CommandSender sender) {
        MaintenanceKind kind = automaticRecovery ? MaintenanceKind.RECOVERY : MaintenanceKind.RELOAD;
        ClaimOutcome claimOutcome = operations.awaitBeginMaintenanceOperation(kind, RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS, automaticRecovery);
        if (!claimOutcome.isStarted()) {
            OperationStartResult startResult = claimOutcome.result();
            if (startResult == OperationStartResult.PERSISTENCE_HALTED) {
                return ReloadOutcome.failure(Phrase.DATABASE_PERSISTENCE_HALTED,
                        new CancellationException("Database persistence is halted."));
            }
            if (startResult == OperationStartResult.INTERRUPTED) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED,
                        new CancellationException("Database reload was cancelled during shutdown."));
            }
            return ReloadOutcome.busy(mapStartResultPhrase(startResult));
        }

        try (OperationClaim claim = claimOutcome.claim()) {
            state.reloadExecutionLock.lock();
            try {
                boolean forceReopen;
                long expectedFenceGeneration;
                ConfigHandler.ReloadSnapshot previousSnapshot;
                synchronized (state.operationMonitor) {
                    if (state.shuttingDown || !state.enabled) {
                        return ReloadOutcome.failure(Phrase.CORE_NOT_READY,
                                new CancellationException("Database reload was cancelled because ServerProtect is not enabled."));
                    }
                    forceReopen = state.databaseReopenRequired;
                    expectedFenceGeneration = state.databaseFenceGeneration;
                    previousSnapshot = state.lastSnapshot != null ? state.lastSnapshot : captureCurrentSnapshotSafe();
                }

                ReloadBackend backend = state.reloadBackend;
                if (backend != null) {
                    return executeBackendReload(claim, backend, previousSnapshot, forceReopen, expectedFenceGeneration, automaticRecovery);
                }

                if (forceReopen) {
                    return forceDatabaseReopenWithLegacyConfig(claim, previousSnapshot, expectedFenceGeneration, automaticRecovery);
                }

                return executeLegacyReload(claim, sender);
            }
            finally {
                state.reloadExecutionLock.unlock();
            }
        }
        catch (CancellationException e) {
            return ReloadOutcome.failure(Phrase.RELOAD_FAILED, e);
        }
        catch (Exception e) {
            if (!automaticRecovery) {
                state.logger.log(Level.SEVERE, "Failed to reload ServerProtect.", e);
            }
            return ReloadOutcome.failure(Phrase.RELOAD_FAILED, e);
        }
    }

    private ReloadOutcome executeLegacyReload(OperationClaim claim, CommandSender sender) {
        long deadline = System.nanoTime() + RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS * 1_000_000L;
        boolean reloadLocked = false;
        boolean initAttempted = false;
        try {
            claim.requireContinuing();
            reloadLocked = Consumer.lockDatabaseReload(RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS);
            if (!reloadLocked || !Database.awaitConnectionDrain(remainingMillis(deadline))) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            ConfigHandler.ReloadSnapshot before = ConfigHandler.captureReloadSnapshot();
            state.reloadDatabaseCutoverStarted = false;
            initAttempted = true;
            boolean initialized = ConfigHandler.performInitialization(false);
            if (!initialized) {
                synchronized (state.operationMonitor) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                }
                state.clearRollbackSessionsIfSyncLegacy();
                Database.closeConnection();
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            ConfigHandler.ReloadSnapshot after = ConfigHandler.captureReloadSnapshot();
            List<String> notes = ConfigHandler.configNotes(before, after);
            boolean abortedForShutdown = false;
            synchronized (state.operationMonitor) {
                if (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                        || state.databaseReopenRequired || claim.isCancellationRequested()) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                    abortedForShutdown = true;
                }
                else {
                    state.lastSnapshot = after;
                    state.runtimeFlags.setDatabaseReachable(true);
                    state.databaseReloadPaused = false;
                    if (state.syncLegacyGlobals) {
                        ConfigHandler.databaseReachable = true;
                    }
                }
            }
            if (abortedForShutdown) {
                state.clearRollbackSessionsIfSyncLegacy();
                Database.closeConnection();
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (state.syncLegacyGlobals) {
                ConfigHandler.clearLookupSessions();
                ConfigHandler.clearRollbackSessions();
            }
            EntitySpawnTracking.invalidateDatabaseVerification();
            NetworkHandler.stopThreads(2_000L);
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            DuckDBRecovery.reset();
            Consumer.notifyConfigReloaded();
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (sender != null) {
                Chat.sendMessage(sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.RELOAD_SUCCESS));
                for (String note : notes) {
                    Chat.sendMessage(sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + note);
                }
            }
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (state.syncLegacyGlobals) {
                Consumer.clearDatabaseReloadPause();
            }
            UpdateCheckService.configure(Config.getGlobal().CHECK_UPDATES, VersionUtils.getPluginVersion());
            NetworkHandler.startThread(new NetworkHandler(false, Config.getGlobal().CHECK_UPDATES));
            return ReloadOutcome.success(notes);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (initAttempted) {
                synchronized (state.operationMonitor) {
                    state.applyDatabaseReopenFenceLocked(null);
                }
                state.clearRollbackSessionsIfSyncLegacy();
            }
            return ReloadOutcome.failure(Phrase.RELOAD_FAILED, e);
        }
        catch (CancellationException e) {
            boolean abortFence;
            synchronized (state.operationMonitor) {
                boolean cutoverOrUnsafe = state.databaseReopenRequired || state.reloadDatabaseCutoverStarted;
                abortFence = initAttempted && cutoverOrUnsafe
                        && (state.shuttingDown || state.operationGate.isAdmissionClosed() || state.databaseReloadBlockedForShutdown
                                || state.databaseReopenRequired || claim.isCancellationRequested());
                if (abortFence) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                }
            }
            if (abortFence) {
                state.clearRollbackSessionsIfSyncLegacy();
                Database.closeConnection();
            }
            throw e;
        }
        catch (RuntimeException e) {
            if (initAttempted) {
                synchronized (state.operationMonitor) {
                    state.applyDatabaseReopenFenceLocked(null);
                }
                state.clearRollbackSessionsIfSyncLegacy();
            }
            throw e;
        }
        finally {
            if (reloadLocked) {
                Consumer.unlockDatabaseMaintenance();
            }
        }
    }

    private ReloadOutcome executeBackendReload(OperationClaim claim, ReloadBackend backend,
            ConfigHandler.ReloadSnapshot previousSnapshot, boolean forceReopen, long expectedFenceGeneration,
            boolean automaticRecovery) throws Exception {
        claim.requireContinuing();
        if (forceReopen) {
            return forceDatabaseReopenWithBackend(claim, backend, previousSnapshot, expectedFenceGeneration, automaticRecovery);
        }

        ConfigHandler.ReloadSnapshot candidateSnapshot = backend.loadCandidateSnapshot();
        claim.requireContinuing();
        boolean restartRequired = requiresDatabaseRestart(previousSnapshot, candidateSnapshot);
        boolean previousDatabaseClosed = false;
        Object previousHandle = state.databaseHandle;
        Object replacementHandle = null;
        try {
            if (restartRequired) {
                // Never throw IllegalStateException on same-target connection setting changes (M1-20).
                closeHandleQuietly(previousHandle);
                previousDatabaseClosed = true;
                state.databaseHandle = null;
                replacementHandle = backend.bootstrapDatabase(candidateSnapshot, null);
                backend.validateHealth(replacementHandle);
            }
            else {
                replacementHandle = previousHandle;
            }

            if (!backend.applyPatches(replacementHandle, candidateSnapshot)) {
                throw new IllegalStateException("Database patch application failed");
            }
            Object preCommitAbortHandle = null;
            boolean abortedPreCommit = false;
            synchronized (state.operationMonitor) {
                if (state.shuttingDown || state.operationGate.isAdmissionClosed() || claim.isCancellationRequested()) {
                    if (replacementHandle != null && (replacementHandle != previousHandle || !previousDatabaseClosed)) {
                        preCommitAbortHandle = replacementHandle;
                        state.databaseHandle = null;
                    }
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                    abortedPreCommit = true;
                }
                else {
                    state.databaseHandle = replacementHandle;
                    state.lastSnapshot = candidateSnapshot;
                    state.runtimeFlags.setDatabaseReachable(true);
                }
            }
            if (abortedPreCommit) {
                state.clearRollbackSessionsIfSyncLegacy();
                closeHandleQuietly(preCommitAbortHandle);
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            backend.afterReloadApplied(candidateSnapshot);
            Object postApplyAbortHandle = null;
            boolean abortedAfterApply = false;
            synchronized (state.operationMonitor) {
                if (state.shuttingDown || state.operationGate.isAdmissionClosed() || claim.isCancellationRequested()) {
                    if (replacementHandle != null && (replacementHandle != previousHandle || !previousDatabaseClosed)) {
                        postApplyAbortHandle = replacementHandle;
                    }
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                    abortedAfterApply = true;
                }
            }
            if (abortedAfterApply) {
                state.clearRollbackSessionsIfSyncLegacy();
                closeHandleQuietly(postApplyAbortHandle);
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (state.syncLegacyGlobals) {
                ConfigHandler.clearLookupSessions();
                ConfigHandler.clearRollbackSessions();
                Consumer.clearDatabaseReloadPause();
            }
            List<String> notes = ConfigHandler.configNotes(previousSnapshot, candidateSnapshot);
            return ReloadOutcome.success(notes);
        }
        catch (Exception failure) {
            if (replacementHandle != null && replacementHandle != previousHandle) {
                closeHandleQuietly(replacementHandle);
            }
            if (previousDatabaseClosed) {
                synchronized (state.operationMonitor) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                }
                state.clearRollbackSessionsIfSyncLegacy();
            }
            throw failure;
        }
    }

    private ReloadOutcome forceDatabaseReopenWithBackend(OperationClaim claim, ReloadBackend backend,
            ConfigHandler.ReloadSnapshot previousSnapshot, long expectedFenceGeneration, boolean automaticRecovery) {
        Object previousHandle = state.databaseHandle;
        ServerProtectRuntime.RetainedDatabaseLockTarget ownedLockTarget = state.retainedDatabaseLockTarget;
        boolean previousDatabaseClosed = previousHandle == null;
        Object replacementHandle = null;
        try {
            if (previousHandle != null) {
                closeHandleQuietly(previousHandle);
                previousDatabaseClosed = true;
            }
            // Immediately null closed DB handles so reopen failures never leave stale handles (M1-15b).
            state.databaseHandle = null;

            ConfigHandler.ReloadSnapshot candidateSnapshot = (automaticRecovery && previousSnapshot != null)
                    ? previousSnapshot
                    : backend.loadCandidateSnapshot();
            claim.requireContinuing();
            Long retainedTime = ownedLockTarget != null && ownedLockTarget.matchesSnapshot(candidateSnapshot)
                    ? ownedLockTarget.lockTime()
                    : null;
            replacementHandle = backend.bootstrapDatabase(candidateSnapshot, retainedTime);
            backend.validateHealth(replacementHandle);
            if (!backend.applyPatches(replacementHandle, candidateSnapshot)) {
                throw new IllegalStateException("Database patch application failed");
            }

            final Object committedHandle = replacementHandle;
            boolean[] fenceApplied = { false };
            boolean fenceReleased = DuckDBRecovery.releaseRuntimeFence(!automaticRecovery, beforeUnpause -> {
                synchronized (state.operationMonitor) {
                    if (state.shuttingDown || state.operationGate.isAdmissionClosed() || claim.isCancellationRequested()) {
                        state.databaseHandle = null;
                        state.retainedDatabaseLockTarget = null;
                        state.applyDatabaseReopenFenceLocked(null);
                        fenceApplied[0] = true;
                        return false;
                    }
                    if (!ServerProtectRuntime.canReleaseDatabaseFence(state.databaseReopenRequired, expectedFenceGeneration, state.databaseFenceGeneration)) {
                        state.databaseHandle = null;
                        state.retainedDatabaseLockTarget = null;
                        return false;
                    }
                    beforeUnpause.run();
                    state.databaseHandle = committedHandle;
                    state.lastSnapshot = candidateSnapshot;
                    state.databaseReopenRequired = false;
                    state.databaseReloadPaused = false;
                    state.retainedDatabaseLockTarget = null;
                    state.runtimeFlags.setDatabaseReachable(true);
                    if (state.syncLegacyGlobals) {
                        ConfigHandler.databaseReachable = true;
                    }
                    return true;
                }
            });
            if (!fenceReleased) {
                if (fenceApplied[0]) {
                    state.clearRollbackSessionsIfSyncLegacy();
                }
                closeHandleQuietly(replacementHandle);
                replacementHandle = null;
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            backend.afterReloadApplied(candidateSnapshot);
            boolean abortedAfterApply = false;
            synchronized (state.operationMonitor) {
                if (state.shuttingDown || state.operationGate.isAdmissionClosed() || claim.isCancellationRequested()) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                    abortedAfterApply = true;
                }
            }
            if (abortedAfterApply) {
                state.clearRollbackSessionsIfSyncLegacy();
                closeHandleQuietly(replacementHandle);
                replacementHandle = null;
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (state.syncLegacyGlobals) {
                ConfigHandler.clearLookupSessions();
                ConfigHandler.clearRollbackSessions();
                Consumer.clearDatabaseReloadPause();
            }
            List<String> notes = ConfigHandler.configNotes(previousSnapshot, candidateSnapshot);
            return ReloadOutcome.success(notes);
        }
        catch (Exception failure) {
            closeHandleQuietly(replacementHandle);
            synchronized (state.operationMonitor) {
                if (previousDatabaseClosed) {
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                }
                state.applyDatabaseReopenFenceLocked(null);
            }
            state.clearRollbackSessionsIfSyncLegacy();
            if (!automaticRecovery) {
                state.logger.log(Level.SEVERE, "Failed to force a clean ServerProtect database reopen.", failure);
            }
            return ReloadOutcome.failure(Phrase.RELOAD_FAILED, failure);
        }
    }

    private ReloadOutcome forceDatabaseReopenWithLegacyConfig(OperationClaim claim, ConfigHandler.ReloadSnapshot previousSnapshot,
            long expectedFenceGeneration, boolean automaticRecovery) {
        long deadline = System.nanoTime() + RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS * 1_000_000L;
        boolean reloadLocked = false;
        try {
            claim.requireContinuing();
            reloadLocked = Consumer.lockDatabaseReload(RuntimeState.DEFAULT_CONNECTION_DRAIN_TIMEOUT_MILLIS);
            if (!reloadLocked || !Database.awaitConnectionDrain(remainingMillis(deadline))) {
                throw new IllegalStateException("Timed out waiting for database connections to drain");
            }
            Object previousHandle = state.databaseHandle;
            state.databaseHandle = null;
            if (previousHandle instanceof AutoCloseable) {
                closeHandleQuietly(previousHandle);
            }
            Database.closeConnection();
            claim.requireContinuing();
            state.reloadDatabaseCutoverStarted = false;
            boolean initialized;
            if (automaticRecovery) {
                RecoveryScope.enter(previousSnapshot);
                try {
                    initialized = ConfigHandler.performInitialization(false);
                }
                finally {
                    RecoveryScope.exit();
                }
            }
            else {
                initialized = ConfigHandler.performInitialization(false);
            }
            if (!initialized) {
                throw new IllegalStateException("Database reopen initialization failed");
            }
            validateActiveDatabaseHealth();
            ConfigHandler.ReloadSnapshot nextSnapshot = (automaticRecovery && previousSnapshot != null)
                    ? previousSnapshot
                    : ConfigHandler.captureReloadSnapshot();
            boolean[] fenceApplied = { false };
            boolean fenceValid = DuckDBRecovery.releaseRuntimeFence(!automaticRecovery, beforeUnpause -> {
                synchronized (state.operationMonitor) {
                    boolean valid = !state.shuttingDown && !state.operationGate.isAdmissionClosed()
                            && !claim.isCancellationRequested()
                            && ServerProtectRuntime.canReleaseDatabaseFence(state.databaseReopenRequired, expectedFenceGeneration, state.databaseFenceGeneration);
                    if (valid) {
                        beforeUnpause.run();
                        state.lastSnapshot = nextSnapshot;
                        state.databaseReopenRequired = false;
                        state.databaseReloadPaused = false;
                        state.retainedDatabaseLockTarget = null;
                        state.runtimeFlags.setDatabaseReachable(true);
                        if (state.syncLegacyGlobals) {
                            ConfigHandler.databaseReachable = true;
                        }
                        return true;
                    }
                    state.databaseHandle = null;
                    state.retainedDatabaseLockTarget = null;
                    state.applyDatabaseReopenFenceLocked(null);
                    fenceApplied[0] = true;
                    return false;
                }
            });
            if (!fenceValid) {
                if (fenceApplied[0]) {
                    state.clearRollbackSessionsIfSyncLegacy();
                }
                Database.closeConnection();
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (state.syncLegacyGlobals) {
                ConfigHandler.clearLookupSessions();
                ConfigHandler.clearRollbackSessions();
            }
            EntitySpawnTracking.invalidateDatabaseVerification();
            NetworkHandler.stopThreads(2_000L);
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            Consumer.notifyConfigReloaded();
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            List<String> notes = ConfigHandler.configNotes(previousSnapshot, nextSnapshot);
            if (abortLegacyReloadIfShuttingDown(claim)) {
                return ReloadOutcome.failure(Phrase.RELOAD_FAILED, null);
            }
            if (state.syncLegacyGlobals) {
                Consumer.clearDatabaseReloadPause();
            }
            UpdateCheckService.configure(Config.getGlobal().CHECK_UPDATES, VersionUtils.getPluginVersion());
            NetworkHandler.startThread(new NetworkHandler(false, Config.getGlobal().CHECK_UPDATES));
            return ReloadOutcome.success(notes);
        }
        catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            Database.closeConnection();
            synchronized (state.operationMonitor) {
                state.databaseHandle = null;
                state.retainedDatabaseLockTarget = null;
                state.applyDatabaseReopenFenceLocked(null);
            }
            state.clearRollbackSessionsIfSyncLegacy();
            if (!automaticRecovery) {
                state.logger.log(Level.SEVERE, "Failed to force a clean ServerProtect database reopen.", failure);
            }
            return ReloadOutcome.failure(Phrase.RELOAD_FAILED, failure);
        }
        catch (Exception failure) {
            Database.closeConnection();
            synchronized (state.operationMonitor) {
                state.databaseHandle = null;
                state.retainedDatabaseLockTarget = null;
                state.applyDatabaseReopenFenceLocked(null);
            }
            state.clearRollbackSessionsIfSyncLegacy();
            if (!automaticRecovery) {
                state.logger.log(Level.SEVERE, "Failed to force a clean ServerProtect database reopen.", failure);
            }
            return ReloadOutcome.failure(Phrase.RELOAD_FAILED, failure);
        }
        finally {
            if (reloadLocked) {
                Consumer.unlockDatabaseMaintenance();
            }
        }
    }

    private static void validateActiveDatabaseHealth() throws SQLException {
        try (Connection connection = Database.getConnection(true, 0)) {
            if (connection == null) {
                throw new SQLException("Unable to open database during forced reopen");
            }
            try (Statement statement = connection.createStatement(); ResultSet resultSet = statement.executeQuery("SELECT 1")) {
                if (!resultSet.next() || resultSet.getInt(1) != 1) {
                    throw new SQLException("Database reopen health check failed");
                }
            }
        }
    }

    private static void closeHandleQuietly(Object handle) {
        if (handle instanceof AutoCloseable) {
            try {
                ((AutoCloseable) handle).close();
            }
            catch (Exception ignored) {
            }
        }
    }

    private ConfigHandler.ReloadSnapshot captureCurrentSnapshotSafe() {
        try {
            return ConfigHandler.captureReloadSnapshot();
        }
        catch (RuntimeException e) {
            return null;
        }
    }

    private boolean awaitDatabaseReadDrain(long timeoutMillis) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
        synchronized (state.operationMonitor) {
            boolean draining = false;
            try {
                while (state.operationGate.activeDatabaseReads > 0) {
                    long remainingNanos = deadline - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        return false;
                    }
                    if (!draining) {
                        state.operationGate.maintenanceDrainWaiters++;
                        draining = true;
                    }
                    state.operationMonitor.wait(Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos)));
                }
                return true;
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

    private static long remainingMillis(long deadlineNanos) {
        return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime()));
    }

    public static Phrase mapStartResultPhrase(OperationStartResult startResult) {
        if (startResult == OperationStartResult.PURGE_RUNNING) {
            return Phrase.PURGE_IN_PROGRESS;
        }
        if (startResult == OperationStartResult.ROLLBACK_RUNNING) {
            return Phrase.ROLLBACK_IN_PROGRESS;
        }
        if (startResult == OperationStartResult.RELOAD_RUNNING) {
            return Phrase.RELOAD_IN_PROGRESS;
        }
        if (startResult == OperationStartResult.PERSISTENCE_HALTED) {
            return Phrase.DATABASE_PERSISTENCE_HALTED;
        }
        return Phrase.DATABASE_BUSY;
    }

    public static boolean sameDatabaseTarget(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        if (previous == null || next == null || previous.databaseType() != next.databaseType()) {
            return false;
        }
        if (!Objects.equals(previous.tablePrefix(), next.tablePrefix())) {
            return false;
        }
        DatabaseType type = next.databaseType();
        if (type == null) {
            return false;
        }
        if (type.isMySQL()) {
            return previous.mysqlPort() == next.mysqlPort()
                    && Objects.equals(previous.mysqlHost(), next.mysqlHost())
                    && Objects.equals(previous.mysqlDatabase(), next.mysqlDatabase());
        }
        if (type.isClickHouse()) {
            return previous.clickhousePort() == next.clickhousePort()
                    && Objects.equals(previous.clickhouseHost(), next.clickhouseHost())
                    && Objects.equals(previous.clickhouseDatabase(), next.clickhouseDatabase());
        }
        if (type.isDuckDB()) {
            return Objects.equals(normalizeFile(previous.duckdbFile()), normalizeFile(next.duckdbFile()));
        }
        return Objects.equals(normalizeFile(previous.sqliteFile()), normalizeFile(next.sqliteFile()));
    }

    public static boolean sameDatabaseConnectionSettings(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        if (previous == null || next == null) {
            return false;
        }
        if (previous.databaseLockEnabled() != next.databaseLockEnabled()) {
            return false;
        }
        DatabaseType type = next.databaseType();
        if (type == null || previous.databaseType() != type) {
            return false;
        }
        if (type.isSQLite()) {
            return previous.disableWal() == next.disableWal()
                    && previous.sqliteCheckpointIntervalSeconds() == next.sqliteCheckpointIntervalSeconds();
        }
        if (type.isDuckDB()) {
            return previous.duckdbThreads() == next.duckdbThreads()
                    && Objects.equals(previous.duckdbMemoryLimit(), next.duckdbMemoryLimit())
                    && Objects.equals(previous.duckdbMaxTempDirectorySize(), next.duckdbMaxTempDirectorySize());
        }
        if (type.isMySQL()) {
            return previous.maximumPoolSize() == next.maximumPoolSize()
                    && previous.mysqlUseSsl() == next.mysqlUseSsl()
                    && previous.mysqlAllowPublicKeyRetrieval() == next.mysqlAllowPublicKeyRetrieval()
                    && Objects.equals(previous.mysqlUsername(), next.mysqlUsername())
                    && Objects.equals(previous.mysqlPassword(), next.mysqlPassword());
        }
        return previous.clickhouseTls() == next.clickhouseTls()
                && Objects.equals(previous.clickhouseUsername(), next.clickhouseUsername())
                && Objects.equals(previous.clickhousePassword(), next.clickhousePassword());
    }

    public static boolean requiresDatabaseRestart(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        if (!sameDatabaseTarget(previous, next)) {
            return true;
        }
        return !sameDatabaseConnectionSettings(previous, next);
    }

    public static boolean requiresConsumerTimingRefresh(ConfigHandler.ReloadSnapshot previous, ConfigHandler.ReloadSnapshot next) {
        if (previous == null || next == null) {
            return true;
        }
        return previous.duckdbConsumerDelayMillis() != next.duckdbConsumerDelayMillis()
                || previous.clickhouseConsumerDelayMillis() != next.clickhouseConsumerDelayMillis();
    }

    private static Path normalizeFile(String filename) {
        if (filename == null || filename.isBlank()) {
            return null;
        }
        return ConfigHandler.resolveDatabasePath(filename);
    }
}
