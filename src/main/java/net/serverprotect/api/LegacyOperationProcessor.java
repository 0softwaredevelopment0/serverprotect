package net.serverprotect.api;

import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.database.Database;
import net.serverprotect.database.Lookup;
import net.serverprotect.database.rollback.Rollback;
import net.serverprotect.language.Phrase;
import net.serverprotect.model.action.LookupActions;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.MaterialUtils;
import net.serverprotect.utility.Util;

/**
 * Shared execution backend for the legacy string-array lookup, restore, and rollback API methods.
 */
final class LegacyOperationProcessor {

    private static final AtomicLong API_ROLLBACK_SEQUENCE = new AtomicLong();

    private LegacyOperationProcessor() {
        throw new IllegalStateException("API class");
    }

    /**
     * Converts a list of objects to a map for internal processing
     * 
     * @param list
     *            List of objects to convert
     * @return Map with objects as keys and Boolean false as values
     */
    static Map<Object, Boolean> parseList(List<Object> list) {
        Map<Object, Boolean> result = new HashMap<>();

        if (list != null) {
            for (Object value : list) {
                if (value instanceof Integer) {
                    value = MaterialUtils.getType((Integer) value);
                }
                if (value instanceof Material || value instanceof EntityType || value instanceof String) {
                    result.put(value, false);
                }
            }
        }

        return result;
    }

    private static boolean isSupportedLegacyAction(Integer action, int lookup) {
        return action != null && (action == LookupActions.BLOCK_BREAK || action == LookupActions.BLOCK_PLACE || action == LookupActions.INTERACTION || (lookup == 1 && action == LookupActions.CONTAINER) || action == LookupActions.ENTITY_KILL || action == LookupActions.ENTITY_SPAWN);
    }

