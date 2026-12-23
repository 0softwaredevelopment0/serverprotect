package net.serverprotect.consumer.process.core;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.ConsumerRecord;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.model.entity.EntitySpawnData;

import static net.serverprotect.consumer.process.Process.*;

public class ConsumerRuntime {

    static volatile int currentConsumerSize = 0;
    static final int MAX_EVENT_FAILURES = 3;
    static final int MAX_TRANSACTION_FAILURES = 3;
    static final int DUCKDB_ENTITY_BATCH_SIZE = 1000;
    static final Map<UUID, Integer> eventFailures = new ConcurrentHashMap<>();
    static final Map<UUID, Integer> transactionFailures = new ConcurrentHashMap<>();
    static final Map<Object[], UUID> fallbackStorageTokens = Collections.synchronizedMap(new IdentityHashMap<>());
    static final Map<Integer, Integer> retrySubbatchLimits = new ConcurrentHashMap<>();
    static final ThreadLocal<Integer> CONSUMER_WRITE_SCOPE_DEPTH = ThreadLocal.withInitial(() -> 0);

    public static int getCurrentConsumerSize() {
        return currentConsumerSize;
    }

    public static boolean isConsumerWriteFailurePropagationActive() {
        return CONSUMER_WRITE_SCOPE_DEPTH.get() > 0;
    }

    static void enterConsumerWriteScope() {
        CONSUMER_WRITE_SCOPE_DEPTH.set(CONSUMER_WRITE_SCOPE_DEPTH.get() + 1);
    }

    static void exitConsumerWriteScope() {
        int depth = CONSUMER_WRITE_SCOPE_DEPTH.get() - 1;
        if (depth <= 0) {
            CONSUMER_WRITE_SCOPE_DEPTH.remove();
        }
        else {
            CONSUMER_WRITE_SCOPE_DEPTH.set(depth);
        }
    }

    public static void resetPreparationFailures() {
        eventFailures.clear();
        transactionFailures.clear();
        fallbackStorageTokens.clear();
        retrySubbatchLimits.clear();
    }

    static Object preparationEntry(Object[] data) {
        ConsumerRecord record = Consumer.getConsumerRecord(data);
        return record != null ? record : data;
    }

    static UUID resolveStorageToken(Object[] data) {
        if (data == null) {
            return null;
        }
        UUID token = Consumer.getStorageToken(data);
        if (token != null) {
            return token;
        }
        synchronized (fallbackStorageTokens) {
            UUID existing = fallbackStorageTokens.get(data);
            if (existing != null) {
                return existing;
            }
            UUID created = UUID.randomUUID();
            fallbackStorageTokens.put(data, created);
            return created;
        }
    }

    static UUID removeStorageToken(Object[] data) {
        if (data == null) {
            return null;
        }
        UUID token = Consumer.releaseStorageToken(data);
        UUID fallback = fallbackStorageTokens.remove(data);
        return token != null ? token : fallback;
    }

    public static int consumerDelay(boolean backlog) {
        return consumerDelay(backlog, false);
    }

    public static int consumerDelay(boolean backlog, boolean stalled) {
        if (backlog) {
            return stalled ? 500 : 0;
        }
        DatabaseType databaseType = ConfigHandler.databaseType;
        if (databaseType == null) {
            return 500;
        }
        Config global = Config.getGlobal();
        if (databaseType.isClickHouse()) {
            int delay = global != null ? global.CLICKHOUSE_CONSUMER_DELAY : 2500;
            return Math.min(5000, Math.max(250, delay));
        }
        if (databaseType.isDuckDB()) {
            int delay = global != null ? global.DUCKDB_CONSUMER_DELAY : 2500;
            return Math.min(5000, Math.max(500, delay));
        }
        return 500;
    }

    public static boolean isRollbackPublication(int action, Object object) {
        if (action == ROLLBACK_UPDATE || action == SIGN_ROLLBACK_UPDATE || action == CONTAINER_ROLLBACK_UPDATE || action == INVENTORY_ROLLBACK_UPDATE || action == INVENTORY_CONTAINER_ROLLBACK_UPDATE || action == BLOCK_INVENTORY_ROLLBACK_UPDATE || action == ENTITY_CONTAINER_ROLLBACK_UPDATE || action == ENTITY_CONTAINER_TRANSITION_UPDATE) {
            return true;
        }
        if (action != ENTITY_SPAWN_UPDATE || !(object instanceof EntitySpawnData)) {
            return false;
        }

        EntitySpawnData.Operation operation = ((EntitySpawnData) object).getOperation();
        return operation == EntitySpawnData.Operation.ROLLBACK || operation == EntitySpawnData.Operation.RESTORE || operation == EntitySpawnData.Operation.KILL_ROLLBACK || operation == EntitySpawnData.Operation.KILL_RESTORE || operation == EntitySpawnData.Operation.COMPOSITE_ROLLBACK || operation == EntitySpawnData.Operation.COMPOSITE_RESTORE || operation == EntitySpawnData.Operation.CLAIM_RELEASE;
    }

}
