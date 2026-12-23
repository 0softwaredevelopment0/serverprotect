package net.serverprotect.utility.entity.core;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.BlockState;
import org.bukkit.attribute.Attributable;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AbstractVillager;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Bee;
import org.bukkit.entity.Cat;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Fox;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.MushroomCow;
import org.bukkit.entity.Panda;
import org.bukkit.entity.Panda.Gene;
import org.bukkit.entity.Parrot;
import org.bukkit.entity.Parrot.Variant;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Pig;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Spellcaster;
import org.bukkit.entity.Spellcaster.Spell;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.TropicalFish;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Villager.Profession;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zoglin;
import org.bukkit.entity.Zombie;
import org.bukkit.entity.ZombieVillager;

import net.serverprotect.ServerProtect;
import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.paper.PaperAdapter;
import net.serverprotect.spigot.SpigotAdapter;
import net.serverprotect.thread.CacheHandler;
import net.serverprotect.thread.Scheduler;
import net.serverprotect.utility.AttributeUtils;
import net.serverprotect.utility.EntitySpawnTracking;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.WorldUtils;
import net.serverprotect.utility.entity.LivingEntityDetails;
import net.serverprotect.utility.entity.core.EntityMetadataRestorer;
import net.serverprotect.utility.entity.core.EntityValueCoercion;
import net.serverprotect.utility.entity.core.VillagerMemoryRestorer;

/**
 * Schedules, spawns and restores entities from recorded kill/spawn data.
 */
public final class EntityRestoreScheduler {

    private static final long ENTITY_RESTORE_TIMEOUT_SECONDS = 30L;

    private EntityRestoreScheduler() {
        throw new IllegalStateException("Utility class");
    }

    public static void spawnEntity(final BlockState block, final EntityType type, final List<Object> list) {
        if (type != null) {
            spawnEntity(block, type, list, type.name());
        }
    }

    public static void spawnEntity(BlockState block, EntityType type, List<Object> data, String cacheTypeKey) {
        if (type != null && type != EntityType.UNKNOWN) {
            scheduleEntitySpawn(block.getLocation(), type, data, cacheTypeKey);
        }
    }

    public static CompletableFuture<Entity> restoreEntity(final Location blockLocation, final EntityType type, final List<Object> list) {
        return scheduleEntitySpawn(blockLocation, type, list, null);
    }

    public static CompletableFuture<Entity> restoreLegacyEntity(Location location, EntityType type, List<Object> data, int storedTypeId, BooleanSupplier allowed) {
        if (type == null || type == EntityType.UNKNOWN) {
            return CompletableFuture.completedFuture(null);
        }
        return scheduleEntitySpawn(location, type, data, Integer.toString(storedTypeId), allowed);
    }

    private static CompletableFuture<Entity> scheduleEntitySpawn(Location blockLocation, EntityType type, List<Object> list, String cacheTypeKey) {
        return scheduleEntitySpawn(blockLocation, type, list, cacheTypeKey, null);
    }

