package net.serverprotect.utility.entity.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.OfflinePlayer;
import org.bukkit.attribute.Attributable;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Horse.Style;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Tameable;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;

import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.rollback.Rollback;
import net.serverprotect.paper.PaperAdapter;
import net.serverprotect.utility.AttributeUtils;
import net.serverprotect.utility.ItemUtils;

/**
 * Restores age, ownership, horse, villager recipe and attribute metadata on
 * spawned or revived entities.
 */
public final class EntityMetadataRestorer {

    private EntityMetadataRestorer() {
    }

    public static void restoreAge(Ageable entity, List<?> values) {
        Object age = EntityValueCoercion.valueAt(values, 0);
        Object ageLock = EntityValueCoercion.valueAt(values, 1);
        Object adult = EntityValueCoercion.valueAt(values, 2);
        Object breed = EntityValueCoercion.valueAt(values, 3);
        Object health = EntityValueCoercion.valueAt(values, 4);
        if (ageLock instanceof Boolean) {
            entity.setAgeLock((Boolean) ageLock);
        }
        if (!(age instanceof Number) && adult instanceof Boolean) {
            if ((Boolean) adult) {
                entity.setAdult();
            }
            else {
                entity.setBaby();
            }
        }
        if (breed instanceof Boolean) {
            entity.setBreed((Boolean) breed);
        }
        if (age instanceof Number) {
            entity.setAge(((Number) age).intValue());
        }
        if (health instanceof Number) {
            entity.setMaxHealth(((Number) health).doubleValue());
        }
    }

    public static void restoreTameable(Tameable entity, List<?> values) {
        Object tamed = EntityValueCoercion.valueAt(values, 0);
        if (tamed instanceof Boolean) {
            entity.setTamed((Boolean) tamed);
        }
        Object uuid = EntityValueCoercion.valueAt(values, 2);
        if (uuid instanceof String) {
            OfflinePlayer owner = EntityValueCoercion.offlineOwner((String) uuid);
            if (owner != null) {
                entity.setOwner(owner);
                return;
            }
        }
        Object name = EntityValueCoercion.valueAt(values, 1);
        if (name instanceof String && !((String) name).isBlank()) {
            OfflinePlayer owner = Bukkit.getPlayerExact((String) name);
            if (owner == null) {
                owner = EntityValueCoercion.offlineOwner(ConfigHandler.uuidCache.get(((String) name).toLowerCase(Locale.ROOT)));
            }
            if (owner != null) {
                entity.setOwner(owner);
            }
        }
    }

    public static void restoreCarriedBlock(Enderman entity, String data) {
        try {
            entity.setCarriedBlock(Bukkit.createBlockData(data));
        }
        catch (IllegalArgumentException ignored) {
        }
    }

    public static void restoreHorse(AbstractHorse entity, List<?> values) {
        Object max = EntityValueCoercion.valueAt(values, 4);
        if (max instanceof Number && ((Number) max).intValue() > 0) {
            entity.setMaxDomestication(((Number) max).intValue());
        }
        Object domestication = EntityValueCoercion.valueAt(values, 2);
        if (domestication instanceof Number) {
            entity.setDomestication(((Number) domestication).intValue());
        }
        Object jump = EntityValueCoercion.valueAt(values, 3);
        if (jump instanceof Number) {
            entity.setJumpStrength(((Number) jump).doubleValue());
        }
        ItemStack saddle = restoreEquipment(EntityValueCoercion.valueAt(values, entity instanceof Horse ? 8 : 6));
        if (saddle != null) {
            entity.getInventory().setSaddle(saddle);
        }
        if (entity instanceof Horse) {
            Horse horse = (Horse) entity;
            Horse.Color color = EntityValueCoercion.enumValue(Horse.Color.class, EntityValueCoercion.preferredValue(values, 9, 1));
            if (color != null) {
                horse.setColor(color);
            }
            Style style = EntityValueCoercion.enumValue(Style.class, EntityValueCoercion.preferredValue(values, 10, 5));
            if (style != null) {
                horse.setStyle(style);
            }
            ItemStack armor = restoreEquipment(EntityValueCoercion.valueAt(values, 11));
            Object colorData = EntityValueCoercion.valueAt(values, 12);
            if (armor != null && colorData instanceof Map<?, ?>) {
                @SuppressWarnings("unchecked")
                Map<String, Object> legacyColor = (Map<String, Object>) colorData;
                ItemMeta meta = armor.getItemMeta();
                if (meta instanceof LeatherArmorMeta) {
                    ((LeatherArmorMeta) meta).setColor(Color.deserialize(legacyColor));
                    armor.setItemMeta(meta);
                }
            }
            if (armor != null) {
                horse.getInventory().setArmor(armor);
            }
        }
        else if (entity instanceof ChestedHorse) {
            Object chest = EntityValueCoercion.preferredValue(values, 7, 0);
            if (chest instanceof Boolean) {
                ((ChestedHorse) entity).setCarryingChest((Boolean) chest);
            }
            if (entity instanceof Llama) {
                Llama llama = (Llama) entity;
                ItemStack decor = restoreEquipment(EntityValueCoercion.valueAt(values, 8));
                if (decor != null) {
                    llama.getInventory().setDecor(decor);
                }
                Llama.Color color = EntityValueCoercion.enumValue(Llama.Color.class, EntityValueCoercion.valueAt(values, 9));
                if (color != null) {
                    llama.setColor(color);
                }
            }
        }
    }

