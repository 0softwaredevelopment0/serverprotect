package net.serverprotect.api.core;

import java.util.List;

import org.bukkit.Location;
import org.bukkit.block.Block;

import net.serverprotect.ServerProtectAPI;
import net.serverprotect.api.BlockAPI;
import net.serverprotect.api.EntityAPI;
import net.serverprotect.api.InventoryAPI;
import net.serverprotect.api.ItemAPI;
import net.serverprotect.api.LookupAPI;
import net.serverprotect.api.LookupOptions;
import net.serverprotect.api.MessageAPI;
import net.serverprotect.api.QueueLookup;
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

/**
 * Lookup operations exposed by {@code ServerProtectAPI}.
 */
public final class ApiLookupOperations {

    private ApiLookupOperations() {
        throw new IllegalStateException("Utility class");
    }

    public static List<String[]> blockLookup(ServerProtectAPI api, Block block, int time) {
        if (api.isEnabled()) {
            return BlockAPI.performLookup(block, time);
        }
        return null;
    }

    public static List<BlockResult> blockLookup(ServerProtectAPI api, Block block, LookupOptions options) {
        if (api.isEnabled()) {
            return BlockAPI.performLookup(block, options);
        }
        return null;
    }

    public static List<BlockResult> blockLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return BlockAPI.performLookup(options);
        }
        return null;
    }

    public static List<EntityResult> entityLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return EntityAPI.performLookup(options);
        }
        return null;
    }

    public static List<String[]> queueLookup(Block block) {
        return QueueLookup.performLookup(block);
    }

    public static List<ContainerResult> containerLookup(ServerProtectAPI api, Location location, int time) {
        if (api.isEnabled()) {
            return BlockAPI.performContainerLookup(location, time);
        }
        return null;
    }

    public static List<ContainerResult> containerLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return BlockAPI.performContainerLookup(options);
        }
        return null;
    }

    public static List<ItemResult> itemLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return ItemAPI.performLookup(options);
        }
        return null;
    }

    public static List<InventoryResult> inventoryLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return InventoryAPI.performLookup(options);
        }
        return null;
    }

    public static List<String[]> sessionLookup(String user, int time) {
        return SessionLookup.performLookup(user, time);
    }

    public static List<SessionResult> sessionLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return SessionLookup.performLookup(options);
        }
        return null;
    }

    public static List<UsernameResult> usernameLookup(ServerProtectAPI api, String user, int time) {
        if (api.isEnabled()) {
            return UsernameAPI.performLookup(user, time);
        }
        return null;
    }

    public static List<UsernameResult> usernameLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return UsernameAPI.performLookup(options);
        }
        return null;
    }

    public static List<MessageResult> chatLookup(ServerProtectAPI api, String user, int time) {
        if (api.isEnabled()) {
            return MessageAPI.performChatLookup(user, time);
        }
        return null;
    }

    public static List<MessageResult> chatLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return MessageAPI.performChatLookup(options);
        }
        return null;
    }

    public static List<MessageResult> commandLookup(ServerProtectAPI api, String user, int time) {
        if (api.isEnabled()) {
            return MessageAPI.performCommandLookup(user, time);
        }
        return null;
    }

    public static List<MessageResult> commandLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return MessageAPI.performCommandLookup(options);
        }
        return null;
    }

    public static List<SignResult> signLookup(ServerProtectAPI api, Location location, int time) {
        if (api.isEnabled()) {
            return SignAPI.performLookup(location, time);
        }
        return null;
    }

    public static List<SignResult> signLookup(ServerProtectAPI api, LookupOptions options) {
        if (api.isEnabled()) {
            return SignAPI.performLookup(options);
        }
        return null;
    }

    public static List<String[]> performLookup(ServerProtectAPI api, int time, List<String> restrictUsers, List<String> excludeUsers,
            List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation) {
        if (!api.isEnabled()) {
            return null;
        }

        return LookupAPI.performLookup(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation);
    }

    public static List<String[]> performLookup(ServerProtectAPI api, String user, int time, int radius, Location location,
            List<Object> restrict, List<Object> exclude) {
        if (!api.isEnabled()) {
            return null;
        }

        return LookupAPI.performLookup(user, time, radius, location, restrict, exclude);
    }

    public static List<String[]> performPartialLookup(ServerProtectAPI api, int time, List<String> restrictUsers, List<String> excludeUsers,
            List<Object> restrictBlocks, List<Object> excludeBlocks, List<Integer> actionList, int radius, Location radiusLocation,
            int limitOffset, int limitCount) {
        if (!api.isEnabled()) {
            return null;
        }

        return LookupAPI.performPartialLookup(time, restrictUsers, excludeUsers, restrictBlocks, excludeBlocks, actionList, radius, radiusLocation, limitOffset, limitCount);
    }

    public static List<String[]> performPartialLookup(ServerProtectAPI api, String user, int time, int radius, Location location,
            List<Object> restrict, List<Object> exclude, int limitOffset, int limitCount) {
        if (!api.isEnabled()) {
            return null;
        }

        return LookupAPI.performPartialLookup(user, time, radius, location, restrict, exclude, limitOffset, limitCount);
    }
}
