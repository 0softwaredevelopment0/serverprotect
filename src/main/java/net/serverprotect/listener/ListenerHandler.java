package net.serverprotect.listener;

import org.bukkit.event.HandlerList;
import org.bukkit.plugin.PluginManager;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.listener.block.BlockBreakListener;
import net.serverprotect.listener.block.BlockBurnListener;
import net.serverprotect.listener.block.BlockDispenseListener;
import net.serverprotect.listener.block.BlockExplodeListener;
import net.serverprotect.listener.block.BlockFadeListener;
import net.serverprotect.listener.block.BlockFertilizeListener;
import net.serverprotect.listener.block.BlockFormListener;
import net.serverprotect.listener.block.BlockFromToListener;
import net.serverprotect.listener.block.BlockIgniteListener;
import net.serverprotect.listener.block.BlockPistonListener;
import net.serverprotect.listener.block.BlockPlaceListener;
import net.serverprotect.listener.block.BlockSpreadListener;
import net.serverprotect.listener.block.CampfireStartListener;
import net.serverprotect.listener.block.CrafterCraftListener;
import net.serverprotect.listener.block.FurnaceListener;
import net.serverprotect.listener.block.TNTPrimeListener;
import net.serverprotect.listener.block.TNTPrimeUtil;
import net.serverprotect.listener.channel.PluginChannelHandshakeListener;
import net.serverprotect.listener.channel.PluginChannelListener;
import net.serverprotect.listener.entity.CreatureSpawnListener;
import net.serverprotect.listener.entity.EntityBlockFormListener;
import net.serverprotect.listener.entity.EntityChangeBlockListener;
import net.serverprotect.listener.entity.EntityDamageByBlockListener;
import net.serverprotect.listener.entity.EntityDamageByEntityListener;
import net.serverprotect.listener.entity.EntityDeathListener;
import net.serverprotect.listener.entity.EntityEnterBlockListener;
import net.serverprotect.listener.entity.EntityExplodeListener;
import net.serverprotect.listener.entity.EntityInteractListener;
import net.serverprotect.listener.entity.EntityPlaceListener;
import net.serverprotect.listener.entity.EntityChunkListener;
import net.serverprotect.listener.entity.LegacyEntityChunkListener;
import net.serverprotect.listener.entity.EntityPickupItemListener;
import net.serverprotect.listener.entity.CushionBreakListener;
import net.serverprotect.listener.entity.EntitySpawnListener;
import net.serverprotect.listener.entity.EntityTransformListener;
import net.serverprotect.listener.entity.HangingBreakByEntityListener;
import net.serverprotect.listener.entity.HangingBreakListener;
import net.serverprotect.listener.entity.HangingPlaceListener;
import net.serverprotect.listener.entity.VehicleDamageListener;
import net.serverprotect.listener.entity.VehicleDestroyListener;
import net.serverprotect.listener.entity.VehicleMoveListener;
import net.serverprotect.listener.entity.TrackedEntityRemoveListener;
import net.serverprotect.listener.entity.TrackedEntityTeleportListener;
import net.serverprotect.listener.player.ArmorStandManipulateListener;
import net.serverprotect.listener.player.EntityInteractionListener;
import net.serverprotect.listener.player.FoodLevelChangeListener;
import net.serverprotect.listener.player.InventoryChangeListener;
import net.serverprotect.listener.player.InventoryClickListener;
import net.serverprotect.listener.player.PlayerBucketEmptyListener;
import net.serverprotect.listener.player.PlayerBucketFillListener;
import net.serverprotect.listener.player.PlayerChatListener;
import net.serverprotect.listener.player.PlayerCommandListener;
import net.serverprotect.listener.player.PlayerDeathListener;
import net.serverprotect.listener.player.PlayerDropItemListener;
import net.serverprotect.listener.player.PlayerInteractEntityListener;
import net.serverprotect.listener.player.PlayerInteractListener;
import net.serverprotect.listener.player.PlayerItemBreakListener;
import net.serverprotect.listener.player.PlayerJoinListener;
import net.serverprotect.listener.player.PlayerPickupArrowListener;
import net.serverprotect.listener.player.PlayerQuitListener;
import net.serverprotect.listener.player.PlayerTakeLecternBookListener;
import net.serverprotect.listener.player.ProjectileLaunchListener;
import net.serverprotect.listener.player.SignChangeListener;
import net.serverprotect.listener.player.SpawnEggUseListener;
import net.serverprotect.listener.world.ChunkPopulateListener;
import net.serverprotect.listener.world.LeavesDecayListener;
import net.serverprotect.listener.world.PortalCreateListener;
import net.serverprotect.listener.world.StructureGrowListener;
import net.serverprotect.paper.listener.BlockPreDispenseListener;
import net.serverprotect.paper.listener.CopperGolemChestListener;
import net.serverprotect.paper.listener.CopperGolemSortListener;
import net.serverprotect.paper.listener.CushionListener;
import net.serverprotect.paper.listener.EntityMoveListener;
import net.serverprotect.paper.listener.FlowerPotManipulateListener;
import net.serverprotect.listener.player.FlowerPotListener;
import net.serverprotect.paper.listener.LegacyTNTPrimeListener;
import net.serverprotect.paper.listener.PaperChatListener;
import net.serverprotect.paper.listener.LegacyVehicleRemoveListener;
import net.serverprotect.spigot.listener.CushionPlaceListener;

