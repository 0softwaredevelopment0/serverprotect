package net.serverprotect.services.runtime;

import net.serverprotect.config.ConfigHandler;

/**
 * Thread-local marker for automatic DuckDB recovery initialization.
 */
public final class RecoveryScope {

    private static final ThreadLocal<RecoveryScope> CURRENT = new ThreadLocal<>();

    private final boolean active;
    private final ConfigHandler.ReloadSnapshot snapshot;

    private RecoveryScope(boolean active, ConfigHandler.ReloadSnapshot snapshot) {
        this.active = active;
        this.snapshot = snapshot;
    }

    public static void enter(ConfigHandler.ReloadSnapshot snapshot) {
        CURRENT.set(new RecoveryScope(true, snapshot));
    }

    public static void exit() {
        CURRENT.remove();
    }

    public static boolean isActive() {
        RecoveryScope scope = CURRENT.get();
        return scope != null && scope.active;
    }

    public static ConfigHandler.ReloadSnapshot snapshot() {
        RecoveryScope scope = CURRENT.get();
        return scope != null ? scope.snapshot : null;
    }
}
