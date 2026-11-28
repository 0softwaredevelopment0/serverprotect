package net.serverprotect.listener.entity;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Queue;
import net.serverprotect.listener.player.EntityInteractionListener;
import net.serverprotect.listener.player.InventoryChangeListener;
import net.serverprotect.thread.Scheduler;
import net.serverprotect.utility.EntitySpawnTracking;
import net.serverprotect.utility.EntityUtils;

public final class VehicleDestroyListener implements Listener {

    private static final Map<UUID, PendingTntRemoval> pendingTntRemovals = new ConcurrentHashMap<>();

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        Vehicle vehicle = event.getVehicle();
        if (EntitySpawnTracking.isServerProtectRemoval(vehicle.getUniqueId())) {
            return;
        }

        String user = EntitySpawnTracking.isPlacedEntity(vehicle) && Config.getConfig(vehicle.getWorld()).ENTITY_KILLS ? getUser(event) : null;
        if (vehicle instanceof ExplosiveMinecart) {
            deferTntRemoval(vehicle, user);
            return;
        }

        logDestruction(vehicle, user);
    }

    private static void logDestruction(Vehicle vehicle, String user) {
        InventoryChangeListener.flushEntityContainer(vehicle);

        if (EntitySpawnTracking.isPlacedEntity(vehicle) && Config.getConfig(vehicle.getWorld()).ENTITY_KILLS) {
            if (user != null && !user.isEmpty()) {
                Queue.queueEntityKill(user, vehicle.getLocation(), EntitySpawnTracking.serializeKillData(vehicle), vehicle.getType());
            }
        }

        if (EntitySpawnTracking.isTrackedOrPendingIdentity(vehicle)) {
            EntityInteractionListener.flushPendingInteractions(vehicle);
            Queue.queueEntitySpawnRemoved(vehicle);
            EntitySpawnTracking.clearTracking(vehicle.getUniqueId());
        }
    }

    private static void deferTntRemoval(Vehicle vehicle, String user) {
        UUID uuid = vehicle.getUniqueId();
        PendingTntRemoval pending = pendingTntRemovals.get(uuid);
        if (pending != null) {
            if (!pending.completed) {
                pending.user = user;
            }
            return;
        }

        PendingTntRemoval removal = new PendingTntRemoval(vehicle, user);
        pendingTntRemovals.put(uuid, removal);
        try {
            Scheduler.scheduleSyncDelayedTask(ServerProtect.getInstance(), removal::completeIfDead,
                    () -> pendingTntRemovals.remove(uuid, removal), vehicle, 0);
        }
        catch (RuntimeException e) {
            pendingTntRemovals.remove(uuid, removal);
            throw e;
        }
    }

    public static boolean completeTntRemoval(Vehicle vehicle) {
        PendingTntRemoval removal = pendingTntRemovals.get(vehicle.getUniqueId());
        if (removal == null) {
            return false;
        }
        if (!removal.completed) {
            removal.completed = true;
            logDestruction(vehicle, removal.user);
        }
        return true;
    }

    static void logTntExplosion(ExplosiveMinecart vehicle) {
        if (EntitySpawnTracking.isServerProtectRemoval(vehicle.getUniqueId())) {
            return;
        }
        deferTntRemoval(vehicle, "#tnt");
        completeTntRemoval(vehicle);
    }

    public static void cancelTntRemoval(Entity entity) {
        pendingTntRemovals.remove(entity.getUniqueId());
    }

    public static void flushPendingRemovalsForShutdown() {
        if (!ConfigHandler.isFolia) {
            pendingTntRemovals.values().forEach(PendingTntRemoval::completeIfDead);
        }
    }

    private static final class PendingTntRemoval {
        private final Vehicle vehicle;
        private String user;
        private boolean completed;

        private PendingTntRemoval(Vehicle vehicle, String user) {
            this.vehicle = vehicle;
            this.user = user;
        }

        private void completeIfDead() {
            if (pendingTntRemovals.remove(vehicle.getUniqueId(), this) && !completed && vehicle.isDead()) {
                logDestruction(vehicle, user);
            }
        }
    }

    private static String getUser(VehicleDestroyEvent event) {
        Entity attacker = event.getAttacker();
        EntityDamageEvent damage = event.getVehicle().getLastDamageCause();
        String user = EntityUtils.getEntityUser(attacker == null ? EntityUtils.getDamager(damage) : attacker);
        if (user != null || damage == null) {
            return user;
        }

        switch (damage.getCause()) {
            case FIRE:
            case FIRE_TICK:
                return "#fire";
            case LAVA:
                return "#lava";
            case BLOCK_EXPLOSION:
            case ENTITY_EXPLOSION:
                return "#explosion";
            case MAGIC:
                return "#magic";
            case WITHER:
                return "#wither_effect";
            default:
                return "#" + damage.getCause().name().toLowerCase(Locale.ROOT);
        }
    }
}
