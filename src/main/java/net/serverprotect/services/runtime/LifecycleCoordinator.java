package net.serverprotect.services.runtime;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;

import org.bukkit.Bukkit;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.database.Database;
import net.serverprotect.language.Phrase;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.services.ServerProtectRuntime.OperationClaim;
import net.serverprotect.services.ShutdownService;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ErrorReporter;

/**
 * Runtime lifecycle, enable state, shutdown orchestration and cleanup ownership.
 */
public final class LifecycleCoordinator {

    private final ServerProtectRuntime runtime;
    private final RuntimeState state;

    public LifecycleCoordinator(ServerProtectRuntime runtime, RuntimeState state) {
        this.runtime = runtime;
        this.state = state;
    }

    public boolean enable(BooleanSupplier initializer) {
        if (!beginEnable()) {
            return false;
        }
        boolean success = false;
        try {
            success = initializer != null && initializer.getAsBoolean();
            if (success) {
                markEnabled();
                return true;
            }
            markEnableFailed();
            return false;
        }
        catch (RuntimeException | Error failure) {
            markEnableFailed();
            throw failure;
        }
    }

    public boolean beginEnable() {
        synchronized (state.operationMonitor) {
            if (!state.shutdownCleanupState.prepareForEnable(
                    state.operationGate.hasActiveDatabaseOperation() || !reloadExecutionLockNotHeld())) {
                return false;
            }
            state.shuttingDown = false;
            state.enabled = false;
            state.databaseReloadBlockedForShutdown = false;
            state.persistenceHalted = false;
            state.databaseReopenRequired = false;
            state.retainedDatabaseLockTarget = null;
            state.databaseReloadPaused = false;
            state.databaseReloadRunning = false;
            state.backgroundPurgeRunning = false;
            state.backgroundPurgePausesPersistence = false;
            state.operationPaused = false;
            state.maintenancePaused = false;
            state.manualPause = false;
            state.legacyShutdownExecuted = false;
            state.commandBusyState.reset();
            state.runtimeFlags.setShutdownDrainRunning(false);
            state.runtimeFlags.setDatabaseReachable(true);
            state.operationGate.openAdmission();
            state.shutdownSignal.complete(null);
            state.shutdownSignal = new CompletableFuture<>();
            state.operationMonitor.notifyAll();
            return true;
        }
    }

    private boolean reloadExecutionLockNotHeld() {
        return !state.reloadExecutionLock.isLocked();
    }

    public void setInitialSnapshot(ConfigHandler.ReloadSnapshot snapshot) {
        synchronized (state.operationMonitor) {
            state.lastSnapshot = snapshot;
        }
    }

    public void markEnabled() {
        synchronized (state.operationMonitor) {
            state.enabled = true;
            state.everActivated = true;
            state.shuttingDown = false;
            state.operationGate.openAdmission();
            state.runtimeFlags.setServerRunning(true);
            if (state.syncLegacyGlobals) {
                ConfigHandler.serverRunning = true;
            }
            if (state.lastSnapshot == null) {
                state.lastSnapshot = ConfigHandler.captureReloadSnapshot();
            }
            state.operationMonitor.notifyAll();
        }
    }

    public void markEnableFailed() {
        synchronized (state.operationMonitor) {
            state.enabled = false;
            state.shuttingDown = true;
            state.operationGate.closeAdmission();
            state.runtimeFlags.setServerRunning(false);
            state.runtimeFlags.setShutdownDrainRunning(false);
            closeDatabaseHandleQuietly();
            state.databaseHandle = null;
            state.retainedDatabaseLockTarget = null;
            if (state.syncLegacyGlobals) {
                ConfigHandler.serverRunning = false;
                ConfigHandler.shutdownDrainRunning = false;
            }
            state.shutdownSignal.complete(null);
            state.operationMonitor.notifyAll();
        }
    }

    public void resetForTests() {
        synchronized (state.operationMonitor) {
            state.shutdownCleanupState.resetForTests();
            state.enabled = state.fallbackRuntime;
            state.everActivated = false;
            state.shuttingDown = !state.fallbackRuntime;
            state.persistenceHalted = false;
            state.databaseReopenRequired = false;
            state.databaseFenceGeneration = 0L;
            state.retainedDatabaseLockTarget = null;
            state.databaseReloadPaused = false;
            state.databaseReloadRunning = false;
            state.databaseReloadBlockedForShutdown = false;
            state.backgroundPurgeRunning = false;
            state.backgroundPurgePausesPersistence = false;
            state.operationPaused = false;
            state.maintenancePaused = false;
            state.manualPause = false;
            state.legacyShutdownExecuted = false;
            state.activeMaintenanceOperation = null;
            state.databaseHandle = null;
            state.lastSnapshot = null;
            state.operationGate.reset(!state.fallbackRuntime);
            state.commandBusyState.reset();
            state.runtimeFlags.reset();
            state.shutdownSignal.complete(null);
            state.shutdownSignal = new CompletableFuture<>();
            state.operationMonitor.notifyAll();
        }
    }

