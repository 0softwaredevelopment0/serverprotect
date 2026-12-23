package net.serverprotect.api.core;

import java.util.List;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.serverprotect.ServerProtectAPI;
import net.serverprotect.api.LoggingAPI;
import net.serverprotect.api.RollbackAPI;
import net.serverprotect.language.Phrase;
import net.serverprotect.utility.Chat;

/**
 * Logging, purge, restore, rollback and test operations exposed by
 * {@code ServerProtectAPI}.
 */
public final class ApiMutationOperations {

    private ApiMutationOperations() {
        throw new IllegalStateException("Utility class");
    }

    public static boolean logChat(Player player, String message) {
        return LoggingAPI.logChat(player, message);
    }

    public static boolean logCommand(Player player, String command) {
        return LoggingAPI.logCommand(player, command);
    }

    public static boolean logInteraction(String user, Location location) {
        return LoggingAPI.logInteraction(user, location);
    }

    public static boolean logContainerTransaction(String user, Location location) {
        return LoggingAPI.logContainerTransaction(user, location);
    }

    public static boolean logContainerTransaction(String user, Location location, ItemStack item, String action) {
        return LoggingAPI.logContainerTransaction(user, location, item, action);
    }

    public static boolean logItemTransaction(String user, Location location, ItemStack item, String action) {
        return LoggingAPI.logItemTransaction(user, location, item, action);
    }

    public static boolean logPlacement(String user, BlockState blockState) {
        return LoggingAPI.logPlacement(user, blockState);
    }

    public static boolean logPlacement(String user, Location location, Material type, BlockData blockData) {
        return LoggingAPI.logPlacement(user, location, type, blockData);
    }

    public static boolean logPlacement(String user, Location location, BlockData blockData) {
        return LoggingAPI.logPlacement(user, location, blockData);
    }

    @Deprecated
    public static boolean logPlacement(String user, Location location, Material type, byte data) {
        return LoggingAPI.logPlacement(user, location, type, data);
    }

    public static boolean logRemoval(String user, BlockState blockState) {
        return LoggingAPI.logRemoval(user, blockState);
    }

    public static boolean logRemoval(String user, Location location, Material type, BlockData blockData) {
        return LoggingAPI.logRemoval(user, location, type, blockData);
    }

    public static boolean logRemoval(String user, Location location, BlockData blockData) {
        return LoggingAPI.logRemoval(user, location, blockData);
    }

    @Deprecated
    public static boolean logRemoval(String user, Location location, Material type, byte data) {
        return LoggingAPI.logRemoval(user, location, type, data);
    }

    public static void performPurge(ServerProtectAPI api, int time) {
        if (time <= 0 || !api.isEnabled()) {
            return;
        }
        RollbackAPI.performPurge(time);
    }

    public static List<String[]> performRestore(ServerProtectAPI api, int time, List<String> restrictUsers, List<String> excludeUsers,
            List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!api.isEnabled()) {
            return null;
        }

        return RollbackAPI.performRestore(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
    }

    public static List<String[]> performRestore(ServerProtectAPI api, String user, int time, int radius, Location location,
            List<Object> restrict, List<Object> exclude) {
        if (!api.isEnabled()) {
            return null;
        }

        return RollbackAPI.performRestore(user, time, radius, location, restrict, exclude);
    }

    public static List<String[]> performRollback(ServerProtectAPI api, int time, List<String> restrictUsers, List<String> excludeUsers,
            List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!api.isEnabled()) {
            return null;
        }

        return RollbackAPI.performRollback(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
    }

    public static List<String[]> performRollback(ServerProtectAPI api, String user, int time, int radius, Location location,
            List<Object> restrict, List<Object> exclude) {
        if (!api.isEnabled()) {
            return null;
        }

        return RollbackAPI.performRollback(user, time, radius, location, restrict, exclude);
    }

    public static void testAPI() {
        Chat.console(Phrase.build(Phrase.API_TEST));
    }
}
