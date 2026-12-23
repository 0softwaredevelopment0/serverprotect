package net.serverprotect.utility.entity;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import org.bukkit.Location;
import org.bukkit.block.BlockState;
import org.bukkit.attribute.Attributable;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Tameable;

import net.serverprotect.utility.entity.core.EntityMetadataRestorer;
import net.serverprotect.utility.entity.core.EntityRestoreScheduler;
import net.serverprotect.utility.entity.core.EntityValueCoercion;
import net.serverprotect.utility.entity.core.VillagerMemoryRestorer;

/**
 * Facade for entity spawning and restore helpers. Implementation lives in
 * {@code net.serverprotect.utility.entity.core}.
 */
public class EntityUtil {

    /**
     * Position in the entity kill data list of the attribute format marker, followed by the baseline bits. Index 7
     * holds the entity UUID or null, and index 8 the kill location that EntitySpawnTracking stores for placed entities.
     */
    public static final int ATTRIBUTE_FORMAT_INDEX = 9;

    /**
     * Attribute format marker: the attribute list leaves out the attributes whose bits are set in the long that
     * follows the marker (see {@link net.serverprotect.utility.AttributeUtils#baselineBit}). Rows without the marker
     * list every attribute the entity had.
     */
    public static final int BASELINE_ATTRIBUTES = 1;

    private EntityUtil() {
        throw new IllegalStateException("Utility class");
    }

    public static void spawnEntity(final BlockState block, final EntityType type, final List<Object> list) {
        EntityRestoreScheduler.spawnEntity(block, type, list);
    }

    public static void spawnEntity(BlockState block, EntityType type, List<Object> data, String cacheTypeKey) {
        EntityRestoreScheduler.spawnEntity(block, type, data, cacheTypeKey);
    }

    public static CompletableFuture<Entity> restoreEntity(final Location blockLocation, final EntityType type, final List<Object> list) {
        return EntityRestoreScheduler.restoreEntity(blockLocation, type, list);
    }

    public static CompletableFuture<Entity> restoreLegacyEntity(Location location, EntityType type, List<Object> data, int storedTypeId, BooleanSupplier allowed) {
        return EntityRestoreScheduler.restoreLegacyEntity(location, type, data, storedTypeId, allowed);
    }

    static void restoreAge(Ageable entity, List<?> values) {
        EntityMetadataRestorer.restoreAge(entity, values);
    }

    static void restoreTameable(Tameable entity, List<?> values) {
        EntityMetadataRestorer.restoreTameable(entity, values);
    }

    static void restoreCarriedBlock(Enderman entity, String data) {
        EntityMetadataRestorer.restoreCarriedBlock(entity, data);
    }

    static void restoreHorse(AbstractHorse entity, List<?> values) {
        EntityMetadataRestorer.restoreHorse(entity, values);
    }

    static Long baselineBits(List<Object> list) {
        return EntityMetadataRestorer.baselineBits(list);
    }

    static void restoreAttributes(Attributable attributable, List<Object> attributes) {
        EntityMetadataRestorer.restoreAttributes(attributable, attributes);
    }

    static void restoreRecipes(AbstractVillager villager, List<?> storedRecipes) {
        EntityMetadataRestorer.restoreRecipes(villager, storedRecipes);
    }

    private static Object valueAt(List<?> values, int index) {
        return EntityValueCoercion.valueAt(values, index);
    }

    private static void restoreVillagerMemories(org.bukkit.entity.Villager villager, List<?> memories) {
        VillagerMemoryRestorer.restoreVillagerMemories(villager, memories);
    }
}
