package net.serverprotect.database.logger;

import org.bukkit.Location;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.Database;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.statement.SessionStatement;
import net.serverprotect.database.statement.UserStatement;
import net.serverprotect.event.ServerProtectPreLogEvent;
import net.serverprotect.utility.WorldUtils;

public class PlayerSessionLogger {

    private PlayerSessionLogger() {
        throw new IllegalStateException("Database class");
    }

    public static void log(ConsumerWriteBatch preparedStmt, int batchCount, String user, Location location, int time, int action) {
        try {
            if (ConfigHandler.isBlacklisted(user)) {
                return;
            }
            ServerProtectPreLogEvent event = LoggerPreLog.fire(user, location, ServerProtectPreLogEvent.Action.PLAYER_SESSION, action, null, null, null);
            if (event == null) {
                return;
            }

            Location logged = event.getLocation();
            int wid = WorldUtils.getWorldId(logged.getWorld().getName());
            int userId = UserStatement.getId(preparedStmt, event.getUser(), true);
            SessionStatement.insert(preparedStmt, batchCount, time, userId, wid, logged.getBlockX(), logged.getBlockY(), logged.getBlockZ(), action);
        }
        catch (Exception e) {
            Database.handleWriteFailure(e);
        }
    }

}