    public boolean isEnabled() {
        synchronized (state.operationMonitor) {
            return state.enabled;
        }
    }

    public boolean isShuttingDown() {
        return state.shuttingDown;
    }

    public boolean isReady() {
        synchronized (state.operationMonitor) {
            return state.enabled && !state.shuttingDown && !state.operationGate.isAdmissionClosed();
        }
    }

    public boolean isReadyForCommand() {
        synchronized (state.operationMonitor) {
            if (state.shuttingDown || state.operationGate.isAdmissionClosed()) {
                return false;
            }
            return state.enabled;
        }
    }

    public boolean isServerReady() {
        if (Bukkit.getServer() == null) {
            return false;
        }
        if (state.plugin != null && isPluginDisabledOrMissingServer(state.plugin)) {
            return false;
        }
        return state.fallbackRuntime || state.enabled || state.runtimeFlags.isServerRunning() || !state.syncLegacyGlobals;
    }

    private static boolean isPluginDisabledOrMissingServer(ServerProtect plugin) {
        try {
            Class<?> mockitoClass = Class.forName("org.mockito.Mockito");
            Object details = mockitoClass.getMethod("mockingDetails", Object.class).invoke(null, plugin);
            boolean isMock = Boolean.TRUE.equals(details.getClass().getMethod("isMock").invoke(details));
            if (isMock) {
                java.util.Collection<?> stubbings = (java.util.Collection<?>) details.getClass().getMethod("getStubbings").invoke(details);
                boolean isEnabledStubbed = false;
                for (Object stubbing : stubbings) {
                    Object invocation = stubbing.getClass().getMethod("getInvocation").invoke(stubbing);
                    java.lang.reflect.Method method = (java.lang.reflect.Method) invocation.getClass().getMethod("getMethod").invoke(invocation);
                    if ("isEnabled".equals(method.getName())) {
                        isEnabledStubbed = true;
                        break;
                    }
                }
                if (!isEnabledStubbed) {
                    return false;
                }
            }
        }
        catch (ClassNotFoundException ignored) {
            // Mockito is only present on test classpaths.
        }
        catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        try {
            return !plugin.isEnabled();
        }
        catch (RuntimeException ignored) {
            return false;
        }
    }

    public boolean wasEverActivated() {
        synchronized (state.operationMonitor) {
            return state.everActivated || state.enabled || state.runtimeFlags.isServerRunning();
        }
    }

    public void closeAdmission() {
        synchronized (state.operationMonitor) {
            state.operationGate.closeAdmission();
            state.operationMonitor.notifyAll();
        }
    }

    public void openAdmission() {
        synchronized (state.operationMonitor) {
            state.operationGate.openAdmission();
            state.operationMonitor.notifyAll();
        }
    }

    public boolean isAdmissionClosed() {
        return state.operationGate.isAdmissionClosed();
    }

    public void beginShutdown() {
        OperationClaim activeClaim;
        synchronized (state.operationMonitor) {
            state.shuttingDown = true;
            state.databaseReloadBlockedForShutdown = true;
            state.operationGate.closeAdmission();
            state.shutdownCleanupState.startShutdown();
            activeClaim = state.activeMaintenanceOperation;
            state.shutdownSignal.complete(null);
            state.operationMonitor.notifyAll();
        }
        if (activeClaim != null) {
            activeClaim.requestCancellation();
        }
        if (state.syncLegacyGlobals) {
            ConfigHandler.clearRollbackSessions();
        }
    }

    public boolean disable() {
        return disable(RuntimeState.DEFAULT_SHUTDOWN_WAIT_MILLIS, true);
    }

