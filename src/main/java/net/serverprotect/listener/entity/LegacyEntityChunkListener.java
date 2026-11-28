package net.serverprotect.listener.entity;

import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;

import net.serverprotect.listener.player.InventoryChangeListener;
import net.serverprotect.utility.EntitySpawnTracking;

public final class LegacyEntityChunkListener implements Listener {

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        for (Entity entity : event.getChunk().getEntities()) {
            EntitySpawnTracking.handleLoad(entity);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        for (Entity entity : chunk.getEntities()) {
            VehicleDestroyListener.cancelTntRemoval(entity);
            InventoryChangeListener.flushEntityContainer(entity);
            EntitySpawnTracking.handleUnload(entity);
        }
    }
}