public final class ListenerHandler {

    public ListenerHandler(ServerProtect plugin) {

        PluginManager pluginManager = plugin.getServer().getPluginManager();

        // Paper Listeners / Fallbacks (Block Listeners)
        try {
            Class.forName("io.papermc.paper.event.block.BlockPreDispenseEvent"); // Paper 1.16+
            pluginManager.registerEvents(new BlockPreDispenseListener(), plugin);
        }
        catch (Exception | LinkageError e) {
            BlockPreDispenseListener.useBlockPreDispenseEvent = false;
        }

        try {
            Class.forName("io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent"); // Paper 1.21.10+
            CopperGolemChestListener copperGolemChestListener = new CopperGolemChestListener(plugin);
            pluginManager.registerEvents(copperGolemChestListener, plugin);
            try {
                Class.forName("io.papermc.paper.event.entity.ItemTransportingEntitySortEvent"); // Paper 26.3+
                pluginManager.registerEvents(new CopperGolemSortListener(copperGolemChestListener), plugin);
            }
            catch (Exception | LinkageError ignored) {
                // ItemTransportingEntitySortEvent is unavailable before Paper 26.3.
            }
        }
        catch (Exception | LinkageError e) {
            // Ignore registration failures to remain compatible with older servers.
        }

        try {
            Class.forName("io.papermc.paper.event.entity.EntityBreakEvent");
            pluginManager.registerEvents(new CushionListener(), plugin);
        }
        catch (ClassNotFoundException | LinkageError e) {
            try {
                Class.forName("org.bukkit.entity.Cushion");
                pluginManager.registerEvents(new CushionPlaceListener(), plugin);
            }
            catch (ClassNotFoundException | LinkageError ignored) {
            }
        }

        // Block Listeners
        pluginManager.registerEvents(new BlockBreakListener(), plugin);
        pluginManager.registerEvents(new BlockBurnListener(), plugin);
        pluginManager.registerEvents(new BlockDispenseListener(), plugin);
        pluginManager.registerEvents(new BlockExplodeListener(), plugin);
        pluginManager.registerEvents(new BlockFadeListener(), plugin);
        pluginManager.registerEvents(new BlockFertilizeListener(), plugin);
        pluginManager.registerEvents(new BlockFormListener(), plugin);
        pluginManager.registerEvents(new BlockFromToListener(), plugin);
        pluginManager.registerEvents(new BlockIgniteListener(), plugin);
        pluginManager.registerEvents(new BlockPistonListener(), plugin);
        pluginManager.registerEvents(new BlockPlaceListener(), plugin);
        pluginManager.registerEvents(new BlockSpreadListener(), plugin);
        pluginManager.registerEvents(new FurnaceListener(), plugin);
        try {
            Class.forName("org.bukkit.event.block.CrafterCraftEvent"); // Bukkit 1.21+
            pluginManager.registerEvents(new CrafterCraftListener(), plugin);
        }
        catch (Exception | LinkageError ignored) {
            // CrafterCraftEvent is unavailable on older Bukkit versions.
        }
        try {
            Class.forName("org.bukkit.event.block.CampfireStartEvent"); // Bukkit 1.20+
            pluginManager.registerEvents(new CampfireStartListener(), plugin);
        }
        catch (Exception | LinkageError e) {
            CampfireStartListener.useCampfireStartEvent = false;
        }
        try {
            Class.forName("org.bukkit.event.block.TNTPrimeEvent"); // Bukkit 1.20+
            pluginManager.registerEvents(new TNTPrimeListener(), plugin);
            TNTPrimeUtil.useTNTPrimeEvent = true;
        }
        catch (Exception | LinkageError e) {
            try {
                Class.forName("com.destroystokyo.paper.event.block.TNTPrimeEvent"); // Paper 1.16+
                pluginManager.registerEvents(new LegacyTNTPrimeListener(), plugin);
                TNTPrimeUtil.useTNTPrimeEvent = true;
            }
            catch (Exception | LinkageError ignored) {
                // Ignore registration failures to remain compatible with older servers.
            }
        }

        // Entity Listeners
        pluginManager.registerEvents(new CreatureSpawnListener(), plugin);
        pluginManager.registerEvents(new EntityBlockFormListener(), plugin);
        pluginManager.registerEvents(new EntityChangeBlockListener(), plugin);
        pluginManager.registerEvents(new EntityDamageByBlockListener(), plugin);
        pluginManager.registerEvents(new EntityDamageByEntityListener(), plugin);
        pluginManager.registerEvents(new EntityDeathListener(), plugin);
        pluginManager.registerEvents(new EntityEnterBlockListener(), plugin);
        pluginManager.registerEvents(new EntityExplodeListener(), plugin);
        pluginManager.registerEvents(new EntityInteractListener(), plugin);
        pluginManager.registerEvents(new EntityPlaceListener(), plugin);
        pluginManager.registerEvents(new EntityPickupItemListener(), plugin);
        pluginManager.registerEvents(new EntitySpawnListener(), plugin);
        pluginManager.registerEvents(new CushionBreakListener(), plugin);
        pluginManager.registerEvents(new EntityTransformListener(), plugin);
        pluginManager.registerEvents(new HangingPlaceListener(), plugin);
        pluginManager.registerEvents(new HangingBreakListener(), plugin);
        pluginManager.registerEvents(new HangingBreakByEntityListener(), plugin);
        pluginManager.registerEvents(new VehicleDamageListener(), plugin);
        pluginManager.registerEvents(new VehicleDestroyListener(), plugin);
        pluginManager.registerEvents(new VehicleMoveListener(), plugin);
        pluginManager.registerEvents(new TrackedEntityTeleportListener(), plugin);
        try {
            Class.forName("io.papermc.paper.event.entity.EntityMoveEvent");
            pluginManager.registerEvents(new EntityMoveListener(), plugin);
        }
        catch (Exception | LinkageError ignored) {
            // EntityMoveEvent is unavailable on non-Paper servers.
        }
        try {
            Class.forName("org.bukkit.event.world.EntitiesUnloadEvent");
            pluginManager.registerEvents(new EntityChunkListener(), plugin);
        }
        catch (Exception | LinkageError e) {
            pluginManager.registerEvents(new LegacyEntityChunkListener(), plugin);
        }
        try {
            Class.forName("org.bukkit.event.entity.EntityRemoveEvent");
            pluginManager.registerEvents(new TrackedEntityRemoveListener(), plugin);
        }
        catch (Exception | LinkageError e) {
            try {
                Class.forName("com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent");
                pluginManager.registerEvents(new LegacyVehicleRemoveListener(), plugin);
            }
            catch (Exception | LinkageError ignored) {
                // Entity removal events are unavailable on older Bukkit versions.
            }
        }
        // Paper Listeners / Fallbacks (Player Listeners)
        registerChatListener(pluginManager, plugin, ConfigHandler.isPaper);
        try {
            Class.forName("io.papermc.paper.event.player.PlayerFlowerPotManipulateEvent");
            pluginManager.registerEvents(new FlowerPotManipulateListener(), plugin);
        }
        catch (Exception | LinkageError e) {
            pluginManager.registerEvents(new FlowerPotListener(), plugin);
        }

        // Player Listeners
        pluginManager.registerEvents(new ArmorStandManipulateListener(), plugin);
        pluginManager.registerEvents(new EntityInteractionListener(), plugin);
        pluginManager.registerEvents(new FoodLevelChangeListener(), plugin);
        pluginManager.registerEvents(new InventoryChangeListener(), plugin);
        pluginManager.registerEvents(new InventoryClickListener(), plugin);
        pluginManager.registerEvents(new PlayerBucketEmptyListener(), plugin);
        pluginManager.registerEvents(new PlayerBucketFillListener(), plugin);
        pluginManager.registerEvents(new PlayerCommandListener(), plugin);
        pluginManager.registerEvents(new PlayerDeathListener(), plugin);
        pluginManager.registerEvents(new PlayerDropItemListener(), plugin);
        pluginManager.registerEvents(new PlayerPickupArrowListener(), plugin);
        pluginManager.registerEvents(new PlayerInteractEntityListener(), plugin);
        pluginManager.registerEvents(new PlayerInteractListener(), plugin);
        pluginManager.registerEvents(new PlayerItemBreakListener(), plugin);
        pluginManager.registerEvents(new PlayerJoinListener(), plugin);
        pluginManager.registerEvents(new PlayerQuitListener(), plugin);
        pluginManager.registerEvents(new SignChangeListener(), plugin);
        pluginManager.registerEvents(new SpawnEggUseListener(), plugin);
        pluginManager.registerEvents(new PlayerTakeLecternBookListener(), plugin);
        pluginManager.registerEvents(new ProjectileLaunchListener(), plugin);

        // World Listeners
        pluginManager.registerEvents(new ChunkPopulateListener(), plugin);
        pluginManager.registerEvents(new LeavesDecayListener(), plugin);
        pluginManager.registerEvents(new PortalCreateListener(), plugin);
        pluginManager.registerEvents(new StructureGrowListener(), plugin);
    }

