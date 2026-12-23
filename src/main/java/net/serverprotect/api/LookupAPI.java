package net.serverprotect.api;

import java.util.List;

import org.bukkit.Location;

import net.serverprotect.config.Config;

/**
 * Provides the legacy string-array lookup methods of the ServerProtect API.
 */
public class LookupAPI {

    private LookupAPI() {
        throw new IllegalStateException("API class");
    }

    /**
     * Performs a lookup operation with various filters.
     * 
     * @param time
     *            Time constraint in seconds
     * @param restrictUsers
     *            List of users to include in the lookup
     * @param excludeUsers
     *            List of users to exclude from the lookup
     * @param restrictBlocks
     *            List of blocks to include in the lookup
     * @param excludeBlocks
     *            List of blocks to exclude from the lookup
     * @param actionList
     *            List of actions to include in the lookup
     * @param radius
     *            Radius to search within
     * @param radiusLocation
     *            Center location for the radius search
     * @return List of results or null if the API is disabled
     */
    public static List<String[]> performLookup(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!Config.getGlobal().API_ENABLED) {
            return null;
        }

        return LegacyOperationProcessor.processData(time, radius, radiusLocation, LegacyOperationProcessor.parseList(restrictBlocks), LegacyOperationProcessor.parseList(excludeBlocks), restrictUsers, excludeUsers, actionList, 0, 1, -1, -1, false);
    }

    /**
     * Performs a lookup operation with basic filters.
     * 
     * @param user
     *            The user to include in the lookup
     * @param time
     *            Time constraint in seconds
     * @param radius
     *            Radius to search within
     * @param location
     *            Center location for the radius search
     * @param restrict
     *            List of blocks to include in the lookup
     * @param exclude
     *            List of blocks to exclude from the lookup
     * @return List of results or null if the API is disabled
     * @deprecated Use {@link #performLookup(int, List, List, List, List, List, int, Location)} instead
     */
    @Deprecated
    public static List<String[]> performLookup(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        if (!Config.getGlobal().API_ENABLED) {
            return null;
        }

        return LegacyOperationProcessor.processData(user, time, radius, location, LegacyOperationProcessor.parseList(restrict), LegacyOperationProcessor.parseList(exclude), 0, 1, -1, -1, false);
    }

    /**
     * Performs a partial lookup operation with various filters and pagination support.
     * 
     * @param time
     *            Time constraint in seconds
     * @param restrictUsers
     *            List of users to include in the lookup
     * @param excludeUsers
     *            List of users to exclude from the lookup
     * @param restrictBlocks
     *            List of blocks to include in the lookup
     * @param excludeBlocks
     *            List of blocks to exclude from the lookup
     * @param actionList
     *            List of actions to include in the lookup
     * @param radius
     *            Radius to search within
     * @param radiusLocation
     *            Center location for the radius search
     * @param limitOffset
     *            Offset for pagination
     * @param limitCount
     *            Maximum number of results to return
     * @return List of results or null if the API is disabled
     */
    public static List<String[]> performPartialLookup(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation, int limitOffset, int limitCount) {
        if (!Config.getGlobal().API_ENABLED) {
            return null;
        }

        return LegacyOperationProcessor.processData(time, radius, radiusLocation, LegacyOperationProcessor.parseList(restrictBlocks), LegacyOperationProcessor.parseList(excludeBlocks), restrictUsers, excludeUsers, actionList, 0, 1, limitOffset, limitCount, true);
    }

    /**
     * Performs a partial lookup operation with basic filters and pagination support.
     * 
     * @param user
     *            The user to include in the lookup
     * @param time
     *            Time constraint in seconds
     * @param radius
     *            Radius to search within
     * @param location
     *            Center location for the radius search
     * @param restrict
     *            List of blocks to include in the lookup
     * @param exclude
     *            List of blocks to exclude from the lookup
     * @param limitOffset
     *            Offset for pagination
     * @param limitCount
     *            Maximum number of results to return
     * @return List of results or null if the API is disabled
     * @deprecated Use {@link #performPartialLookup(int, List, List, List, List, List, int, Location, int, int)} instead
     */
    @Deprecated
    public static List<String[]> performPartialLookup(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude, int limitOffset, int limitCount) {
        if (!Config.getGlobal().API_ENABLED) {
            return null;
        }

        return LegacyOperationProcessor.processData(user, time, radius, location, LegacyOperationProcessor.parseList(restrict), LegacyOperationProcessor.parseList(exclude), 0, 1, limitOffset, limitCount, true);
    }
}
