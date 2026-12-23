package net.serverprotect.consumer.process;

import net.serverprotect.database.ConsumerWriteBatch;
import java.util.List;
import java.util.Map;

import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.Skull;

import net.serverprotect.consumer.Consumer;
import net.serverprotect.consumer.QueuePayload;
import net.serverprotect.database.logger.BlockBreakLogger;
import net.serverprotect.database.logger.SkullBreakLogger;
import net.serverprotect.utility.BlockUtils;
import net.serverprotect.utility.EntityUtils;
import net.serverprotect.utility.MaterialUtils;
import net.serverprotect.worldedit.WorldEditBlockState;

public class BlockBreakProcess {

    public static void process(ConsumerWriteBatch preparedStmt, ConsumerWriteBatch preparedStmtSkulls, int batchCount, int processId, int id, Material blockType, int blockDataId, Material replaceType, int forceData, String user, Object object, String blockData) {
        if (object instanceof BlockState) {
            BlockState block = (BlockState) object;
            if (blockType == Material.SPAWNER && blockDataId < 0 && block instanceof CreatureSpawner) {
                blockDataId = EntityUtils.getSpawnerType(((CreatureSpawner) block).getSpawnedType());
            }
            else if (blockType == Material.PAINTING && blockDataId < 0) {
                Map<Integer, Object> consumerObjects = Consumer.consumerObjects.get(processId);
                Object detail = consumerObjects != null ? QueuePayload.detail(consumerObjects.get(id)) : null;
                if (detail instanceof String && !((String) detail).isEmpty()) {
                    int resolvedArtId = MaterialUtils.getArtId((String) detail, true);
                    blockDataId = resolvedArtId > 0 ? resolvedArtId : 0;
                }
                else {
                    blockDataId = 0;
                }
            }
            boolean matchingMaterial = blockType == null || blockType == block.getType();
            List<Object> meta = matchingMaterial ? BlockUtils.processMeta(block) : null;
            if (blockType != null && matchingMaterial
                    && (block instanceof Skull || (block instanceof WorldEditBlockState && BlockUtils.isSkull(blockType)))) {
                SkullBreakLogger.log(preparedStmt, preparedStmtSkulls, batchCount, user, block, meta, blockData);
            }
            else {
                BlockBreakLogger.log(preparedStmt, batchCount, user, block.getLocation(), blockType, blockDataId, meta, blockData, blockData);
            }
        }
    }
}