    static void registerChatListener(PluginManager pluginManager, ServerProtect plugin, boolean isPaper) {
        if (isPaper
                && classExists("io.papermc.paper.event.player.AsyncChatEvent")
                && classExists("net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer")) {
            try {
                pluginManager.registerEvents(new PaperChatListener(), plugin);
                return;
            }
            catch (Exception | LinkageError e) {
                // Fall back to Bukkit's PlayerChatListener if Paper's chat event fails to link.
            }
        }
        pluginManager.registerEvents(new PlayerChatListener(), plugin);
    }

    private static boolean classExists(String className) {
        try {
            Class.forName(className);
            return true;
        }
        catch (Exception | LinkageError e) {
            return false;
        }
    }

    public static void registerNetworking() {
        PluginChannelHandshakeListener handshakeListener = new PluginChannelHandshakeListener();
        new PluginChannelListener();
        ServerProtect plugin = ServerProtect.getInstance();
        plugin.getServer().getMessenger().registerIncomingPluginChannel(plugin, PluginChannelHandshakeListener.pluginChannel, handshakeListener);
        plugin.getServer().getPluginManager().registerEvents(handshakeListener, plugin);
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, PluginChannelHandshakeListener.pluginChannel);
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, PluginChannelListener.pluginChannel);
    }

    public static void unregisterNetworking() {
        PluginChannelHandshakeListener handshakeListener = PluginChannelHandshakeListener.getInstance();
        if (handshakeListener != null) {
            handshakeListener.clearPlayers();
            HandlerList.unregisterAll(handshakeListener);
        }
        ServerProtect plugin = ServerProtect.getInstance();
        if (plugin == null || plugin.getServer() == null) {
            return;
        }
        plugin.getServer().getMessenger().unregisterIncomingPluginChannel(plugin, PluginChannelHandshakeListener.pluginChannel);
        plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, PluginChannelHandshakeListener.pluginChannel);
        plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, PluginChannelListener.pluginChannel);
    }

}
