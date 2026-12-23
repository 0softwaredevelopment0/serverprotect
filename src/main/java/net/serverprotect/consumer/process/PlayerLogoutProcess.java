package net.serverprotect.consumer.process;

import net.serverprotect.database.ConsumerWriteBatch;

import org.bukkit.Location;

import net.serverprotect.database.logger.PlayerSessionLogger;
import net.serverprotect.model.action.SessionActions;

public class PlayerLogoutProcess {

    public static void process(ConsumerWriteBatch preparedStmt, int batchCount, Object object, int time, String user) {
        if (object instanceof Location) {
            Location location = (Location) object;
            PlayerSessionLogger.log(preparedStmt, batchCount, user, location, time, SessionActions.LOGOUT);
        }
    }
}