    private static CompletableFuture<Entity> scheduleEntitySpawn(final Location blockLocation, final EntityType type, final List<Object> list, final String cacheTypeKey, BooleanSupplier allowed) {
        CompletableFuture<Entity> completion = new CompletableFuture<>();
        if (type == null) {
            completion.complete(null);
            return completion;
        }
        if (blockLocation == null || blockLocation.getWorld() == null) {
            completion.complete(null);
            return completion;
        }
        boolean legacyTransition = cacheTypeKey != null;
        if (!legacyTransition) {
            completion.orTimeout(ENTITY_RESTORE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }

        Location restoreLocation = EntitySpawnTracking.isPlacedEntityType(type) ? EntitySpawnTracking.getKillRestoreLocation(blockLocation.getWorld(), list) : null;
        if (restoreLocation == null) {
            restoreLocation = blockLocation.clone();
            restoreLocation.setX(restoreLocation.getX() + 0.50);
            restoreLocation.setZ(restoreLocation.getZ() + 0.50);
        }
        final Location entityLocation = restoreLocation;
        Runnable task = () -> {
            if (completion.isDone()) {
                return;
            }
            Entity entity = null;
            try {
                if (allowed != null && !allowed.getAsBoolean()) {
                    completion.complete(null);
                    return;
                }
                entity = entityLocation.getWorld().spawnEntity(entityLocation, type);
                if (entity == null || !entity.isValid()) {
                    completion.complete(null);
                    return;
                }

                if (list.isEmpty() || completion.isDone()) {
                    completeEntityRestore(completion, entity, legacyTransition);
                    return;
                }
                @SuppressWarnings("unchecked")
                List<Object> age = (List<Object>) list.get(0);
                @SuppressWarnings("unchecked")
                List<Object> tame = (List<Object>) list.get(1);
                @SuppressWarnings("unchecked")
                List<Object> data = (List<Object>) list.get(2);

                if (list.size() >= 5) {
                    entity.setCustomNameVisible((Boolean) list.get(3));
                    entity.setCustomName((String) list.get(4));
                }

                if (entity instanceof Ageable) {
                    EntityMetadataRestorer.restoreAge((Ageable) entity, age);
                }
                if (entity instanceof Tameable) {
                    EntityMetadataRestorer.restoreTameable((Tameable) entity, tame);
                }
                if (entity instanceof Attributable && list.size() >= 6) {
                    Attributable attributable = (Attributable) entity;
                    @SuppressWarnings("unchecked")
                    List<Object> attributes = (List<Object>) list.get(5);
                    Long baselineBits = EntityMetadataRestorer.baselineBits(list);
                    if (baselineBits != null) {
                        AttributeUtils.restoreBaseline(attributable, baselineBits);
                    }
                    EntityMetadataRestorer.restoreAttributes(attributable, attributes);
                }

                if (entity instanceof LivingEntity && list.size() >= 7) {
                    LivingEntity livingEntity = (LivingEntity) entity;
                    @SuppressWarnings("unchecked")
                    List<Object> details = (List<Object>) list.get(6);
                    LivingEntityDetails.restore(livingEntity, details);
                }

                boolean placedEntity = EntitySpawnTracking.isPlacedEntity(entity);
                if (placedEntity) {
                    EntitySpawnTracking.restoreKillState(entity, list);
                }
                int count = 0;
                for (Object value : placedEntity ? Collections.emptyList() : data) {
                    if (entity instanceof Creeper) {
                        Creeper creeper = (Creeper) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            creeper.setPowered(set);
                        }
                    }
                    else if (entity instanceof Enderman) {
                        Enderman enderman = (Enderman) entity;
                        if (count == 1 && value instanceof String) {
                            EntityMetadataRestorer.restoreCarriedBlock(enderman, (String) value);
                        }
                    }
                    else if (entity instanceof IronGolem) {
                        IronGolem irongolem = (IronGolem) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            irongolem.setPlayerCreated(set);
                        }
                    }
                    else if (entity instanceof Cat) {
                        Cat cat = (Cat) entity;
                        if (count == 0) {
                            if (value instanceof String) {
                                Object registryValue = EntityValueCoercion.registryValue((String) value, Cat.Type.class);
                                value = registryValue == null ? EntityValueCoercion.enumValue(Cat.Type.class, value) : registryValue;
                            }
                            if (value instanceof Cat.Type) {
                                cat.setCatType((Cat.Type) value);
                            }
                        }
                        else if (count == 1) {
                            DyeColor set = EntityValueCoercion.enumValue(DyeColor.class, value);
                            if (set != null) {
                                cat.setCollarColor(set);
                            }
                        }
                        else if (count == 2) {
                            boolean set = (Boolean) value;
                            cat.setSitting(set);
                        }
                    }
                    else if (entity instanceof Fox) {
                        Fox fox = (Fox) entity;
                        if (count == 0) {
                            Fox.Type set = EntityValueCoercion.enumValue(Fox.Type.class, value);
                            if (set != null) {
                                fox.setFoxType(set);
                            }
                        }
                        else if (count == 1) {
                            boolean set = (Boolean) value;
                            fox.setSitting(set);
                        }
                    }
                    else if (entity instanceof Panda) {
                        Panda panda = (Panda) entity;
                        if (count == 0) {
                            Gene set = EntityValueCoercion.enumValue(Gene.class, value);
                            if (set != null) {
                                panda.setMainGene(set);
                            }
                        }
                        else if (count == 1) {
                            Gene set = EntityValueCoercion.enumValue(Gene.class, value);
                            if (set != null) {
                                panda.setHiddenGene(set);
                            }
                        }
                    }
                    else if (entity instanceof Pig) {
                        Pig pig = (Pig) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            pig.setSaddle(set);
                        }
                        else {
                            BukkitAdapter.ADAPTER.setEntityMeta(entity, value, count);
                            PaperAdapter.ADAPTER.setEntityMeta(entity, value, count);
                        }
                    }
                    else if (entity instanceof Sheep) {
                        Sheep sheep = (Sheep) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            sheep.setSheared(set);
                        }
                        else if (count == 1) {
                            DyeColor set = EntityValueCoercion.enumValue(DyeColor.class, value);
                            if (set != null) {
                                sheep.setColor(set);
                            }
                        }
                    }
                    else if (entity instanceof MushroomCow) {
                        MushroomCow mushroomCow = (MushroomCow) entity;
                        if (count == 0) {
                            MushroomCow.Variant set = EntityValueCoercion.enumValue(MushroomCow.Variant.class, value);
                            if (set != null) {
                                mushroomCow.setVariant(set);
                            }
                        }
                    }
                    else if (entity instanceof Slime) {
                        Slime slime = (Slime) entity;
                        if (count == 0) {
                            int set = (Integer) value;
                            slime.setSize(set);
                        }
                    }
                    else if (entity instanceof Parrot) {
                        Parrot parrot = (Parrot) entity;
                        if (count == 0) {
                            Variant set = EntityValueCoercion.enumValue(Variant.class, value);
                            if (set != null) {
                                parrot.setVariant(set);
                            }
                        }
                    }
                    else if (entity instanceof TropicalFish) {
                        TropicalFish tropicalFish = (TropicalFish) entity;
                        if (count == 0) {
                            DyeColor set = EntityValueCoercion.enumValue(DyeColor.class, value);
                            if (set != null) {
                                tropicalFish.setBodyColor(set);
                            }
                        }
                        else if (count == 1) {
                            TropicalFish.Pattern set = EntityValueCoercion.enumValue(TropicalFish.Pattern.class, value);
                            if (set != null) {
                                tropicalFish.setPattern(set);
                            }
                        }
                        else if (count == 2) {
                            DyeColor set = EntityValueCoercion.enumValue(DyeColor.class, value);
                            if (set != null) {
                                tropicalFish.setPatternColor(set);
                            }
                        }
                    }
                    else if (entity instanceof Phantom) {
                        Phantom phantom = (Phantom) entity;
                        if (count == 0) {
                            int set = (Integer) value;
                            phantom.setSize(set);
                        }
                    }
                    else if (entity instanceof AbstractVillager) {
                        AbstractVillager abstractVillager = (AbstractVillager) entity;
                        if (count == 0 && abstractVillager instanceof Villager) {
                            Profession profession = EntityValueCoercion.villagerVariant(value, Profession.class, key -> Registry.VILLAGER_PROFESSION.get(key));
                            if (profession != null) {
                                ((Villager) abstractVillager).setProfession(profession);
                            }
                        }
                        else if (count == 1 && abstractVillager instanceof Villager) {
                            Villager.Type variant = EntityValueCoercion.villagerVariant(value, Villager.Type.class, key -> Registry.VILLAGER_TYPE.get(key));
                            if (variant != null) {
                                ((Villager) abstractVillager).setVillagerType(variant);
                            }
                        }
                        else if (count == 2 && value instanceof List<?>) {
                            EntityMetadataRestorer.restoreRecipes(abstractVillager, (List<?>) value);
                        }
                        else if (abstractVillager instanceof Villager) {
                            Villager villager = (Villager) abstractVillager;

                            if (count == 3) {
                                int set = (int) value;
                                villager.setVillagerLevel(Math.max(1, Math.min(set, 5)));
                            }
                            else if (count == 4) {
                                int set = (int) value;
                                villager.setVillagerExperience(set);
                            }
                            else if (count == 5 && value instanceof List<?>) {
                                VillagerMemoryRestorer.restoreVillagerMemories(villager, (List<?>) value);
                            }
                            else if (count == 6 && value instanceof List<?>) {
                                if (!PaperAdapter.ADAPTER.setVillagerReputations(villager, (List<?>) value)) {
                                    SpigotAdapter.ADAPTER.setVillagerReputations(villager, (List<?>) value);
                                }
                            }
                            else if (count == 7) {
                                PaperAdapter.ADAPTER.setVillagerRestocksToday(villager, value);
                            }
                            else if (count == 8) {
                                SpigotAdapter.ADAPTER.setVillagerGossipDecayTime(villager, value);
                            }
                        }
                    }
                    else if (entity instanceof Raider) {
                        Raider raider = (Raider) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            raider.setPatrolLeader(set);
                        }

                        if (entity instanceof Spellcaster && count == 1) {
                            Spellcaster spellcaster = (Spellcaster) entity;
                            Spell set = EntityValueCoercion.enumValue(Spell.class, value);
                            if (set != null) {
                                spellcaster.setSpell(set);
                            }
                        }
                    }
                    else if (entity instanceof Wolf) {
                        Wolf wolf = (Wolf) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            wolf.setSitting(set);
                        }
                        else if (count == 1) {
                            DyeColor set = EntityValueCoercion.enumValue(DyeColor.class, value);
                            if (set != null) {
                                wolf.setCollarColor(set);
                            }
                        }
                        else if (count == 2) {
                            BukkitAdapter.ADAPTER.setWolfVariant(wolf, value);
                        }
                    }
                    else if (entity instanceof ZombieVillager) {
                        ZombieVillager zombieVillager = (ZombieVillager) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            zombieVillager.setBaby(set);
                        }
                        else if (count == 1) {
                            Profession profession = EntityValueCoercion.villagerVariant(value, Profession.class, key -> Registry.VILLAGER_PROFESSION.get(key));
                            if (profession != null) {
                                zombieVillager.setVillagerProfession(profession);
                            }
                        }
                    }
                    else if (entity instanceof Zombie) {
                        Zombie zombie = (Zombie) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            zombie.setBaby(set);
                        }
                    }
                    else if (entity instanceof AbstractHorse) {
                        if (count == 0) {
                            EntityMetadataRestorer.restoreHorse((AbstractHorse) entity, data);
                        }
                    }
                    else if (entity instanceof Bee) {
                        Bee bee = (Bee) entity;
                        if (count == 0) {
                            int set = (int) value;
                            bee.setAnger(set);
                        }
                        else if (count == 1) {
                            boolean set = (Boolean) value;
                            bee.setHasNectar(set);
                        }
                        else if (count == 2) {
                            boolean set = (Boolean) value;
                            bee.setHasStung(set);
                        }
                    }
                    else if (entity instanceof Piglin) {
                        Piglin piglin = (Piglin) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            piglin.setBaby(set);
                        }
                    }
                    else if (entity instanceof Zoglin) {
                        Zoglin zoglin = (Zoglin) entity;
                        if (count == 0) {
                            boolean set = (Boolean) value;
                            zoglin.setBaby(set);
                        }
                    }
                    else {
                        BukkitAdapter.ADAPTER.setEntityMeta(entity, value, count);
                        PaperAdapter.ADAPTER.setEntityMeta(entity, value, count);
                    }
                    count++;
                }
                if (entity instanceof Villager) {
                    BukkitAdapter.ADAPTER.refreshVillagerBrain((Villager) entity);
                }
                if (legacyTransition && entity.isValid()) {
                    if (list.size() > 7 && list.get(7) instanceof String) {
                        EntitySpawnTracking.trackRevivedEntity(entity, UUID.fromString((String) list.get(7)));
                    }
                    int unixtimestamp = (int) (System.currentTimeMillis() / 1000L);
                    int wid = WorldUtils.getWorldId(blockLocation.getWorld().getName());
                    String token = blockLocation.getBlockX() + "." + blockLocation.getBlockY() + "." + blockLocation.getBlockZ() + "." + wid + "." + cacheTypeKey;
                    CacheHandler.entityCache.put(token, new Object[] { unixtimestamp, entity.getEntityId(), entity.getUniqueId(), type });
                }
                completeEntityRestore(completion, entity, legacyTransition);
            }
            catch (Exception e) {
                if (entity != null && (!legacyTransition || allowed != null)) {
                    try {
                        EntitySpawnTracking.removeWithoutRemovalLog(entity);
                        EntitySpawnTracking.forget(entity.getUniqueId());
                    }
                    catch (Exception cleanupError) {
                        e.addSuppressed(cleanupError);
                    }
                }
                if (allowed != null) {
                    completion.completeExceptionally(e);
                }
                else {
                    ErrorReporter.report(e);
                    completion.complete(null);
                }
            }
        };
        try {
            boolean currentThreadOwnsLocation = !legacyTransition && (ConfigHandler.isFolia ?
                PaperAdapter.ADAPTER.isOwnedByCurrentRegion(entityLocation.getWorld(), entityLocation.getBlockX() >> 4, entityLocation.getBlockZ() >> 4) : Bukkit.isPrimaryThread());
            if (currentThreadOwnsLocation) {
                task.run();
            }
            else {
                Scheduler.runTask(ServerProtect.getInstance(), task, entityLocation);
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            completion.complete(null);
        }
        return completion;
    }

    private static void completeEntityRestore(CompletableFuture<Entity> completion, Entity entity, boolean legacyTransition) {
        boolean valid = entity.isValid();
        if (!completion.complete(valid ? entity : null) && valid && !legacyTransition) {
            EntitySpawnTracking.removeWithoutRemovalLog(entity);
            EntitySpawnTracking.forget(entity.getUniqueId());
        }
    }
}
