package net.serverprotect.database.logger;

import org.bukkit.Location;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.Database;
import net.serverprotect.database.statement.ChatStatement;
import net.serverprotect.database.statement.UserStatement;
import net.serverprotect.event.ServerProtectPreLogEvent;
import net.serverprotect.model.action.LookupActions;
import net.serverprotect.utility.WorldUtils;

public class ChatLogger {

    private ChatLogger() {
        throw new IllegalStateException("Database class");
    }

    public static void log(ConsumerWriteBatch preparedStmt, int batchCount, long time, Location location, String user, String message) {
        try {
            if (ConfigHandler.isBlacklisted(user)) {
                return;
            }
            ServerProtectPreLogEvent event = LoggerPreLog.fire(user, location, ServerProtectPreLogEvent.Action.PLAYER_CHAT, LookupActions.CHAT, null, null, message);
            if (event == null) {
                return;
            }

            Location logged = event.getLocation();
            int wid = WorldUtils.getWorldId(logged.getWorld().getName());
            int userId = UserStatement.getId(preparedStmt, event.getUser(), true);
            ChatStatement.insert(preparedStmt, batchCount, time, userId, wid, logged.getBlockX(), logged.getBlockY(), logged.getBlockZ(), message);
        }
        catch (Exception e) {
            Database.handleWriteFailure(e);
        }
    }

}
