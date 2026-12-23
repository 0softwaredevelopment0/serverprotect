package net.serverprotect.consumer.process;


import org.bukkit.Location;

import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.QueuePayload;
import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.logger.PlayerSessionLogger;
import net.serverprotect.database.logger.UsernameLogger;
import net.serverprotect.model.action.SessionActions;

public class PlayerLoginProcess {

    public static void process(ConsumerWriteBatch batch, int batchCount, int processId, int id, Object object, int configSessions, int configUsernames, int time, String user) {
        if (object instanceof Location) {
            String uuid = QueuePayload.detail(Consumer.consumerObjects.get(processId).get(id));
            if (uuid != null) {
                Location location = (Location) object;
                UsernameLogger.log(batch, user, uuid, configUsernames, time);
                if (configSessions == 1) {
                    PlayerSessionLogger.log(batch, batchCount, user, location, time, SessionActions.LOGIN);
                }
            }
        }
    }
}
