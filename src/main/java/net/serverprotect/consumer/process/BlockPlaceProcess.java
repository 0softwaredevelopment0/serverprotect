package net.serverprotect.consumer.process;

import net.serverprotect.database.ConsumerWriteBatch;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.block.BlockState;
import org.bukkit.block.CreatureSpawner;

import net.serverprotect.database.logger.BlockPlaceLogger;
import net.serverprotect.database.logger.SkullPlaceLogger;
import net.serverprotect.utility.BlockUtils;
import net.serverprotect.utility.EntityUtils;
import net.serverprotect.utility.MaterialUtils;

public class BlockPlaceProcess {

    public static void process(ConsumerWriteBatch preparedStmt, ConsumerWriteBatch preparedStmtSkulls, int batchCount, Material blockType, int blockData, Material replaceType, int replaceData, int forceData, String user, Object object, String newBlockData, String replacedBlockData) {
        process(preparedStmt, preparedStmtSkulls, batchCount, blockType, blockData, replaceType, replaceData, forceData, user, object, newBlockData, replacedBlockData, null);
    }

    public static void process(ConsumerWriteBatch preparedStmt, ConsumerWriteBatch preparedStmtSkulls, int batchCount, Material blockType, int blockData, Material replaceType, int replaceData, int forceData, String user, Object object, String newBlockData, String replacedBlockData, String deferredArtName) {
        if (object instanceof BlockState) {
            BlockState block = (BlockState) object;
            if (blockType == Material.SPAWNER && blockData < 0 && block instanceof CreatureSpawner) {
                blockData = EntityUtils.getSpawnerType(((CreatureSpawner) block).getSpawnedType());
            }
            else if (blockType == Material.PAINTING && blockData < 0) {
                if (deferredArtName != null && !deferredArtName.isEmpty()) {
                    int resolvedArtId = MaterialUtils.getArtId(deferredArtName, true);
                    blockData = resolvedArtId > 0 ? resolvedArtId : 0;
                }
                else {
                    blockData = 0;
                }
            }
            boolean matchingMaterial = blockType == null || blockType == block.getType();
            List<Object> meta = matchingMaterial ? BlockUtils.processMeta(block) : null;
            if (matchingMaterial && BlockUtils.isSkull(blockType)) {
                SkullPlaceLogger.log(preparedStmt, preparedStmtSkulls, batchCount, user, block, blockType, replaceType, replaceData, meta, newBlockData, replacedBlockData);
            }
            else {
                BlockPlaceLogger.log(preparedStmt, batchCount, user, block, replaceType, replaceData, blockType, blockData, forceData == 1, meta, newBlockData, replacedBlockData);
            }
        }
    }
}
