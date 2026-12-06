package net.serverprotect.listener.player;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import net.serverprotect.command.CommandHandler;
import net.serverprotect.command.CommandThrottle;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.consumer.Queue;
import net.serverprotect.services.UpdateCheckService;

public final class PlayerQuitListener implements Listener {

    public static void queuePlayerQuit(Player player) {
        if (Config.getConfig(player.getWorld()).PLAYER_SESSIONS) {
            int time = (int) (System.currentTimeMillis() / 1000L);
            Queue.queuePlayerQuit(player, time);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        queuePlayerQuit(player);
        String playerName = player.getName();
        ConfigHandler.clearPlayerState(playerName);
        ConfigHandler.clearRollbackConnection(player);
        CommandThrottle.clearConnection(player);
        PlayerInteractListener.clearInspectorEvent(player.getUniqueId());
        CommandHandler.clearVersionAlert(playerName);
        UpdateCheckService.clearConnection(player);
    }

}
