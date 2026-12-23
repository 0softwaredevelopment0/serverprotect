package net.serverprotect.utility;

import java.util.Map;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;

import net.serverprotect.utility.item.core.ContainerItemOperations;
import net.serverprotect.utility.item.core.GivableItemRegistry;
import net.serverprotect.utility.item.core.ItemByteDataSanitizer;
import net.serverprotect.utility.item.core.ItemStackSerializer;

/**
 * Facade for item, container and item metadata helpers. Implementation lives in
 * {@code net.serverprotect.utility.item.core}.
 */
public class ItemUtils {

    private ItemUtils() {
        throw new IllegalStateException("Utility class");
    }

    public static ItemStack getGivableItem(int id) {
        return GivableItemRegistry.getGivableItem(id);
    }

    public static Integer makeGivableItem(ItemStack item) {
        return GivableItemRegistry.makeGivableItem(item);
    }

    public static void mergeItems(Material material, ItemStack[] items) {
        ContainerItemOperations.mergeItems(material, items);
    }

    public static ItemStack[] getContainerState(ItemStack[] array) {
        return ContainerItemOperations.getContainerState(array);
    }

    public static ItemStack[] getSharedContainerState(ItemStack[] array, ItemStack[] previousState) {
        return ContainerItemOperations.getSharedContainerState(array, previousState);
    }

    public static boolean compareContainers(ItemStack[] oldContainer, ItemStack[] newContainer) {
        return ContainerItemOperations.compareContainers(oldContainer, newContainer);
    }

    public static boolean canAddContainer(ItemStack[] container, ItemStack item, int forceMaxStack) {
        return ContainerItemOperations.canAddContainer(container, item, forceMaxStack);
    }

    public static long insertIntoContainerSnapshot(ItemStack[] contents, ItemStack item, long remaining, int inventoryMaxStackSize) {
        return ContainerItemOperations.insertIntoContainerSnapshot(contents, item, remaining, inventoryMaxStackSize);
    }

    public static int getContainerStackLimit(ItemStack item, int inventoryMaxStackSize) {
        return ContainerItemOperations.getContainerStackLimit(item, inventoryMaxStackSize);
    }

    public static boolean isEmptyContainerSlot(ItemStack item) {
        return ContainerItemOperations.isEmptyContainerSlot(item);
    }

    public static int getPlayerArmorSlot(Material type) {
        return ContainerItemOperations.getPlayerArmorSlot(type);
    }

    public static int setPlayerArmor(PlayerInventory inventory, ItemStack itemStack) {
        return ContainerItemOperations.setPlayerArmor(inventory, itemStack);
    }

    public static ItemStack[] getArmorStandContents(EntityEquipment equipment) {
        return ContainerItemOperations.getArmorStandContents(equipment);
    }

    public static boolean isItemFrame(Material type) {
        return ContainerItemOperations.isItemFrame(type);
    }

    public static ItemStack[] getContainerContents(Material type, Object container, Location location) {
        return ContainerItemOperations.getContainerContents(type, container, location);
    }

    public static EntityEquipment getEntityEquipment(LivingEntity entity) {
        return ContainerItemOperations.getEntityEquipment(entity);
    }

    public static ItemStack[] getItemFrameItem(ItemFrame entity) {
        return ContainerItemOperations.getItemFrameItem(entity);
    }

    public static Material itemFilter(Material material, boolean blockTable) {
        return ContainerItemOperations.itemFilter(material, blockTable);
    }

    public static Material inventoryItemFilter(Material material, boolean blockTable) {
        return ContainerItemOperations.inventoryItemFilter(material, blockTable);
    }

    public static void updateInventory(org.bukkit.entity.Player player) {
        ContainerItemOperations.updateInventory(player);
    }

    public static byte[] convertByteData(Object data) {
        return ItemByteDataSanitizer.convertByteData(data);
    }

    public static ItemMeta deserializeItemMeta(Class<? extends ItemMeta> itemMetaClass, Map<String, Object> args) {
        return ItemStackSerializer.deserializeItemMeta(itemMetaClass, args);
    }

    public static ItemStack getItemStack(byte[] metadata, int type, int amount) {
        return ItemStackSerializer.getItemStack(metadata, type, amount);
    }

    public static net.serverprotect.database.rollback.RollbackUtil.ContainerItem decodeContainerItem(byte[] metadata, int type, int amount) {
        return ItemStackSerializer.decodeContainerItem(metadata, type, amount);
    }

    public static String getEnchantments(byte[] metadata, int type, int amount) {
        return ItemStackSerializer.getEnchantments(metadata, type, amount);
    }

    public static Map<Integer, Object> serializeItemStackLegacy(ItemStack itemStack, String faceData, int slot) {
        return ItemStackSerializer.serializeItemStackLegacy(itemStack, faceData, slot);
    }

    public static ItemStack unserializeItemStackLegacy(Object value) {
        return ItemStackSerializer.unserializeItemStackLegacy(value);
    }

    public static Map<String, Object> serializeItemStack(ItemStack itemStack, String faceData, int slot) {
        return ItemStackSerializer.serializeItemStack(itemStack, faceData, slot);
    }

    public static ItemStack unserializeItemStack(Object value) {
        return ItemStackSerializer.unserializeItemStack(value);
    }
}
