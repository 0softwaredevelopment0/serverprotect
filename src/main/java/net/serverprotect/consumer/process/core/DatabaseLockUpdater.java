package net.serverprotect.consumer.process.core;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.process.Process;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.Database;

public class DatabaseLockUpdater {

    private static final int DEFAULT_LOCK_UPDATE_INTERVAL_SECONDS = 15;
    private static final int CLICKHOUSE_LOCK_UPDATE_INTERVAL_SECONDS = 5;

    static boolean shouldSkipDatabaseLockUpdate() {
        if (ConfigHandler.databaseType == null) {
            return false;
        }
        if (!ConfigHandler.databaseType.isClickHouse()) {
            return Database.hasActiveRelationalLock();
        }
        Config global = Config.getGlobal();
        return (global != null && !global.DATABASE_LOCK) || Database.isMigrationLeaseActive();
    }

    private static int lockUpdateIntervalSeconds() {
        return ConfigHandler.databaseType != null && ConfigHandler.databaseType.isClickHouse()
                ? CLICKHOUSE_LOCK_UPDATE_INTERVAL_SECONDS
                : DEFAULT_LOCK_UPDATE_INTERVAL_SECONDS;
    }

    static boolean isLockUpdateDue(boolean lastRun) {
        if (shouldSkipDatabaseLockUpdate()) {
            return false;
        }
        if (lastRun) {
            return true;
        }
        int unixTimestamp = (int) (System.currentTimeMillis() / 1000L);
        return unixTimestamp - Process.lastLockUpdate >= lockUpdateIntervalSeconds();
    }

    public static void updateLockTable(ConsumerWriteBatch batch, int locked) {
        if (shouldSkipDatabaseLockUpdate()) {
            return;
        }
        try {
            int unixTimestamp = (int) (System.currentTimeMillis() / 1000L);
            int timeSinceLastUpdate = unixTimestamp - Process.lastLockUpdate;
            if (timeSinceLastUpdate >= lockUpdateIntervalSeconds() || locked == 0) {
                batch.updateDatabaseLock(locked, unixTimestamp);
                Process.lastLockUpdate = unixTimestamp;
            }
        }
        catch (Exception e) {
            Database.handleWriteFailure(e);
        }
    }

}
