package net.serverprotect;

import java.util.List;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.serverprotect.api.LookupOptions;
import net.serverprotect.api.core.ApiAccess;
import net.serverprotect.api.core.ApiLookupOperations;
import net.serverprotect.api.core.ApiMutationOperations;
import net.serverprotect.api.core.BlockActionQuery;
import net.serverprotect.api.result.BlockResult;
import net.serverprotect.api.result.ContainerResult;
import net.serverprotect.api.result.EntityResult;
import net.serverprotect.api.result.InventoryResult;
import net.serverprotect.api.result.ItemResult;
import net.serverprotect.api.result.MessageResult;
import net.serverprotect.api.result.SignResult;
import net.serverprotect.api.result.SessionResult;
import net.serverprotect.api.result.UsernameResult;

/**
 * The main API class for ServerProtect.
 * <p>
 * This class provides methods for interacting with the ServerProtect database,
 * including lookups, rollbacks, and logging operations. Implementation lives in
 * {@code net.serverprotect.api.core} and the existing per-domain API classes.
 */
public class ServerProtectAPI {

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
        return ApiAccess.API_VERSION;
    }

    /**
     * Performs a block lookup at the specified block.
     */
    public List<String[]> blockLookup(Block block, int time) {
        return ApiLookupOperations.blockLookup(this, block, time);
    }

    /**
     * Performs a typed block lookup at the specified block.
     */
    public List<BlockResult> blockLookup(Block block, LookupOptions options) {
        return ApiLookupOperations.blockLookup(this, block, options);
    }

    /**
     * Performs a typed lookup of block breaks, placements, and interactions using shared lookup options.
     */
    public List<BlockResult> blockLookup(LookupOptions options) {
        return ApiLookupOperations.blockLookup(this, options);
    }

    /**
     * Performs a typed lookup of entity spawn and kill events.
     */
    public List<EntityResult> entityLookup(LookupOptions options) {
        return ApiLookupOperations.entityLookup(this, options);
    }

    /**
     * Performs a lookup on the queue data for the specified block.
     */
    public List<String[]> queueLookup(Block block) {
        return ApiLookupOperations.queueLookup(block);
    }

    /**
     * Performs a container lookup at the specified location.
     */
    public List<ContainerResult> containerLookup(Location location, int time) {
        return ApiLookupOperations.containerLookup(this, location, time);
    }

    /**
     * Performs a container lookup with shared lookup options.
     */
    public List<ContainerResult> containerLookup(LookupOptions options) {
        return ApiLookupOperations.containerLookup(this, options);
    }

    /**
     * Performs a typed lookup on world item transactions.
     */
    public List<ItemResult> itemLookup(LookupOptions options) {
        return ApiLookupOperations.itemLookup(this, options);
    }

    /**
     * Performs a typed lookup on player inventory transactions.
     */
    public List<InventoryResult> inventoryLookup(LookupOptions options) {
        return ApiLookupOperations.inventoryLookup(this, options);
    }

    /**
     * Performs a lookup on session data for the specified user.
     */
    public List<String[]> sessionLookup(String user, int time) {
        return ApiLookupOperations.sessionLookup(user, time);
    }

    /**
     * Performs a typed lookup on session data.
     */
    public List<SessionResult> sessionLookup(LookupOptions options) {
        return ApiLookupOperations.sessionLookup(this, options);
    }

    /**
     * Performs a username history lookup for the specified user.
     */
    public List<UsernameResult> usernameLookup(String user, int time) {
        return ApiLookupOperations.usernameLookup(this, user, time);
    }

    /**
     * Performs a username history lookup with shared lookup options.
     */
    public List<UsernameResult> usernameLookup(LookupOptions options) {
        return ApiLookupOperations.usernameLookup(this, options);
    }

    /**
     * Performs a chat message lookup for the specified user.
     */
    public List<MessageResult> chatLookup(String user, int time) {
        return ApiLookupOperations.chatLookup(this, user, time);
    }

    /**
     * Performs a chat message lookup with shared lookup options.
     */
    public List<MessageResult> chatLookup(LookupOptions options) {
        return ApiLookupOperations.chatLookup(this, options);
    }

    /**
     * Performs a command lookup for the specified user.
     */
    public List<MessageResult> commandLookup(String user, int time) {
        return ApiLookupOperations.commandLookup(this, user, time);
    }

    /**
     * Performs a command lookup with shared lookup options.
     */
    public List<MessageResult> commandLookup(LookupOptions options) {
        return ApiLookupOperations.commandLookup(this, options);
    }

    /**
     * Performs a sign text lookup at the specified location.
     */
    public List<SignResult> signLookup(Location location, int time) {
        return ApiLookupOperations.signLookup(this, location, time);
    }

    /**
     * Performs a sign text lookup with shared lookup options.
     */
    public List<SignResult> signLookup(LookupOptions options) {
        return ApiLookupOperations.signLookup(this, options);
    }

    /**
     * Determines if a user has placed a block at the specified location.
     */
    public boolean hasPlaced(String user, Block block, int time, int offset) {
        return BlockActionQuery.hasPlaced(this, this::getCurrentTimeMillis, user, block, time, offset);
    }

    /**
     * Determines if a user has removed a block at the specified location.
     */
    public boolean hasRemoved(String user, Block block, int time, int offset) {
        return BlockActionQuery.hasRemoved(this, this::getCurrentTimeMillis, user, block, time, offset);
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
        return ApiAccess.isEnabled(plugin);
    }

    public boolean logChat(Player player, String message) {
        return ApiMutationOperations.logChat(player, message);
    }

    public boolean logCommand(Player player, String command) {
        return ApiMutationOperations.logCommand(player, command);
    }

    public boolean logInteraction(String user, Location location) {
        return ApiMutationOperations.logInteraction(user, location);
    }

    public boolean logContainerTransaction(String user, Location location) {
        return ApiMutationOperations.logContainerTransaction(user, location);
    }

    public boolean logContainerTransaction(String user, Location location, ItemStack item, String action) {
        return ApiMutationOperations.logContainerTransaction(user, location, item, action);
    }

    public boolean logItemTransaction(String user, Location location, ItemStack item, String action) {
        return ApiMutationOperations.logItemTransaction(user, location, item, action);
    }

    public boolean logPlacement(String user, BlockState blockState) {
        return ApiMutationOperations.logPlacement(user, blockState);
    }

    public boolean logPlacement(String user, Location location, Material type, BlockData blockData) {
        return ApiMutationOperations.logPlacement(user, location, type, blockData);
    }

    public boolean logPlacement(String user, Location location, BlockData blockData) {
        return ApiMutationOperations.logPlacement(user, location, blockData);
    }

    /**
     * @deprecated Use {@link #logPlacement(String, Location, Material, BlockData)} instead
     */
    @Deprecated
    public boolean logPlacement(String user, Location location, Material type, byte data) {
        return ApiMutationOperations.logPlacement(user, location, type, data);
    }

    public boolean logRemoval(String user, BlockState blockState) {
        return ApiMutationOperations.logRemoval(user, blockState);
    }

    public boolean logRemoval(String user, Location location, Material type, BlockData blockData) {
        return ApiMutationOperations.logRemoval(user, location, type, blockData);
    }

    public boolean logRemoval(String user, Location location, BlockData blockData) {
        return ApiMutationOperations.logRemoval(user, location, blockData);
    }

    /**
     * @deprecated Use {@link #logRemoval(String, Location, Material, BlockData)} instead
     */
    @Deprecated
    public boolean logRemoval(String user, Location location, Material type, byte data) {
        return ApiMutationOperations.logRemoval(user, location, type, data);
    }

    /**
     * Parses lookup results into a ParseResult object.
     */
    public ParseResult parseResult(String[] results) {
        return new ParseResult(results);
    }

    /**
     * Performs a lookup operation with various filters.
     */
    public List<String[]> performLookup(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        return ApiLookupOperations.performLookup(this, time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
    }

    /**
     * @deprecated Use {@link #performLookup(int, List, List, List, List, List, int, Location)} instead
     */
    @Deprecated
    public List<String[]> performLookup(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        return ApiLookupOperations.performLookup(this, user, time, radius, location, restrict, exclude);
    }

    /**
     * Performs a partial lookup operation with various filters and pagination support.
     */
    public List<String[]> performPartialLookup(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation, int limitOffset, int limitCount) {
        return ApiLookupOperations.performPartialLookup(this, time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation, limitOffset, limitCount);
    }

    /**
     * @deprecated Use {@link #performPartialLookup(int, List, List, List, List, List, int, Location, int, int)} instead
     */
    @Deprecated
    public List<String[]> performPartialLookup(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude, int limitOffset, int limitCount) {
        return ApiLookupOperations.performPartialLookup(this, user, time, radius, location, restrict, exclude, limitOffset, limitCount);
    }

    /**
     * Performs a database purge operation.
     */
    public void performPurge(int time) {
        ApiMutationOperations.performPurge(this, time);
    }

    /**
     * Performs a restore operation with various filters.
     */
    public List<String[]> performRestore(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        return ApiMutationOperations.performRestore(this, time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
    }

    /**
     * @deprecated Use {@link #performRestore(int, List, List, List, List, List, int, Location)} instead
     */
    @Deprecated
    public List<String[]> performRestore(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        return ApiMutationOperations.performRestore(this, user, time, radius, location, restrict, exclude);
    }

    /**
     * Performs a rollback operation with various filters.
     */
    public List<String[]> performRollback(int time, List<String> restrictUsers, List<String> excludeUsers, List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        return ApiMutationOperations.performRollback(this, time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
    }

    /**
     * @deprecated Use {@link #performRollback(int, List, List, List, List, List, int, Location)} instead
     */
    @Deprecated
    public List<String[]> performRollback(String user, int time, int radius, Location location, List<Object> restrict, List<Object> exclude) {
        return ApiMutationOperations.performRollback(this, user, time, radius, location, restrict, exclude);
    }

    /**
     * Tests the API functionality.
     */
    public void testAPI() {
        ApiMutationOperations.testAPI();
    }
}
