package net.serverprotect.api;

import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.thread.Scheduler;

/**
 * Provides the legacy string-array restore, rollback, and purge methods of the ServerProtect API.
 */
public class RollbackAPI {

    private RollbackAPI() {
        throw new IllegalStateException("API class");
    }

    /**
     * Performs a database purge operation.
     * 
     * @param time
     *            Time in seconds for the purge operation
     */
    public static void performPurge(int time) {
        if (time <= 0 || !isEnabled()) {
            return;
        }
        Server server = Bukkit.getServer();
        if (server == null) {
            return;
        }
        Runnable purge = () -> {
            if (isEnabled()) {
                server.dispatchCommand(server.getConsoleSender(), "co purge -t " + time + "s");
            }
        };
        if (!ConfigHandler.isFolia && server.isPrimaryThread()) {
            purge.run();
        }
        else {
            ServerProtect plugin = ServerProtect.getInstance();
            if (plugin != null) {
                Scheduler.runTask(plugin, purge);
            }
        }
    }

    /**
     * Performs a restore operation with various filters.
     * 
     * @param time
     *            Time constraint in seconds
     * @param restrictUsers
     *            List of users to include in the restore
     * @param excludeUsers
     *            List of users to exclude from the restore
     * @param restrictBlocks
     *            List of blocks to include in the restore
     * @param excludeBlocks
     *            List of blocks to exclude from the restore
     * @param actionList
     *            List of actions to include in the restore
     * @param radius
     *            Radius to restore within
     * @param radiusLocation
     *            Center location for the radius restore
     * @return List of results or null if the API is disabled
     */
    public static List<String[]> performRestore(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!isEnabled()) {
            return null;
        }

        return LegacyOperationProcessor.processData(time, radius, radiusLocation, LegacyOperationProcessor.parseList(restrictBlocks), LegacyOperationProcessor.parseList(excludeBlocks), restrictUsers, excludeUsers, actionList, 1, 2, -1, -1, false);
    }

    /**
     * Performs a restore operation with basic filters.
     * 
     * @param user
     *            The user to include in the restore
     * @param time
     *            Time constraint in seconds
     * @param radius
     *            Radius to restore within
     * @param location
     *            Center location for the radius restore
     * @param restrict
     *            List of blocks to include in the restore
     * @param exclude
     *            List of blocks to exclude from the restore
     * @return List of results or null if the API is disabled
     * @deprecated Use {@link #performRestore(int, List, List, List, List, List, int, Location)} instead
     */
    @Deprecated
    public static List<String[]> performRestore(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        if (!isEnabled()) {
            return null;
        }

        return LegacyOperationProcessor.processData(user, time, radius, location, LegacyOperationProcessor.parseList(restrict), LegacyOperationProcessor.parseList(exclude), 1, 2, -1, -1, false);
    }

    /**
     * Performs a rollback operation with various filters.
     * 
     * @param time
     *            Time constraint in seconds
     * @param restrictUsers
     *            List of users to include in the rollback
     * @param excludeUsers
     *            List of users to exclude from the rollback
     * @param restrictBlocks
     *            List of blocks to include in the rollback
     * @param excludeBlocks
     *            List of blocks to exclude from the rollback
     * @param actionList
     *            List of actions to include in the rollback
     * @param radius
     *            Radius to rollback within
     * @param radiusLocation
     *            Center location for the radius rollback
     * @return List of results or null if the API is disabled
     */
    public static List<String[]> performRollback(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!isEnabled()) {
            return null;
        }

        return LegacyOperationProcessor.processData(time, radius, radiusLocation, LegacyOperationProcessor.parseList(restrictBlocks), LegacyOperationProcessor.parseList(excludeBlocks), restrictUsers, excludeUsers, actionList, 0, 2, -1, -1, false);
    }

    /**
     * Performs a rollback operation with basic filters.
     * 
     * @param user
     *            The user to include in the rollback
     * @param time
     *            Time constraint in seconds
     * @param radius
     *            Radius to rollback within
     * @param location
     *            Center location for the radius rollback
     * @param restrict
     *            List of blocks to include in the rollback
     * @param exclude
     *            List of blocks to exclude from the rollback
     * @return List of results or null if the API is disabled
     * @deprecated Use {@link #performRollback(int, List, List, List, List, List, int, Location)} instead
     */
    @Deprecated
    public static List<String[]> performRollback(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        if (!isEnabled()) {
            return null;
        }

        return LegacyOperationProcessor.processData(user, time, radius, location, LegacyOperationProcessor.parseList(restrict), LegacyOperationProcessor.parseList(exclude), 0, 2, -1, -1, false);
    }

    private static boolean isEnabled() {
        ServerProtect plugin = ServerProtect.getInstance();
        return Config.getGlobal().API_ENABLED && (plugin == null || plugin.isEnabled());
    }
}
