package net.serverprotect.database.logger;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.EntityType;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.event.ServerProtectPreLogEvent;

final class LoggerPreLog {

    private LoggerPreLog() {
    }

    static ServerProtectPreLogEvent fire(String user, Location location, ServerProtectPreLogEvent.Action action, int actionId, Material material, EntityType entityType, String message) {
        ServerProtectPreLogEvent event = new ServerProtectPreLogEvent(user, location, action, actionId, material, entityType, message);
        if (Config.getGlobal().API_ENABLED) {
            ServerProtect plugin = ServerProtect.getInstance();
            Server server = plugin == null ? null : plugin.getServer();
            if (server != null) {
                server.getPluginManager().callEvent(event);
            }
        }

        String actor = event.getUser();
        if (event.isCancelled() || actor == null || actor.isBlank() || ConfigHandler.isBlacklisted(actor)) {
            return null;
        }
        Location eventLocation = event.getLocation();
        try {
            return eventLocation != null && eventLocation.getWorld() != null ? event : null;
        }
        catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static boolean samePosition(Location first, Location second) {
        World world = first.getWorld();
        return world != null && world.equals(second.getWorld())
                && Double.compare(first.getX(), second.getX()) == 0 && Double.compare(first.getY(), second.getY()) == 0
                && Double.compare(first.getZ(), second.getZ()) == 0;
    }
}