    private static ItemStack restoreEquipment(Object data) {
        if (!(data instanceof Map<?, ?>) || ((Map<?, ?>) data).isEmpty()) {
            return null;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> item = (Map<String, Object>) data;
        try {
            return item.containsKey("0") ? ItemUtils.unserializeItemStack(item) : ItemStack.deserialize(item);
        }
        catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static Long baselineBits(List<Object> list) {
        if (list.size() <= net.serverprotect.utility.entity.EntityUtil.ATTRIBUTE_FORMAT_INDEX + 1) {
            return null;
        }
        Object format = list.get(net.serverprotect.utility.entity.EntityUtil.ATTRIBUTE_FORMAT_INDEX);
        Object bits = list.get(net.serverprotect.utility.entity.EntityUtil.ATTRIBUTE_FORMAT_INDEX + 1);
        if (format instanceof Number
                && ((Number) format).intValue() == net.serverprotect.utility.entity.EntityUtil.BASELINE_ATTRIBUTES
                && bits instanceof Long) {
            return (Long) bits;
        }
        return null;
    }

    public static void restoreAttributes(Attributable attributable, List<Object> attributes) {
        if (attributes == null) {
            return;
        }
        for (Object value : attributes) {
            if (!(value instanceof List<?>)) {
                continue;
            }
            List<?> attributeData = (List<?>) value;
            if (attributeData.size() < 2 || !(attributeData.get(1) instanceof Number)) {
                continue;
            }
            Attribute attribute;
            try {
                attribute = AttributeUtils.resolve(attributeData.get(0));
            }
            catch (IllegalArgumentException exception) {
                continue;
            }

            AttributeInstance entityAttribute = attributable.getAttribute(attribute);
            if (entityAttribute == null) {
                continue;
            }

            entityAttribute.setBaseValue(((Number) attributeData.get(1)).doubleValue());
            for (AttributeModifier modifier : new ArrayList<>(entityAttribute.getModifiers())) {
                entityAttribute.removeModifier(modifier);
            }
            if (attributeData.size() > 2 && attributeData.get(2) instanceof List<?>) {
                for (Object modifier : (List<?>) attributeData.get(2)) {
                    if (!(modifier instanceof Map<?, ?>)) {
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    Map<String, Object> serializedModifier = (Map<String, Object>) modifier;
                    entityAttribute.addModifier(AttributeModifier.deserialize(serializedModifier));
                }
            }
        }
    }

    public static void restoreRecipes(AbstractVillager villager, List<?> storedRecipes) {
        List<MerchantRecipe> recipes = new ArrayList<>();
        for (Object stored : storedRecipes) {
            if (!(stored instanceof List<?>)) {
                continue;
            }
            List<?> recipe = (List<?>) stored;
            if (recipe.size() < 5 || !(recipe.get(1) instanceof Number) || !(recipe.get(2) instanceof Number)
                    || !(recipe.get(3) instanceof Boolean) || !(recipe.get(4) instanceof List<?>)) {
                continue;
            }
            ItemStack result = readRecipeItem(recipe.get(0));
            if (result == null) {
                continue;
            }
            List<?> storedIngredients = (List<?>) recipe.get(4);
            List<ItemStack> ingredients = new ArrayList<>(storedIngredients.size());
            for (Object ingredient : storedIngredients) {
                ItemStack stack = readRecipeItem(ingredient);
                if (stack != null) {
                    ingredients.add(stack);
                }
            }
            if (ingredients.isEmpty() || ingredients.size() != storedIngredients.size()) {
                continue;
            }
            int uses = ((Number) recipe.get(1)).intValue();
            int maxUses = ((Number) recipe.get(2)).intValue();
            boolean experienceReward = (Boolean) recipe.get(3);
            MerchantRecipe restored;
            if (recipe.size() > 6 && recipe.get(5) instanceof Number && recipe.get(6) instanceof Number) {
                restored = new MerchantRecipe(result, uses, maxUses, experienceReward,
                        ((Number) recipe.get(5)).intValue(), ((Number) recipe.get(6)).floatValue());
            }
            else {
                restored = new MerchantRecipe(result, uses, maxUses, experienceReward);
            }
            restored.setIngredients(ingredients);
            BukkitAdapter.ADAPTER.setMerchantRecipeMeta(restored, recipe);
            PaperAdapter.ADAPTER.setMerchantRecipeMeta(restored, recipe);
            recipes.add(restored);
        }
        if (!recipes.isEmpty()) {
            villager.setRecipes(recipes);
        }
    }

    private static ItemStack readRecipeItem(Object stored) {
        if (!(stored instanceof List<?>)) {
            return null;
        }
        List<?> item = (List<?>) stored;
        Object data = EntityValueCoercion.valueAt(item, 0);
        try {
            ItemStack stack = restoreEquipment(data);
            Object metadata = EntityValueCoercion.valueAt(item, 1);
            return stack != null && metadata instanceof List<?> ? (ItemStack) Rollback.populateItemStack(stack, metadata)[2] : stack;
        }
        catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
