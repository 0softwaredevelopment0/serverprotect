package net.serverprotect;

import java.util.List;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.serverprotect.api.BlockAPI;
import net.serverprotect.api.EntityAPI;
import net.serverprotect.api.InventoryAPI;
import net.serverprotect.api.ItemAPI;
import net.serverprotect.api.LoggingAPI;
import net.serverprotect.api.LookupAPI;
import net.serverprotect.api.LookupOptions;
import net.serverprotect.api.MessageAPI;
import net.serverprotect.api.QueueLookup;
import net.serverprotect.api.RollbackAPI;
import net.serverprotect.api.SessionLookup;
import net.serverprotect.api.SignAPI;
import net.serverprotect.api.UsernameAPI;
import net.serverprotect.api.result.BlockResult;
import net.serverprotect.api.result.ContainerResult;
import net.serverprotect.api.result.EntityResult;
import net.serverprotect.api.result.InventoryResult;
import net.serverprotect.api.result.ItemResult;
import net.serverprotect.api.result.MessageResult;
import net.serverprotect.api.result.SignResult;
import net.serverprotect.api.result.SessionResult;
import net.serverprotect.api.result.UsernameResult;
import net.serverprotect.config.Config;
import net.serverprotect.language.Phrase;
import net.serverprotect.model.action.LookupActions;
import net.serverprotect.utility.Chat;

/**
 * The main API class for ServerProtect.
 * <p>
 * This class provides methods for interacting with the ServerProtect database,
 * including lookups, rollbacks, and logging operations.
 */
public class ServerProtectAPI {

    /**
     * Current version of the API
     */
    private static final int API_VERSION = 13;
    private final ServerProtect plugin;

    public ServerProtectAPI() {
        this(null);
    }

    public ServerProtectAPI(ServerProtect plugin) {
        this.plugin = plugin;
    }

    public static class ParseResult extends net.serverprotect.api.result.ParseResult {

        /**
         * Creates a new ParseResult from string array data.
         * 
         * @param data
         *            The string array data to parse
         */
        public ParseResult(String[] data) {
            super(data);
        }
    }

    /**
     * Returns the current API version.
     * 
     * @return The API version as an integer
     */
    public int APIVersion() {
        return API_VERSION;
    }

    /**
     * Performs a block lookup at the specified block.
     * 
     * @param block
     *            The block to look up
     * @param time
     *            Time constraint in seconds
     * @return List of results or null if API is disabled
     */
    public List<String[]> blockLookup(Block block, int time) {
        if (isEnabled()) {
            return BlockAPI.performLookup(block, time);
        }
        return null;
    }

    /**
     * Performs a typed block lookup at the specified block.
     *
     * @param block
     *            The block to look up
     * @param options
     *            Lookup options. World, location, and radius are ignored because the block supplies the exact location.
     * @return List of results or null if API is disabled
     */
    public List<BlockResult> blockLookup(Block block, LookupOptions options) {
        if (isEnabled()) {
            return BlockAPI.performLookup(block, options);
        }
        return null;
    }

    /**
     * Performs a typed lookup of block breaks, placements, and interactions using shared lookup options. Entity events are excluded.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<BlockResult> blockLookup(LookupOptions options) {
        if (isEnabled()) {
            return BlockAPI.performLookup(options);
        }
        return null;
    }

    /**
     * Performs a typed lookup of entity spawn and kill events.
     *
     * @param options
     *            Lookup options
     * @return List of results in an EntityResult format
     */
    public List<EntityResult> entityLookup(LookupOptions options) {
        if (isEnabled()) {
            return EntityAPI.performLookup(options);
        }
        return null;
    }

    /**
     * Performs a lookup on the queue data for the specified block.
     * 
     * @param block
     *            The block to look up
     * @return List of results
     */
    public List<String[]> queueLookup(Block block) {
        return QueueLookup.performLookup(block);
    }

    /**
     * Performs a container lookup at the specified location.
     * 
     * @param location
     *            The location to look up
     * @param time
     *            Time constraint in seconds
     * @return List of results or null if API is disabled
     */
    public List<ContainerResult> containerLookup(Location location, int time) {
        if (isEnabled()) {
            return BlockAPI.performContainerLookup(location, time);
        }
        return null;
    }

