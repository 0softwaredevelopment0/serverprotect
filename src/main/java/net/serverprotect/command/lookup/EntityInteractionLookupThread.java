package net.serverprotect.command.lookup;

import java.sql.Statement;
import java.util.List;

import org.bukkit.command.CommandSender;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.lookup.EntityInteractionLookup;
import net.serverprotect.utility.Chat;

public final class EntityInteractionLookupThread extends LookupWorker {
    private final String commandName;
    private final int page;
    private final int limit;
    private final Integer entitySpawnRowId;

    public EntityInteractionLookupThread(CommandSender player, String commandName, int page, int limit) {
        super(player);
        this.commandName = commandName;
        this.page = page;
        this.limit = limit;
        this.entitySpawnRowId = ConfigHandler.lookupEntityInteraction.get(player.getName());
    }

    @Override
    protected void query(Statement statement) {
        List<String> results = EntityInteractionLookup.performLookup(commandName, statement, player, page, limit, entitySpawnRowId);
        Chat.sendLookupComponents(player, results);
    }
}
