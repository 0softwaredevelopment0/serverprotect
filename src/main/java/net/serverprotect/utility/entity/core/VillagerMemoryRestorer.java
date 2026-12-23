package net.serverprotect.utility.entity.core;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Villager.Profession;
import org.bukkit.entity.memory.MemoryKey;

import net.serverprotect.bukkit.BukkitAdapter;
import net.serverprotect.paper.PaperAdapter;

/**
 * Restores villager memory data and validates job-site memories.
 */
public final class VillagerMemoryRestorer {

    private static final Map<String, Material> WORKSTATIONS = Map.ofEntries(
            Map.entry("armorer", Material.BLAST_FURNACE),
            Map.entry("butcher", Material.SMOKER),
            Map.entry("cartographer", Material.CARTOGRAPHY_TABLE),
            Map.entry("cleric", Material.BREWING_STAND),
            Map.entry("farmer", Material.COMPOSTER),
            Map.entry("fisherman", Material.BARREL),
            Map.entry("fletcher", Material.FLETCHING_TABLE),
            Map.entry("leatherworker", Material.CAULDRON),
            Map.entry("librarian", Material.LECTERN),
            Map.entry("mason", Material.STONECUTTER),
            Map.entry("shepherd", Material.LOOM),
            Map.entry("toolsmith", Material.SMITHING_TABLE),
            Map.entry("weaponsmith", Material.GRINDSTONE));

    private VillagerMemoryRestorer() {
        throw new IllegalStateException("Utility class");
    }

    public static void restoreVillagerMemories(Villager villager, List<?> memories) {
        for (Object memoryObject : memories) {
            if (!(memoryObject instanceof List<?>)) {
                continue;
            }

            List<?> memory = (List<?>) memoryObject;
            if (memory.size() < 2 || !(memory.get(0) instanceof String)) {
                continue;
            }

            MemoryKey<?> memoryKey = getMemoryKey((String) memory.get(0));
            if (memoryKey == null) {
                continue;
            }

            Object value = deserializeMemoryValue(memoryKey, memory.get(1));
            if (value == null) {
                continue;
            }

            boolean invalidJobSite = isJobSiteMemory(memoryKey) && value instanceof Location && !isValidJobSiteMemory(villager, memoryKey, (Location) value);
            if (invalidJobSite) {
                setVillagerMemory(villager, memoryKey, null);
                continue;
            }

            setVillagerMemory(villager, memoryKey, value);
        }
    }

    private static MemoryKey<?> getMemoryKey(String value) {
        try {
            NamespacedKey key = EntityValueCoercion.namespacedKey(value);
            return key == null ? null : MemoryKey.getByKey(key);
        }
        catch (Exception e) {
            return null;
        }
    }

    private static Object deserializeMemoryValue(MemoryKey<?> memoryKey, Object value) {
        Class<?> memoryClass = memoryKey.getMemoryClass();
        if (memoryClass == Location.class) {
            return deserializeMemoryLocation(value);
        }
        else if (memoryClass == Long.class && value instanceof Number) {
            return ((Number) value).longValue();
        }
        else if (memoryClass == Integer.class && value instanceof Number) {
            return ((Number) value).intValue();
        }
        else if (memoryClass.isInstance(value)) {
            return value;
        }

        return null;
    }

    private static Location deserializeMemoryLocation(Object value) {
        if (!(value instanceof List<?>)) {
            return null;
        }

        List<?> data = (List<?>) value;
        boolean validLocation = data.size() >= 4 && data.get(0) instanceof String && data.get(1) instanceof Number && data.get(2) instanceof Number && data.get(3) instanceof Number;
        if (!validLocation) {
            return null;
        }

        World world = Bukkit.getServer().getWorld((String) data.get(0));
        if (world == null) {
            return null;
        }

        int x = ((Number) data.get(1)).intValue();
        int y = ((Number) data.get(2)).intValue();
        int z = ((Number) data.get(3)).intValue();
        return new Location(world, x, y, z);
    }

    private static boolean isJobSiteMemory(MemoryKey<?> memoryKey) {
        return memoryKey == MemoryKey.JOB_SITE || memoryKey == MemoryKey.POTENTIAL_JOB_SITE;
    }

    private static boolean isValidJobSiteMemory(Villager villager, MemoryKey<?> memoryKey, Location location) {
        World world = location.getWorld();
        if (world == null || (PaperAdapter.ADAPTER != null && !PaperAdapter.ADAPTER.isOwnedByCurrentRegion(world, location.getBlockX() >> 4, location.getBlockZ() >> 4))) {
            return false;
        }

        Material blockType = location.getBlock().getType();
        Material workstation = getWorkstation(villager.getProfession());
        if (workstation != null) {
            return isMatchingWorkstation(blockType, workstation);
        }

        return memoryKey == MemoryKey.POTENTIAL_JOB_SITE && isVillagerWorkstation(blockType);
    }

    private static boolean isMatchingWorkstation(Material blockType, Material workstation) {
        return workstation == Material.CAULDRON ? isCauldron(blockType) : blockType == workstation;
    }

    private static boolean isVillagerWorkstation(Material blockType) {
        return isCauldron(blockType) || WORKSTATIONS.containsValue(blockType);
    }

    private static boolean isCauldron(Material blockType) {
        return blockType == Material.CAULDRON || blockType.name().endsWith("_CAULDRON");
    }

    private static Material getWorkstation(Profession profession) {
        if (profession == null) {
            return null;
        }

        Object key = BukkitAdapter.ADAPTER.getRegistryKey(profession);
        String professionName = key == null ? "" : key.toString().toLowerCase(Locale.ROOT);
        return getWorkstation(professionName);
    }

    private static Material getWorkstation(String professionName) {
        if (professionName.startsWith("minecraft:")) {
            professionName = professionName.substring("minecraft:".length());
        }

        return WORKSTATIONS.get(professionName);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void setVillagerMemory(Villager villager, MemoryKey<?> memoryKey, Object value) {
        villager.setMemory((MemoryKey) memoryKey, value);
    }
}