    /**
     * Performs a container lookup with shared lookup options.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<ContainerResult> containerLookup(LookupOptions options) {
        if (isEnabled()) {
            return BlockAPI.performContainerLookup(options);
        }
        return null;
    }

    /**
     * Performs a typed lookup on world item transactions.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<ItemResult> itemLookup(LookupOptions options) {
        if (isEnabled()) {
            return ItemAPI.performLookup(options);
        }
        return null;
    }

    /**
     * Performs a typed lookup on player inventory transactions.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<InventoryResult> inventoryLookup(LookupOptions options) {
        if (isEnabled()) {
            return InventoryAPI.performLookup(options);
        }
        return null;
    }

    /**
     * Performs a lookup on session data for the specified user.
     * 
     * @param user
     *            The user to look up
     * @param time
     *            Time constraint in seconds
     * @return List of results
     */
    public List<String[]> sessionLookup(String user, int time) {
        return SessionLookup.performLookup(user, time);
    }

    /**
     * Performs a typed lookup on session data.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<SessionResult> sessionLookup(LookupOptions options) {
        if (isEnabled()) {
            return SessionLookup.performLookup(options);
        }
        return null;
    }

    /**
     * Performs a username history lookup for the specified user.
     *
     * @param user
     *            The user or UUID to look up, or #global/null for all users
     * @param time
     *            Time constraint in seconds
     * @return List of results or null if API is disabled
     */
    public List<UsernameResult> usernameLookup(String user, int time) {
        if (isEnabled()) {
            return UsernameAPI.performLookup(user, time);
        }
        return null;
    }

    /**
     * Performs a username history lookup with shared lookup options.
     *
     * @param options
     *            Lookup options. User, time, and limit are applied; location and radius are ignored.
     * @return List of results or null if API is disabled
     */
    public List<UsernameResult> usernameLookup(LookupOptions options) {
        if (isEnabled()) {
            return UsernameAPI.performLookup(options);
        }
        return null;
    }

    /**
     * Performs a chat message lookup for the specified user.
     *
     * @param user
     *            The user to look up, or #global/null for all users
     * @param time
     *            Time constraint in seconds
     * @return List of results or null if API is disabled
     */
    public List<MessageResult> chatLookup(String user, int time) {
        if (isEnabled()) {
            return MessageAPI.performChatLookup(user, time);
        }
        return null;
    }

    /**
     * Performs a chat message lookup with shared lookup options.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<MessageResult> chatLookup(LookupOptions options) {
        if (isEnabled()) {
            return MessageAPI.performChatLookup(options);
        }
        return null;
    }

    /**
     * Performs a command lookup for the specified user.
     *
     * @param user
     *            The user to look up, or #global/null for all users
     * @param time
     *            Time constraint in seconds
     * @return List of results or null if API is disabled
     */
    public List<MessageResult> commandLookup(String user, int time) {
        if (isEnabled()) {
            return MessageAPI.performCommandLookup(user, time);
        }
        return null;
    }

    /**
     * Performs a command lookup with shared lookup options.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<MessageResult> commandLookup(LookupOptions options) {
        if (isEnabled()) {
            return MessageAPI.performCommandLookup(options);
        }
        return null;
    }

    /**
     * Performs a sign text lookup at the specified location.
     *
     * @param location
     *            The location to look up
     * @param time
     *            Time constraint in seconds
     * @return List of results or null if API is disabled
     */
    public List<SignResult> signLookup(Location location, int time) {
        if (isEnabled()) {
            return SignAPI.performLookup(location, time);
        }
        return null;
    }

    /**
     * Performs a sign text lookup with shared lookup options.
     *
     * @param options
     *            Lookup options
     * @return List of results or null if API is disabled
     */
    public List<SignResult> signLookup(LookupOptions options) {
        if (isEnabled()) {
            return SignAPI.performLookup(options);
        }
        return null;
    }

    /**
     * Determines if a user has placed a block at the specified location.
     * 
     * @param user
     *            The username to check
     * @param block
     *            The block to check
     * @param time
     *            Time constraint in seconds
     * @param offset
     *            Offset in seconds for the check
     * @return True if the user has placed the block within the specified time frame
     */
    public boolean hasPlaced(String user, Block block, int time, int offset) {
        return hasBlockAction(user, block, time, offset, LookupActions.BLOCK_PLACE);
    }

