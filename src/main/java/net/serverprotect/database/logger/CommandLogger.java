package net.serverprotect.database.logger;

import org.bukkit.Location;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.Database;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.statement.CommandStatement;
import net.serverprotect.database.statement.UserStatement;
import net.serverprotect.event.ServerProtectPreLogEvent;
import net.serverprotect.model.action.LookupActions;
import net.serverprotect.utility.WorldUtils;

public class CommandLogger {

    private CommandLogger() {
        throw new IllegalStateException("Database class");
    }

    public static void log(ConsumerWriteBatch preparedStmt, int batchCount, long time, Location location, String user, String message) {
        try {
            if (ConfigHandler.isBlacklisted(user)) {
                return;
            }
            if (ConfigHandler.isCommandBlacklisted(user, message)) {
                return;
            }

            ServerProtectPreLogEvent event = LoggerPreLog.fire(user, location, ServerProtectPreLogEvent.Action.PLAYER_COMMAND, LookupActions.COMMAND, null, null, message);
            if (event == null || ConfigHandler.isCommandBlacklisted(event.getUser(), message)) {
                return;
            }

            int userId = UserStatement.getId(preparedStmt, event.getUser(), true);
            Location eventLocation = event.getLocation();
            int wid = WorldUtils.getWorldId(eventLocation.getWorld().getName());
            int x = eventLocation.getBlockX();
            int y = eventLocation.getBlockY();
            int z = eventLocation.getBlockZ();
            CommandStatement.insert(preparedStmt, batchCount, time, userId, wid, x, y, z, message);
        }
        catch (Exception e) {
            Database.handleWriteFailure(e);
        }
    }

}