    /**
     * Processes a data request with various filters.
     * 
     * @param time
     *            Time constraint in seconds
     * @param radius
     *            Radius for the operation
     * @param location
     *            Center location for the radius
     * @param restrictBlocksMap
     *            Map of blocks to include in the operation
     * @param excludeBlocks
     *            Map of blocks to exclude from the operation
     * @param restrictUsers
     *            List of users to include in the operation
     * @param excludeUsers
     *            List of users to exclude from the operation
     * @param actionList
     *            List of actions to include in the operation
     * @param action
     *            Action type for the operation
     * @param lookup
     *            Lookup type for the operation
     * @param offset
     *            Offset for pagination
     * @param rowCount
     *            Maximum number of results to return
     * @param useLimit
     *            Whether to use pagination limits
     * @return List of results or null if the parameters are invalid
     */
    static List<String[]> processData(int time, int radius, Location location, Map<Object, Boolean> restrictBlocksMap, Map<Object, Boolean> excludeBlocks, List<String> restrictUsers, List<String> excludeUsers, List<Integer> actionList, int action, int lookup, int offset, int rowCount, boolean useLimit) {
        boolean restrictWorld = location != null;
        if ((restrictWorld && !location.isWorldLoaded()) || (!restrictWorld && radius > 0)) {
            return null;
        }
        List<String[]> result = new ArrayList<>();
        List<String> uuids = new ArrayList<>();

        restrictUsers = restrictUsers == null ? new ArrayList<>() : new ArrayList<>(restrictUsers);
        restrictUsers.removeIf(Objects::isNull);
        restrictUsers.replaceAll(user -> "#global".equalsIgnoreCase(user) ? "#global" : user);
        excludeUsers = excludeUsers == null ? new ArrayList<>() : new ArrayList<>(excludeUsers);
        excludeUsers.removeIf(Objects::isNull);
        boolean explicitActions = actionList != null && !actionList.isEmpty();
        actionList = actionList == null ? new ArrayList<>() : new ArrayList<>(actionList);
        if (explicitActions) {
            actionList.removeIf(actionListItem -> !isSupportedLegacyAction(actionListItem, lookup));
            if (actionList.isEmpty()) {
                return result;
            }
        }

        List<Object> restrictBlocks = new ArrayList<>(restrictBlocksMap.keySet());
        if (actionList.isEmpty() && !restrictBlocks.isEmpty()) {
            boolean addedMaterial = false;
            boolean addedEntity = false;

            for (Object argBlock : restrictBlocks) {
                if (argBlock instanceof Material && !addedMaterial) {
                    actionList.add(LookupActions.BLOCK_BREAK);
                    actionList.add(LookupActions.BLOCK_PLACE);
                    addedMaterial = true;
                }
                else if (argBlock instanceof EntityType && !addedEntity) {
                    actionList.add(LookupActions.ENTITY_KILL);
                    addedEntity = true;
                }
            }
        }

        if (actionList.isEmpty()) {
            actionList.add(LookupActions.BLOCK_BREAK);
            actionList.add(LookupActions.BLOCK_PLACE);
        }

        if (restrictUsers.isEmpty()) {
            restrictUsers.add("#global");
        }

        long timestamp = System.currentTimeMillis() / 1000L;
        long startTime = timestamp - time;
        long endTime = 0;

        if (radius < 1 && restrictUsers.contains("#global")) {
            return null;
        }

        if (lookup != 1 && Bukkit.isPrimaryThread()) {
            Chat.console(Phrase.build(Phrase.PRIMARY_THREAD_ERROR));
            return result;
        }

        Integer[] argRadius = null;
        if (radius > 0) {
            int x = location.getBlockX();
            int z = location.getBlockZ();
            int xMin = Util.clampCoordinate((long) x - radius);
            int xMax = Util.clampCoordinate((long) x + radius);
            int zMin = Util.clampCoordinate((long) z - radius);
            int zMax = Util.clampCoordinate((long) z + radius);
            argRadius = new Integer[] { radius, xMin, xMax, null, null, zMin, zMax, 0 };
        }

        if (lookup == 1 && ServerProtectRuntime.isReadGated() && !ServerProtectRuntime.active().canAcquireUnscopedRead()) {
            return result;
        }

        try (Connection connection = lookup == 1
                ? ServerProtectRuntime.acquirePostOpenReadConnection(Database.getConnection(false, 1000))
                : Database.getConnection(false, 1000)) {
            if (connection == null) {
                return result;
            }
            try (Statement statement = connection.createStatement()) {
                if (lookup == 1) {
                    if (useLimit) {
                        result = Lookup.performPartialLookup(statement, null, uuids, restrictUsers, restrictBlocks, excludeBlocks, excludeUsers, actionList, location, argRadius, null, startTime, endTime, offset, rowCount, restrictWorld, true);
                    }
                    else {
                        result = Lookup.performLookup(statement, null, uuids, restrictUsers, restrictBlocks, excludeBlocks, excludeUsers, actionList, location, argRadius, startTime, endTime, restrictWorld, true);
                    }
                }
                else {
                    String rollbackKey = "#api-" + API_ROLLBACK_SEQUENCE.incrementAndGet();
                    if (Consumer.claimRollback(rollbackKey) == Consumer.OperationStartResult.STARTED) {
                        try {
                            boolean verbose = false;
                            result = Rollback.performRollbackRestore(statement, null, uuids, restrictUsers, null, restrictBlocks, excludeBlocks, excludeUsers, actionList, location, argRadius, startTime, endTime, restrictWorld, false, verbose, action, 0);
                        }
                        finally {
                            Consumer.releaseRollback(rollbackKey);
                        }
                    }
                    else { // only print exception on development branch
                        ErrorReporter.report(new IllegalStateException("API rollback skipped: another database operation is active or persistence is halted"), ConfigHandler.EDITION_BRANCH.contains("-dev"));
                    }
                }
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }

        return result;
    }

    /**
     * Processes a data request with basic filters.
     * 
     * @param user
     *            The user to include in the operation
     * @param time
     *            Time constraint in seconds
     * @param radius
     *            Radius for the operation
     * @param location
     *            Center location for the radius
     * @param restrictBlocks
     *            Map of blocks to include in the operation
     * @param excludeBlocks
     *            Map of blocks to exclude from the operation
     * @param action
     *            Action type for the operation
     * @param lookup
     *            Lookup type for the operation
     * @param offset
     *            Offset for pagination
     * @param rowCount
     *            Maximum number of results to return
     * @param useLimit
     *            Whether to use pagination limits
     * @return List of results
     * @deprecated Use {@link #processData(int, int, Location, Map, Map, List, List, List, int, int, int, int, boolean)} instead
     */
    @Deprecated
    static List<String[]> processData(String user, int time, int radius, Location location, Map<Object, Boolean> restrictBlocks, Map<Object, Boolean> excludeBlocks, int action, int lookup, int offset, int rowCount, boolean useLimit) {
        ArrayList<String> restrictUsers = new ArrayList<>();
        if (user != null) {
            restrictUsers.add(user);
        }

        return processData(time, radius, location, restrictBlocks, excludeBlocks, restrictUsers, null, null, action, lookup, offset, rowCount, useLimit);
    }
}