    /**
     * Determines if a user has removed a block at the specified location.
     * 
     * @param user
     *            The username to check
     * @param block
     *            The block to check
     * @param time
     *            Time constraint in seconds
     * @param offset
     *            Offset in seconds for the check
     * @return True if the user has removed the block within the specified time frame
     */
    public boolean hasRemoved(String user, Block block, int time, int offset) {
        return hasBlockAction(user, block, time, offset, LookupActions.BLOCK_BREAK);
    }

    private boolean hasBlockAction(String user, Block block, int time, int offset, int action) {
        if (!isEnabled() || user == null || user.isBlank() || block == null) {
            return false;
        }

        long timestamp = getCurrentTimeMillis();
        long offsetTime = timestamp - offset * 1000L;
        List<String[]> check = blockLookup(block, time);
        if (check == null) {
            return false;
        }

        for (String[] value : check) {
            ParseResult result = parseResult(value);
            if (user.equalsIgnoreCase(result.getPlayer()) && result.getActionId() == action && result.getTimestamp() <= offsetTime) {
                return true;
            }
        }

        return false;
    }

    /**
     * Gets the current time in milliseconds. Protected to allow mocking in tests.
     * 
     * @return Current time in milliseconds
     */
    protected long getCurrentTimeMillis() {
        return System.currentTimeMillis();
    }

    /**
     * Checks if the ServerProtect API is enabled.
     * 
     * @return True if the API is enabled
     */
    public boolean isEnabled() {
        return Config.getGlobal().API_ENABLED && (this.plugin == null || this.plugin.isEnabled());
    }

    /**
     * Logs a chat message for a player.
     * 
     * @param player
     *            The player who sent the message
     * @param message
     *            The chat message
     * @return True if the message was logged
     */
    public boolean logChat(Player player, String message) {
        return LoggingAPI.logChat(player, message);
    }

    /**
     * Logs a command executed by a player.
     * 
     * @param player
     *            The player who executed the command
     * @param command
     *            The command
     * @return True if the command was logged
     */
    public boolean logCommand(Player player, String command) {
        return LoggingAPI.logCommand(player, command);
    }

    /**
     * Logs an interaction by a user at a location.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @return True if the interaction was logged
     */
    public boolean logInteraction(String user, Location location) {
        return LoggingAPI.logInteraction(user, location);
    }

    /**
     * Logs a container transaction by a user at a location.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @return True if the transaction was logged
     */
    public boolean logContainerTransaction(String user, Location location) {
        return LoggingAPI.logContainerTransaction(user, location);
    }

    /**
     * Logs a container item transaction by a user at a location.
     *
     * @param user
     *            The username
     * @param location
     *            The container location
     * @param item
     *            The item moved
     * @param action
     *            The container action ("add" or "remove")
     * @return True if the transaction was logged
     */
    public boolean logContainerTransaction(String user, Location location, ItemStack item, String action) {
        return LoggingAPI.logContainerTransaction(user, location, item, action);
    }

    /**
     * Logs a world item transaction by a user at a location.
     *
     * @param user
     *            The username
     * @param location
     *            The transaction location
     * @param item
     *            The item involved
     * @param action
     *            The item transaction action name
     * @return True if the transaction was logged
     */
    public boolean logItemTransaction(String user, Location location, ItemStack item, String action) {
        return LoggingAPI.logItemTransaction(user, location, item, action);
    }

    /**
     * Logs a block placement by a user.
     * 
     * @param user
     *            The username
     * @param blockState
     *            The state of the block being placed
     * @return True if the placement was logged
     */
    public boolean logPlacement(String user, BlockState blockState) {
        return LoggingAPI.logPlacement(user, blockState);
    }

    /**
     * Logs a block placement by a user with a specific material and block data.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @param type
     *            The material type
     * @param blockData
     *            The block data
     * @return True if the placement was logged
     */
    public boolean logPlacement(String user, Location location, Material type, BlockData blockData) {
        return LoggingAPI.logPlacement(user, location, type, blockData);
    }

