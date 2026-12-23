package net.serverprotect.consumer.process.core;

import java.util.ArrayList;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.ConsumerBatch;
import net.serverprotect.consumer.Queue;
import net.serverprotect.database.Database;
import net.serverprotect.database.DuckDBRecovery;

public class ConsumerProcessor {

    public static void processConsumer(int processId, boolean lastRun) {
        processConsumerWithDeferredUntil(processId, lastRun);
    }

    public static long processConsumerWithDeferredUntil(int processId, boolean lastRun) {
        if (Database.isRelationalLockLost() || Database.isClickHouseLockLost()) {
            Consumer.haltPersistence();
            return -1L;
        }
        ArrayList<Object[]> consumerData = Consumer.consumer.get(processId);
        if (consumerData == null) {
            ConsumerQueueManager.deferConsumerRetry();
            return -1L;
        }
        boolean emptyDuckDBFastExit;
        synchronized (Queue.class) {
            emptyDuckDBFastExit = consumerData.isEmpty() && ConfigHandler.databaseType != null && ConfigHandler.databaseType.isDuckDB()
                    && ConfigHandler.databaseReachable && !DatabaseLockUpdater.isLockUpdateDue(lastRun);
        }
        if (emptyDuckDBFastExit) {
            ConsumerRuntime.currentConsumerSize = 0;
            ConsumerQueueManager.resetConsumerBufferState(processId, consumerData);
            if (!Consumer.hasPendingConsumerData() && !DuckDBRecovery.isPending() && !DuckDBRecovery.isHalted() && !DuckDBRecovery.hasPendingWork()) {
                DuckDBRecovery.markHealthy();
            }
            return -1L;
        }

        for (int busyAttempt = 1; busyAttempt <= ConsumerBatch.SQLITE_BUSY_MAX_ATTEMPTS; busyAttempt++) {
            if (Consumer.isPersistenceHalted() || Consumer.isShutdownDrainStopped() || Thread.currentThread().isInterrupted()) {
                ConsumerQueueManager.deferConsumerRetry();
                return -1L;
            }
            ConsumerAttemptProcessor.AttemptResult result = ConsumerAttemptProcessor.processConsumerAttempt(processId, lastRun, consumerData);
            if (!result.retrySqliteBusy) {
                return result.deferredReadyAtMillis;
            }
            if (busyAttempt >= ConsumerBatch.SQLITE_BUSY_MAX_ATTEMPTS) {
                if (result.busyFailure != null) {
                    Database.reportDatabaseFailure(result.busyFailure);
                }
                ConsumerQueueManager.deferConsumerRetry();
                return -1L;
            }
            long sleepMillis = ConsumerBatch.computeBusyBackoffMillis(busyAttempt, 0L, 0L);
            if (sleepMillis > 0L) {
                try {
                    Thread.sleep(sleepMillis);
                }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    ConsumerQueueManager.deferConsumerRetry();
                    return -1L;
                }
            }
        }
        return -1L;
    }
}
