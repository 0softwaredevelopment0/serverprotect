package net.serverprotect.command.lookup;

import java.sql.Statement;
import java.util.List;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.lookup.EntityInteractionLookup;
import net.serverprotect.model.lookup.InspectSessionStore;
import net.serverprotect.utility.Chat;

public final class EntityInteractionLookupThread extends LookupWorker {
    private final Command command;
    private final int page;
    private final int limit;
    private final Integer entitySpawnRowId;
    private final long inspectGeneration;

    public EntityInteractionLookupThread(CommandSender player, Command command, int page, int limit) {
        this(player, command, page, limit, ConfigHandler.inspectSessionStore().generation());
    }

    public EntityInteractionLookupThread(CommandSender player, Command command, int page, int limit, long inspectGeneration) {
        super(player);
        this.command = command;
        this.page = page;
        this.limit = limit;
        this.inspectGeneration = inspectGeneration;
        String identity = ConfigHandler.sessionIdentity(player);
        InspectSessionStore.InspectSession inspectSession = ConfigHandler.resolveInspectSession(identity);
        Integer storeEntityId = inspectSession != null && inspectSession.type() == 9 ? inspectSession.entitySpawnRowId() : null;
        this.entitySpawnRowId = storeEntityId != null ? storeEntityId : ConfigHandler.lookupEntityInteraction.get(identity);
    }

    @Override
    protected void query(Statement statement) {
        List<String> results = EntityInteractionLookup.performLookup(command.getName(), statement, player, page, limit, entitySpawnRowId, null, inspectGeneration);
        if (isSenderConnected()) {
            Chat.sendLookupComponents(player, results);
        }
    }
}