    /**
     * Logs a block placement by a user with specific block data.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @param blockData
     *            The block data
     * @return True if the placement was logged
     */
    public boolean logPlacement(String user, Location location, BlockData blockData) {
        return LoggingAPI.logPlacement(user, location, blockData);
    }

    /**
     * Logs a block placement by a user with a specific material and data value.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @param type
     *            The material type
     * @param data
     *            The data value
     * @return True if the placement was logged
     * @deprecated Use {@link #logPlacement(String, Location, Material, BlockData)} instead
     */
    @Deprecated
    public boolean logPlacement(String user, Location location, Material type, byte data) {
        return LoggingAPI.logPlacement(user, location, type, data);
    }

    /**
     * Logs a block removal by a user.
     * 
     * @param user
     *            The username
     * @param blockState
     *            The state of the block being removed
     * @return True if the removal was logged
     */
    public boolean logRemoval(String user, BlockState blockState) {
        return LoggingAPI.logRemoval(user, blockState);
    }

    /**
     * Logs a block removal by a user with a specific material and block data.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @param type
     *            The material type
     * @param blockData
     *            The block data
     * @return True if the removal was logged
     */
    public boolean logRemoval(String user, Location location, Material type, BlockData blockData) {
        return LoggingAPI.logRemoval(user, location, type, blockData);
    }

    /**
     * Logs a block removal by a user with specific block data.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @param blockData
     *            The block data
     * @return True if the removal was logged
     */
    public boolean logRemoval(String user, Location location, BlockData blockData) {
        return LoggingAPI.logRemoval(user, location, blockData);
    }

    /**
     * Logs a block removal by a user with a specific material and data value.
     * 
     * @param user
     *            The username
     * @param location
     *            The location
     * @param type
     *            The material type
     * @param data
     *            The data value
     * @return True if the removal was logged
     * @deprecated Use {@link #logRemoval(String, Location, Material, BlockData)} instead
     */
    @Deprecated
    public boolean logRemoval(String user, Location location, Material type, byte data) {
        return LoggingAPI.logRemoval(user, location, type, data);
    }

    /**
     * Parses lookup results into a ParseResult object.
     * 
     * @param results
     *            The results to parse
     * @return A ParseResult object containing the parsed data
     */
    public ParseResult parseResult(String[] results) {
        return new ParseResult(results);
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
    public List<String[]> performLookup(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!isEnabled()) {
            return null;
        }

        return LookupAPI.performLookup(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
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
    public List<String[]> performLookup(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        if (!isEnabled()) {
            return null;
        }

        return LookupAPI.performLookup(user, time, radius, location, restrict, exclude);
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
    public List<String[]> performPartialLookup(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation, int limitOffset, int limitCount) {
        if (!isEnabled()) {
            return null;
        }

        return LookupAPI.performPartialLookup(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation, limitOffset, limitCount);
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
    public List<String[]> performPartialLookup(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude, int limitOffset, int limitCount) {
        if (!isEnabled()) {
            return null;
        }

        return LookupAPI.performPartialLookup(user, time, radius, location, restrict, exclude, limitOffset, limitCount);
    }

    /**
     * Performs a database purge operation.
     * 
     * @param time
     *            Time in seconds for the purge operation
     */
    public void performPurge(int time) {
        if (time <= 0 || !isEnabled()) {
            return;
        }
        RollbackAPI.performPurge(time);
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
    public List<String[]> performRestore(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!isEnabled()) {
            return null;
        }

        return RollbackAPI.performRestore(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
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
    public List<String[]> performRestore(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        if (!isEnabled()) {
            return null;
        }

        return RollbackAPI.performRestore(user, time, radius, location, restrict, exclude);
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
    public List<String[]> performRollback(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!isEnabled()) {
            return null;
        }

        return RollbackAPI.performRollback(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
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
    public List<String[]> performRollback(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        if (!isEnabled()) {
            return null;
        }

        return RollbackAPI.performRollback(user, time, radius, location, restrict, exclude);
    }

    /**
     * Tests the API functionality.
     */
    public void testAPI() {
        Chat.console(Phrase.build(Phrase.API_TEST));
    }
}
