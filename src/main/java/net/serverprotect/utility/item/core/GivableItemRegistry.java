package net.serverprotect.utility.item.core;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import org.bukkit.inventory.ItemStack;

/**
 * Bounded LRU registry mapping in-memory item snapshots to givable item IDs.
 */
public final class GivableItemRegistry {

    private static final int MAX_GIVABLE_ITEMS = 4096;
    private static final Map<Integer, ItemStack> GIVABLE_ITEMS = new LinkedHashMap<>(16, 0.75f, true);
    private static final Map<ItemStack, Integer> GIVABLE_ITEM_IDS = new HashMap<>();
    private static long nextGivableItemId = 1L;

    private GivableItemRegistry() {
        throw new IllegalStateException("Utility class");
    }

    public static synchronized ItemStack getGivableItem(int id) {
        ItemStack item = GIVABLE_ITEMS.get(id);
        return item == null ? null : item.clone();
    }

    public static synchronized Integer makeGivableItem(ItemStack item) {
        if (item == null) {
            return null;
        }

        ItemStack snapshot = item.clone();
        Integer id = GIVABLE_ITEM_IDS.get(snapshot);
        if (id != null) {
            GIVABLE_ITEMS.get(id);
            return id;
        }
        if (nextGivableItemId > Integer.MAX_VALUE) {
            return null;
        }

        id = (int) nextGivableItemId++;
        GIVABLE_ITEMS.put(id, snapshot);
        GIVABLE_ITEM_IDS.put(snapshot, id);
        if (GIVABLE_ITEMS.size() > MAX_GIVABLE_ITEMS) {
            Iterator<Map.Entry<Integer, ItemStack>> iterator = GIVABLE_ITEMS.entrySet().iterator();
            GIVABLE_ITEM_IDS.remove(iterator.next().getValue());
            iterator.remove();
        }
        return id;
    }
}
