package net.serverprotect.api;

import java.util.Locale;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.Queue;
import net.serverprotect.database.Database;
import net.serverprotect.listener.player.InventoryChangeListener;
import net.serverprotect.model.item.ItemTransactionActions;
import net.serverprotect.paper.PaperAdapter;
import net.serverprotect.thread.Scheduler;
import net.serverprotect.utility.BlockUtils;

/**
 * Provides the logging methods of the ServerProtect API.
 */
public class LoggingAPI extends Queue {

    private LoggingAPI() {
        throw new IllegalStateException("API class");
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
    public static boolean logChat(Player player, String message) {
        if (!isEnabledForPlayer(player) || message == null || message.isBlank() || message.startsWith("/")) {
            return false;
        }

        String actor = player.getName();
        if (actor == null || actor.isBlank() || ConfigHandler.isBlacklisted(actor) || Consumer.isPersistenceHalted()) {
            return false;
        }

        return queuePlayerChat(player, message, System.currentTimeMillis() / 1000L, false);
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
    public static boolean logCommand(Player player, String command) {
        if (!isEnabledForPlayer(player) || command == null) {
            return false;
        }

        String content = command.trim();
        if (!content.startsWith("/")) {
            return false;
        }

        String actor = player.getName();
        if (actor == null || actor.isBlank() || ConfigHandler.isCommandBlacklisted(actor, content) || Consumer.isPersistenceHalted()) {
            return false;
        }

        Location location = player.getLocation();
        World world = location == null ? null : location.getWorld();
        if (world == null) {
            return false;
        }

        Config config = Config.getConfig(world);
        return config != null && config.PLAYER_COMMANDS
                && queuePlayerCommand(player, content, System.currentTimeMillis() / 1000L, location);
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
    public static boolean logInteraction(String user, Location location) {
        if (!isEnabled() || !isValidUserAndLocation(user, location)) {
            return false;
        }

        Block block = location.getBlock();
        queuePlayerInteraction(user, block.getLocation(), block.getType(), block.getBlockData().getAsString());
        return true;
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
    public static boolean logContainerTransaction(String user, Location location) {
        if (!isEnabled() || !isValidUserAndLocation(user, location)) {
            return false;
        }

        return InventoryChangeListener.inventoryTransaction(user, location, null);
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
    public static boolean logContainerTransaction(String user, Location location, ItemStack item, String action) {
        if (!isEnabled() || !isValidUserAndLocation(user, location) || !isValidTransactionItem(item) || Consumer.isPersistenceHalted()) {
            return false;
        }

        Material itemType = item.getType();
        if (ConfigHandler.isBlacklisted(user) || ConfigHandler.isFilterBlacklisted(user, getMaterialKey(itemType))) {
            return false;
        }

        Location clonedLocation = location.clone();
        Location capturedLocation = clonedLocation != null ? clonedLocation : location;
        ItemStack clonedItem = item.clone();
        ItemStack capturedItem = clonedItem != null ? clonedItem : item;
        int parsedAction = parseContainerAction(action);
        World world = capturedLocation.getWorld();
        if (ConfigHandler.isFolia && PaperAdapter.ADAPTER != null
                && !PaperAdapter.ADAPTER.isOwnedByCurrentRegion(world, capturedLocation.getBlockX() >> 4, capturedLocation.getBlockZ() >> 4)) {
            ServerProtect plugin = ServerProtect.getInstance();
            if (plugin == null || !plugin.isEnabled()) {
                return false;
            }
            Scheduler.runTask(plugin, () -> {
                if (isEnabled() && !Consumer.isPersistenceHalted()) {
                    queueContainerItemTransaction(user, capturedLocation, capturedItem, parsedAction);
                }
            }, capturedLocation);
            return true;
        }

        return queueContainerItemTransaction(user, capturedLocation, capturedItem, parsedAction);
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
    public static boolean logItemTransaction(String user, Location location, ItemStack item, String action) {
        if (!isEnabled() || !isValidUserAndLocation(user, location) || !isValidTransactionItem(item) || Consumer.isPersistenceHalted()) {
            return false;
        }

        Material itemType = item.getType();
        if (ConfigHandler.isBlacklisted(user) || ConfigHandler.isFilterBlacklisted(user, getMaterialKey(itemType))) {
            return false;
        }

        int parsedAction = ItemTransactionActions.parseAction(action);
        return queueSpecifiedItemTransaction(user, location, item, parsedAction);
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
    public static boolean logPlacement(String user, BlockState blockState) {
        if (!isEnabled() || !isValidUserAndBlockState(user, blockState)) {
            return false;
        }

        Queue.queueBlockPlace(user, blockState, blockState.getType(), null, blockState.getType(), -1, 0, blockState.getBlockData().getAsString());
        return true;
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
    public static boolean logPlacement(String user, Location location, Material type, BlockData blockData) {
        if (type == null || !isEnabled() || !isValidUserAndLocation(user, location)) {
            return false;
        }

        BlockState blockState = location.getBlock().getState();
        String blockDataString = blockData == null ? null : blockData.getAsString();
        Queue.queueBlockPlace(user, blockState, type, null, type, -1, 0, blockDataString);
        return true;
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
    public static boolean logPlacement(String user, Location location, BlockData blockData) {
        return blockData != null && logPlacement(user, location, blockData.getMaterial(), blockData);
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
    public static boolean logPlacement(String user, Location location, Material type, byte data) {
        if (type == null || !isEnabled() || !isValidUserAndLocation(user, location)) {
            return false;
        }

        Queue.queueBlockPlace(user, location.getBlock().getState(), type, null, type, data, 1, null);
        return true;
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
    public static boolean logRemoval(String user, BlockState blockState) {
        if (!isEnabled() || !isValidUserAndBlockState(user, blockState)) {
            return false;
        }

        Queue.queueBlockBreak(user, blockState, blockState.getType(), blockState.getBlockData().getAsString(), 0);
        return true;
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
    public static boolean logRemoval(String user, Location location, Material type, BlockData blockData) {
        if (type == null || !isEnabled() || !isValidUserAndLocation(user, location)) {
            return false;
        }

        String blockDataString = blockData == null ? null : blockData.getAsString();
        Block block = location.getBlock();
        if (block.getType() == type) {
            Database.containerBreakCheck(user, type, block, null, location);
        }
        Queue.queueBlockBreak(user, block.getState(), type, blockDataString, 0);
        return true;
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
    public static boolean logRemoval(String user, Location location, BlockData blockData) {
        return blockData != null && logRemoval(user, location, blockData.getMaterial(), blockData);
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
    public static boolean logRemoval(String user, Location location, Material type, byte data) {
        if (type == null || !type.isBlock() || !isEnabled() || !isValidUserAndLocation(user, location)) {
            return false;
        }

        Queue.queueBlockBreak(user, location.getBlock().getState(), type, type.createBlockData().getAsString(), data);
        return true;
    }

    private static boolean isEnabled() {
        ServerProtect plugin = ServerProtect.getInstance();
        return Config.getGlobal().API_ENABLED && (plugin == null || plugin.isEnabled());
    }

    /**
     * Helper method to check if the API is enabled and the player is not null.
     * 
     * @param player
     *            The player to check
     * @return True if the API is enabled and the player is not null
     */
    private static boolean isEnabledForPlayer(Player player) {
        return isEnabled() && player != null;
    }

    /**
     * Helper method to check if a user and location are valid.
     * 
     * @param user
     *            The username to check
     * @param location
     *            The location to check
     * @return True if the user and location are valid
     */
    private static boolean isValidUserAndLocation(String user, Location location) {
        if (user == null || user.isBlank() || location == null) {
            return false;
        }
        try {
            return location.getWorld() != null;
        }
        catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private static boolean isValidTransactionItem(ItemStack item) {
        if (item == null || item.getAmount() <= 0) {
            return false;
        }
        Material itemType = item.getType();
        return itemType != null && !BlockUtils.isAir(itemType);
    }

    private static String getMaterialKey(Material material) {
        return material.getKey() == null ? material.name() : material.getKey().toString();
    }

    private static int parseContainerAction(String action) {
        if (action == null) {
            return ItemTransactionActions.REMOVE;
        }
        String normalized = action.trim().toLowerCase(Locale.ROOT);
        return ("add".equals(normalized) || "container_add".equals(normalized))
                ? ItemTransactionActions.ADD
                : ItemTransactionActions.REMOVE;
    }

    private static boolean queueContainerItemTransaction(String user, Location location, ItemStack item, int action) {
        Block block = location.getBlock();
        Material containerType = block != null && block.getType() != null ? block.getType() : Material.CHEST;
        if (ConfigHandler.isBlacklisted(user) || ConfigHandler.isFilterBlacklisted(user, getMaterialKey(containerType))) {
            return false;
        }
        ItemStack[] empty = new ItemStack[0];
        ItemStack[] items = new ItemStack[] { item };
        InventoryChangeListener.flushCapturedContainerTransactions(location);
        return action == ItemTransactionActions.ADD
                ? tryQueueSpecifiedContainerTransaction(user, location, containerType, null, empty, items)
                : tryQueueSpecifiedContainerTransaction(user, location, containerType, null, items, empty);
    }

    private static boolean isValidUserAndBlockState(String user, BlockState blockState) {
        if (user == null || user.isBlank() || blockState == null) {
            return false;
        }
        try {
            return blockState.getWorld() != null;
        }
        catch (IllegalArgumentException | IllegalStateException ignored) {
            return false;
        }
    }
}
