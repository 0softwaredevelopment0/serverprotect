package net.serverprotect.command.lookup;

import java.sql.Connection;
import java.sql.Statement;

import org.bukkit.command.CommandSender;

import net.serverprotect.database.Database;
import net.serverprotect.language.Phrase;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;
import net.serverprotect.utility.ErrorReporter;
import net.serverprotect.utility.LookupThrottle;
import net.serverprotect.utility.Util;

public abstract class LookupWorker implements Runnable {
    protected final CommandSender player;
    private final LookupThrottle.Claim claim;
    private final Util.SenderConnection senderConnection;

    protected LookupWorker(CommandSender player) {
        this.player = player;
        this.claim = LookupThrottle.acquire(player, 50);
        this.senderConnection = Util.captureSenderConnection(player);
    }

    public final void start() {
        try {
            new Thread(this).start();
        }
        catch (RuntimeException | Error e) {
            if (claim != null) {
                claim.close();
            }
            throw e;
        }
    }

    @Override
    public final void run() {
        if (claim == null) {
            sendThrottled();
            return;
        }

        claim.runLookup(this::execute);
    }

    private void execute() {
        if (!senderConnection.isConnected()) {
            return;
        }
        if (!ServerProtectRuntime.canAcquireActiveUnscopedRead()) {
            sendBusy();
            return;
        }
        try (Connection connection = ServerProtectRuntime.acquirePostOpenReadConnection(Database.getConnection(true))) {
            if (connection == null) {
                sendBusy();
                return;
            }
            if (!senderConnection.isConnected()) {
                return;
            }

            try (Statement statement = connection.createStatement()) {
                query(statement);
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }

    protected final boolean isSenderConnected() {
        return senderConnection.isConnected();
    }

    private void sendBusy() {
        if (senderConnection.isConnected()) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.DATABASE_BUSY));
        }
    }

    private void sendThrottled() {
        if (senderConnection.isConnected()) {
            Chat.sendMessage(player, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + "- " + Phrase.build(Phrase.COMMAND_THROTTLED));
        }
    }

    protected abstract void query(Statement statement);
}
