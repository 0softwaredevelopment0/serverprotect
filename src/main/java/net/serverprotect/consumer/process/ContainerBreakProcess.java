package net.serverprotect.consumer.process;

import net.serverprotect.database.ConsumerWriteBatch;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.QueuePayload;
import net.serverprotect.database.logger.ContainerBreakLogger;
import net.serverprotect.utility.HopperTransactionUtils;

public class ContainerBreakProcess {

    public static void process(ConsumerWriteBatch preparedStmt, int batchCount, int processId, int id, Material type, String user, Object object) {
        if (object instanceof Location) {
            Location location = (Location) object;
            ItemStack[] container = QueuePayload.detail(Consumer.consumerObjects.get(processId).get(id));
            if (container != null) {
                String transactionId = HopperTransactionUtils.getTransactionId(location);
                HopperTransactionUtils.synchronizeTransaction(transactionId, () -> ContainerBreakLogger.log(preparedStmt, batchCount, user, location, type, container));
            }
        }
    }
}
