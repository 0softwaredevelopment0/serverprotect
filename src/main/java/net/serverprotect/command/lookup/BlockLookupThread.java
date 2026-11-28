package net.serverprotect.command.lookup;

import java.sql.Statement;
import java.util.List;

import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.command.CommandSender;

import net.serverprotect.database.lookup.BlockLookup;
import net.serverprotect.database.lookup.InteractionLookup;
import net.serverprotect.database.lookup.SignMessageLookup;
import net.serverprotect.utility.Chat;

public class BlockLookupThread extends LookupWorker {
    private final String commandName;
    private final Block block;
    private final BlockState blockState;
    private final int page;
    private final int limit;
    private final int type;
    private final Integer entitySpawnRowId;

    public BlockLookupThread(CommandSender player, String commandName, Block block, BlockState blockState, int page, int limit, int type, Integer entitySpawnRowId) {
        super(player);
        this.commandName = commandName;
        this.block = block;
        this.blockState = blockState;
        this.page = page;
        this.limit = limit;
        this.type = type;
        this.entitySpawnRowId = entitySpawnRowId;
    }

    @Override
    protected void query(Statement statement) {
        if (type == 8) {
            List<String> results = SignMessageLookup.performLookup(commandName, statement, blockState.getLocation(), player, page, limit);
            Chat.sendSignLookupComponents(player, results);
        }
        else {
            String result = type == 7
                    ? InteractionLookup.performLookup(commandName, statement, block, player, 0, page, limit)
                    : BlockLookup.performLookup(commandName, statement, blockState, player, 0, page, limit, entitySpawnRowId);
            Chat.sendLookupComponents(player, result);
        }
    }
}
