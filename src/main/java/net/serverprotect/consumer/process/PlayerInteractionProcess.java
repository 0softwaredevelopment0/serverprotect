package net.serverprotect.consumer.process;

import net.serverprotect.database.ConsumerWriteBatch;

import org.bukkit.Location;
import org.bukkit.Material;

import net.serverprotect.database.logger.PlayerInteractLogger;

public class PlayerInteractionProcess {

    public static void process(ConsumerWriteBatch preparedStmt, int batchCount, String user, Object object, Material type, String blockData) {
        if (object instanceof Location) {
            Location location = (Location) object;
            PlayerInteractLogger.log(preparedStmt, batchCount, user, location, type, blockData);
        }
    }
}