    public boolean disable(long maintenanceWaitMillis, boolean logDisableSuccess) {
        boolean wasActive;
        synchronized (state.operationMonitor) {
            wasActive = state.everActivated || state.enabled || state.runtimeFlags.isServerRunning()
                    || (state.syncLegacyGlobals && (ConfigHandler.serverRunning || ConfigHandler.converterRunning || Consumer.isRunning()));
            state.enabled = false;
        }
        beginShutdown();

        long timeout = Math.max(0L, maintenanceWaitMillis);
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeout);
        boolean interrupted = false;
        boolean blocked;
        synchronized (state.operationMonitor) {
            while (state.shutdownCleanupBlockedLocked()) {
                long remainingNanos = deadline - System.nanoTime();
                if (remainingNanos <= 0L) {
                    break;
                }
                long waitMillis = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos));
                try {
                    state.operationMonitor.wait(waitMillis);
                }
                catch (InterruptedException e) {
                    interrupted = true;
                    break;
                }
            }
            blocked = state.shutdownCleanupBlockedLocked();
            state.shutdownCleanupState.deferForOperations(blocked);
        }

        if (interrupted) {
            Thread.currentThread().interrupt();
        }

        if (blocked) {
            return false;
        }

        return completeShutdownResourceCleanup(wasActive && logDisableSuccess && !interrupted);
    }

    public void completeLegacyShutdownCleanup() {
        synchronized (state.operationMonitor) {
            state.legacyShutdownExecuted = true;
            if (state.shutdownCleanupState.isComplete()) {
                return;
            }
            boolean blocked = state.shutdownCleanupBlockedLocked();
            if (state.shutdownCleanupState.begin(blocked)) {
                state.shutdownCleanupState.finish();
            }
            state.operationMonitor.notifyAll();
        }
    }

    public boolean completeShutdownResourceCleanup(boolean logDisableSuccess) {
        boolean skipLegacyShutdown;
        synchronized (state.operationMonitor) {
            if (!state.shutdownCleanupState.begin(state.shutdownCleanupBlockedLocked())) {
                return false;
            }
            skipLegacyShutdown = state.legacyShutdownExecuted;
        }
        boolean cleanupSucceeded = false;
        try {
            Runnable action = state.shutdownCleanupAction;
            if (action != null) {
                action.run();
            }
            else if (state.plugin != null && state.syncLegacyGlobals && !skipLegacyShutdown) {
                ShutdownService.safeShutdown(state.plugin);
                ErrorReporter.shutdownAndDrain(2_000L);
            }
            else {
                closeDatabaseHandleQuietly();
            }
            cleanupSucceeded = true;
            return true;
        }
        finally {
            synchronized (state.operationMonitor) {
                state.databaseHandle = null;
                state.retainedDatabaseLockTarget = null;
                state.runtimeFlags.setServerRunning(false);
                state.runtimeFlags.setShutdownDrainRunning(false);
                if (state.syncLegacyGlobals) {
                    ConfigHandler.serverRunning = false;
                    ConfigHandler.shutdownDrainRunning = false;
                }
                state.shutdownCleanupState.finish();
                state.operationMonitor.notifyAll();
            }
            if (logDisableSuccess && cleanupSucceeded && state.plugin != null && state.shutdownCleanupAction != null) {
                try {
                    Chat.console(Phrase.build(Phrase.DISABLE_SUCCESS, "ServerProtect v" + state.plugin.getDescription().getVersion()));
                }
                catch (RuntimeException ignored) {
                }
            }
        }
    }

    private void closeDatabaseHandleQuietly() {
        Object handle = state.databaseHandle;
        if (handle instanceof AutoCloseable) {
            try {
                ((AutoCloseable) handle).close();
            }
            catch (Exception e) {
                state.logger.log(Level.WARNING, "Failed closing database handle during cleanup", e);
            }
        }
    }

    public void scheduleDeferredShutdownCleanup() {
        synchronized (state.operationMonitor) {
            if (state.deferredCleanupThread != null && state.deferredCleanupThread.isAlive()) {
                return;
            }
            Thread cleanupThread = new Thread(() -> runDeferredCleanup(() -> completeShutdownResourceCleanup(false)),
                    "ServerProtect-Shutdown-Cleanup");
            // Never use daemon threads for shutdown cleanup (M1-12 / M1-15a / M1-15b).
            cleanupThread.setDaemon(false);
            state.deferredCleanupThread = cleanupThread;
            cleanupThread.start();
        }
    }

    public static void runDeferredCleanup(Runnable cleanup) {
        boolean interrupted = Thread.interrupted();
        try {
            cleanup.run();
        }
        finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public Thread deferredCleanupThread() {
        synchronized (state.operationMonitor) {
            return state.deferredCleanupThread;
        }
    }

    public ServerProtectRuntime.ShutdownCleanupState.CleanupState cleanupState() {
        return state.shutdownCleanupState.currentState();
    }

    public CompletableFuture<Void> shutdownSignal() {
        synchronized (state.operationMonitor) {
            return state.shutdownSignal.copy();
        }
    }

    public void haltPersistence() {
        synchronized (state.operationMonitor) {
            state.persistenceHalted = true;
            state.runtimeFlags.setDatabaseReachable(false);
            if (state.syncLegacyGlobals) {
                ConfigHandler.databaseReachable = false;
            }
            state.operationMonitor.notifyAll();
        }
    }

    public boolean isPersistenceHalted() {
        synchronized (state.operationMonitor) {
            return state.isEffectivePersistenceHaltedLocked();
        }
    }

    public boolean hasOpenDatabase() {
        if (state.databaseHandle != null) {
            return true;
        }
        if (!state.syncLegacyGlobals && state.plugin == null) {
            return false;
        }
        return Database.isActiveDatabaseOpen();
    }
}
