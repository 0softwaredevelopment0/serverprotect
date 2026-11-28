package net.serverprotect.command.lookup;

import java.sql.Statement;
import java.util.List;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.lookup.ChestTransactionLookup;
import net.serverprotect.utility.Chat;

public class ChestTransactionLookupThread extends LookupWorker {
    private final String commandName;
    private final Location location;
    private final int page;
    private final int limit;
    private final Integer entitySpawnRowId;

    public ChestTransactionLookupThread(CommandSender player, String commandName, Location location, int page, int limit) {
        super(player);
        this.commandName = commandName;
        this.location = location;
        this.page = page;
        this.limit = limit;
        this.entitySpawnRowId = ConfigHandler.lookupEntityContainer.get(player.getName());
    }

    @Override
    protected void query(Statement statement) {
        List<String> results = ChestTransactionLookup.performLookup(commandName, statement, location, player, page, limit, false, entitySpawnRowId);
        Chat.sendLookupComponents(player, results);
    }
}
