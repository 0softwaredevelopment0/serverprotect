package net.serverprotect.api.core;

import java.util.List;
import java.util.function.LongSupplier;

import org.bukkit.block.Block;

import net.serverprotect.ServerProtectAPI;
import net.serverprotect.model.action.LookupActions;

/**
 * Block placement and removal checks backed by block lookups.
 */
public final class BlockActionQuery {

    private BlockActionQuery() {
        throw new IllegalStateException("Utility class");
    }

    public static boolean hasPlaced(ServerProtectAPI api, LongSupplier clock, String user, Block block, int time, int offset) {
        return hasBlockAction(api, clock, user, block, time, offset, LookupActions.BLOCK_PLACE);
    }

    public static boolean hasRemoved(ServerProtectAPI api, LongSupplier clock, String user, Block block, int time, int offset) {
        return hasBlockAction(api, clock, user, block, time, offset, LookupActions.BLOCK_BREAK);
    }

    private static boolean hasBlockAction(ServerProtectAPI api, LongSupplier clock, String user, Block block, int time, int offset, int action) {
        if (!api.isEnabled() || user == null || user.isBlank() || block == null) {
            return false;
        }

        long timestamp = clock.getAsLong();
        long offsetTime = timestamp - offset * 1000L;
        List<String[]> check = api.blockLookup(block, time);
        if (check == null) {
            return false;
        }

        for (String[] value : check) {
            ServerProtectAPI.ParseResult result = api.parseResult(value);
            if (user.equalsIgnoreCase(result.getPlayer()) && result.getActionId() == action && result.getTimestamp() <= offsetTime) {
                return true;
            }
        }

        return false;
    }
}
