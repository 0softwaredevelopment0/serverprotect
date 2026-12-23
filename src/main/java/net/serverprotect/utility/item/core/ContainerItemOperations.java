package net.serverprotect.utility.item.core;

import java.util.Arrays;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.config.Config;
import net.serverprotect.model.BlockGroup;
import net.serverprotect.utility.BlockUtils;
import net.serverprotect.utility.ErrorReporter;

/**
 * Container, inventory, armor and item-frame helpers.
 */
public final class ContainerItemOperations {

    private ContainerItemOperations() {
        throw new IllegalStateException("Utility class");
    }

    public static void mergeItems(Material material, ItemStack[] items) {
        if (material != null && (material.equals(Material.ARMOR_STAND) || BukkitAdapter.ADAPTER.isItemFrame(material))) {
            return;
        }
        try {
            int c1 = 0;
            for (ItemStack o1 : items) {
                if (o1 != null && o1.getAmount() > 0) {
                    int c2 = 0;
                    for (ItemStack o2 : items) {
                        if (o2 != null && c2 > c1 && o1.isSimilar(o2) && !BlockUtils.isAir(o1.getType())) { // Ignores amount
                            int namount = o1.getAmount() + o2.getAmount();
                            o1.setAmount(namount);
                            o2.setAmount(0);
                        }
                        c2++;
                    }
                }
                c1++;
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }

    public static ItemStack[] getContainerState(ItemStack[] array) {
        ItemStack[] result = array == null ? null : array.clone();
        if (result == null) {
            return result;
        }

        int count = 0;
        for (ItemStack itemStack : array) {
            ItemStack clonedItem = null;
            if (itemStack != null) {
                clonedItem = itemStack.clone();
                if (clonedItem == null) {
                    clonedItem = itemStack;
                }
            }
            result[count] = clonedItem;
            count++;
        }

        return result;
    }

    public static ItemStack[] getSharedContainerState(ItemStack[] array, ItemStack[] previousState) {
        if (array == null) {
            return null;
        }
        if (previousState == null || previousState.length != array.length) {
            return getContainerState(array);
        }

        ItemStack[] result = new ItemStack[array.length];
        boolean unchanged = true;
        for (int i = 0; i < array.length; i++) {
            ItemStack itemStack = array[i];
            ItemStack previousItem = previousState[i];
            if (itemStack == null ? previousItem == null : itemStack.equals(previousItem)) {
                result[i] = previousItem;
            }
            else {
                result[i] = itemStack == null ? null : itemStack.clone();
                unchanged = false;
            }
        }

        return unchanged ? previousState : result;
    }

    /* return true if ItemStack[] contents are identical */
    public static boolean compareContainers(ItemStack[] oldContainer, ItemStack[] newContainer) {
        if (oldContainer.length != newContainer.length) {
            return false;
        }

        for (int i = 0; i < oldContainer.length; i++) {
            ItemStack oldItem = oldContainer[i];
            ItemStack newItem = newContainer[i];

            if (oldItem == null && newItem == null) {
                continue;
            }

            if (oldItem == null || !oldItem.equals(newItem)) {
                return false;
            }
        }

        return true;
    }

    /* return true if item can be added to container */
    public static boolean canAddContainer(ItemStack[] container, ItemStack item, int forceMaxStack) {
        for (ItemStack containerItem : container) {
            if (isEmptyContainerSlot(containerItem) || containerItem.isSimilar(item) && containerItem.getAmount() < getContainerStackLimit(containerItem, forceMaxStack)) {
                return true;
            }
        }

        return false;
    }

    public static long insertIntoContainerSnapshot(ItemStack[] contents, ItemStack item, long remaining, int inventoryMaxStackSize) {
        for (int slot = 0; slot < contents.length && remaining > 0; slot++) {
            ItemStack existing = contents[slot];
            if (isEmptyContainerSlot(existing) || !existing.isSimilar(item)) {
                continue;
            }

            int amount = existing.getAmount();
            int capacity = getContainerStackLimit(existing, inventoryMaxStackSize) - amount;
            if (capacity > 0) {
                int added = (int) Math.min(remaining, capacity);
                ItemStack updated = existing.clone();
                updated.setAmount(amount + added);
                contents[slot] = updated;
                remaining -= added;
            }
        }
        if (remaining <= 0) {
            return remaining;
        }

        int stackLimit = getContainerStackLimit(item, inventoryMaxStackSize);
        for (int slot = 0; slot < contents.length && remaining > 0; slot++) {
            if (isEmptyContainerSlot(contents[slot])) {
                int added = (int) Math.min(remaining, stackLimit);
                ItemStack inserted = item.clone();
                inserted.setAmount(added);
                contents[slot] = inserted;
                remaining -= added;
            }
        }
        return remaining;
    }

    public static int getContainerStackLimit(ItemStack item, int inventoryMaxStackSize) {
        int stackLimit = item.getMaxStackSize();
        if (inventoryMaxStackSize > 0 && (inventoryMaxStackSize < stackLimit || stackLimit <= 0)) {
            return inventoryMaxStackSize;
        }
        return Math.max(1, stackLimit);
    }

    public static boolean isEmptyContainerSlot(ItemStack item) {
        return item == null || BlockUtils.isAir(item.getType()) || item.getAmount() <= 0;
    }

    public static int getPlayerArmorSlot(Material type) {
        String itemName = type.name();
        if (itemName.endsWith("_HELMET") || itemName.endsWith("_HEAD") || itemName.endsWith("_SKULL") || itemName.endsWith("_PUMPKIN")) {
            return 3;
        }
        if (type == Material.ELYTRA || itemName.endsWith("_CHESTPLATE")) {
            return 2;
        }
        if (itemName.endsWith("_LEGGINGS")) {
            return 1;
        }
        if (itemName.endsWith("_BOOTS")) {
            return 0;
        }
        return -1;
    }

    public static int setPlayerArmor(PlayerInventory inventory, ItemStack itemStack) {
        int slot = getPlayerArmorSlot(itemStack.getType());
        if (slot == 3 && isEmptyContainerSlot(inventory.getHelmet())) {
            inventory.setHelmet(itemStack);
            return 3;
        }
        else if (slot == 2 && isEmptyContainerSlot(inventory.getChestplate())) {
            inventory.setChestplate(itemStack);
            return 2;
        }
        else if (slot == 1 && isEmptyContainerSlot(inventory.getLeggings())) {
            inventory.setLeggings(itemStack);
            return 1;
        }
        else if (slot == 0 && isEmptyContainerSlot(inventory.getBoots())) {
            inventory.setBoots(itemStack);
            return 0;
        }

        return -1;
    }

    public static ItemStack[] getArmorStandContents(EntityEquipment equipment) {
        ItemStack[] contents = new ItemStack[6];
        if (equipment != null) {
            // 0: BOOTS, 1: LEGGINGS, 2: CHESTPLATE, 3: HELMET
            ItemStack[] armorContent = equipment.getArmorContents();
            System.arraycopy(armorContent, 0, contents, 0, 4);
            contents[4] = equipment.getItemInMainHand();
            contents[5] = equipment.getItemInOffHand();
        }
        else {
            Arrays.fill(contents, new ItemStack(Material.AIR));
        }

        return contents;
    }

    public static boolean isItemFrame(Material type) {
        if (type == null) {
            return false;
        }
        return BukkitAdapter.ADAPTER != null
                ? BukkitAdapter.ADAPTER.isItemFrame(type)
                : (type == Material.ITEM_FRAME || "GLOW_ITEM_FRAME".equals(type.name()));
    }

    public static ItemStack[] getContainerContents(Material type, Object container, Location location) {
        if (type == null || location == null) {
            return null;
        }

        boolean itemFrame = isItemFrame(type);
        if (!itemFrame && !BlockGroup.CONTAINERS.contains(type)) {
            return null;
        }

        boolean armorStand = type == Material.ARMOR_STAND;
        Config config = Config.getConfig(location.getWorld());
        if (config == null || !((armorStand || itemFrame) ? config.ITEM_TRANSACTIONS : config.CONTAINER_TRANSACTIONS)) {
            return null;
        }
        ItemStack[] contents = null;
        try {
            if (armorStand) {
                if (container instanceof LivingEntity) {
                    EntityEquipment equipment = getEntityEquipment((LivingEntity) container);
                    if (equipment != null) {
                        contents = getArmorStandContents(equipment);
                    }
                }
            }
            else if (itemFrame) {
                if (container instanceof ItemFrame) {
                    contents = getItemFrameItem((ItemFrame) container);
                }
            }
            else {
                Block block = container == null ? location.getBlock() : (Block) container;
                if (type == Material.JUKEBOX) {
                    org.bukkit.block.Jukebox blockState = (org.bukkit.block.Jukebox) block.getState();
                    contents = BlockUtils.getJukeboxItem(blockState);
                }
                else {
                    Inventory inventory = BlockUtils.getContainerInventory(block.getState(), true);
                    if (inventory != null) {
                        contents = inventory.getContents();
                    }
                }
            }

            if (contents != null && (armorStand || itemFrame)) {
                for (ItemStack item : contents) {
                    if (!isEmptyContainerSlot(item)) {
                        return getContainerState(contents);
                    }
                }
                return null;
            }

            return getContainerState(contents);
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            return null;
        }
    }

    public static EntityEquipment getEntityEquipment(LivingEntity entity) {
        EntityEquipment equipment = null;
        try {
            equipment = entity.getEquipment();
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
        return equipment;
    }

    public static ItemStack[] getItemFrameItem(ItemFrame entity) {
        ItemStack[] contents = null;
        try {
            contents = new ItemStack[] { entity.getItem() };
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
        return contents;
    }

    public static Material itemFilter(Material material, boolean blockTable) {
        if (material == null || (!blockTable && material.isItem())) {
            return material;
        }

        if (BukkitAdapter.ADAPTER != null) {
            material = BukkitAdapter.ADAPTER.getPlantSeeds(material);
        }
        if (material.name().contains("WALL_")) {
            Material baseMaterial = Material.getMaterial(material.name().replace("WALL_", ""));
            if (baseMaterial != null) {
                material = baseMaterial;
            }
        }

        return material;
    }

    public static Material inventoryItemFilter(Material material, boolean blockTable) {
        material = itemFilter(material, blockTable);
        if (material == null || BlockUtils.isAir(material) || "AIR".equals(material.name()) || "CAVE_AIR".equals(material.name()) || "VOID_AIR".equals(material.name())) {
            return null;
        }

        if (material == Material.LAVA) {
            return Material.LAVA_BUCKET;
        }

        if (material == Material.WATER) {
            return Material.WATER_BUCKET;
        }

        if (material.name().equals("POWDER_SNOW")) {
            return Material.getMaterial("POWDER_SNOW_BUCKET");
        }

        return material.isItem() ? material : null;
    }

    public static void updateInventory(org.bukkit.entity.Player player) {
        player.updateInventory();
    }
}
