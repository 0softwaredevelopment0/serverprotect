package net.serverprotect.utility.item.core;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.utility.BlockUtils;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.MaterialUtils;
import net.serverprotect.utility.StringUtils;
import net.serverprotect.utility.serialize.ItemMetaHandler;

/**
 * Item stack, metadata and legacy container item serialization helpers.
 */
public final class ItemStackSerializer {

    private ItemStackSerializer() {
        throw new IllegalStateException("Utility class");
    }

    public static ItemMeta deserializeItemMeta(Class<? extends ItemMeta> itemMetaClass, Map<String, Object> args) {
        try {
            org.bukkit.configuration.serialization.DelegateDeserialization delegate = itemMetaClass.getAnnotation(org.bukkit.configuration.serialization.DelegateDeserialization.class);
            Class<? extends org.bukkit.configuration.serialization.ConfigurationSerializable> targetClass = delegate != null ? delegate.value() : itemMetaClass;
            return (ItemMeta) org.bukkit.configuration.serialization.ConfigurationSerialization.deserializeObject(args, targetClass);
        }
        catch (Exception e) { // only print exception on development branch
            ErrorReporter.report(e, ConfigHandler.EDITION_BRANCH.contains("-dev"));
        }

        return null;
    }

    public static ItemStack getItemStack(byte[] metadata, int type, int amount) {
        if (metadata == null || amount <= 0) {
            return null;
        }

        Material material = MaterialUtils.getType(type);
        if (material == null || BlockUtils.isAir(material) || !material.isItem()) {
            return null;
        }

        ItemStack item = new ItemStack(material, amount);
        return (ItemStack) net.serverprotect.database.rollback.Rollback.populateItemStack(item, metadata)[2];
    }

    public static net.serverprotect.database.rollback.RollbackUtil.ContainerItem decodeContainerItem(byte[] metadata, int type, int amount) {
        if (metadata == null || metadata.length == 0 || amount <= 0) {
            return null;
        }

        Material material = MaterialUtils.getType(type);
        if (material == null || BlockUtils.isAir(material) || !material.isItem()) {
            return null;
        }

        ItemStack item = new ItemStack(material, amount);
        return net.serverprotect.database.rollback.RollbackUtil.decodeContainerItem(item, metadata);
    }

    public static String getEnchantments(byte[] metadata, int type, int amount) {
        ItemStack item = getItemStack(metadata, type, amount);
        if (item == null || !item.hasItemMeta()) {
            return "";
        }

        ItemMeta itemMeta = item.getItemMeta();
        if (itemMeta == null) {
            return "";
        }

        boolean customName = itemMeta.hasDisplayName();
        String displayName = customName ? itemMeta.getDisplayName() : BukkitAdapter.ADAPTER.getItemName(itemMeta);
        List<String> enchantments = ItemMetaHandler.getEnchantments(itemMeta);
        if (displayName.isEmpty() && enchantments.isEmpty()) {
            return "";
        }

        StringBuilder message = new StringBuilder(enchantments.isEmpty() ? Color.WHITE : Color.AQUA);
        if (displayName.isEmpty()) {
            displayName = StringUtils.capitalize(item.getType().name().replace("_", " "), true);
        }
        else if (customName) {
            message.append(Color.ITALIC);
        }
        message.append(displayName).append(Color.GREY);

        for (String enchantment : enchantments) {
            message.append('\n').append(enchantment);
        }
        return message.toString();
    }

    public static Map<Integer, Object> serializeItemStackLegacy(ItemStack itemStack, String faceData, int slot) {
        Map<Integer, Object> result = new HashMap<>();
        Map<String, Object> itemMap = serializeItemStack(itemStack, faceData, slot);
        if (itemMap.size() > 1) {
            result.put(0, itemMap.get("0"));
            result.put(1, itemMap.get("1"));
        }

        return result;
    }

    public static ItemStack unserializeItemStackLegacy(Object value) {
        ItemStack result = null;
        if (value instanceof Map) {
            Map<String, Object> newMap = new HashMap<>();
            @SuppressWarnings("unchecked")
            Map<Integer, Object> itemMap = (Map<Integer, Object>) value;
            newMap.put("0", itemMap.get(0));
            newMap.put("1", itemMap.get(1));
            result = unserializeItemStack(newMap);
        }

        return result;
    }

    public static Map<String, Object> serializeItemStack(ItemStack itemStack, String faceData, int slot) {
        Map<String, Object> itemMap = new HashMap<>();
        if (itemStack != null && !itemStack.getType().equals(Material.AIR)) {
            ItemStack item = itemStack.clone();
            List<List<Map<String, Object>>> metadata = ItemMetaHandler.serialize(item, null, faceData, slot);
            item.setItemMeta(null);
            itemMap.put("0", item.serialize());
            itemMap.put("1", metadata);
        }

        return itemMap;
    }

    public static ItemStack unserializeItemStack(Object value) {
        if (!(value instanceof Map)) {
            return null;
        }

        Map<?, ?> itemMap = (Map<?, ?>) value;
        Object stackData = itemMap.get("0");
        if (!(stackData instanceof Map) || ((Map<?, ?>) stackData).isEmpty()) {
            return null;
        }

        @SuppressWarnings("unchecked")
        ItemStack item = ItemStack.deserialize((Map<String, Object>) stackData);
        Object metadata = itemMap.get("1");
        return metadata instanceof List ? (ItemStack) net.serverprotect.database.rollback.Rollback.populateItemStack(item, metadata)[2] : item;
    }
}
