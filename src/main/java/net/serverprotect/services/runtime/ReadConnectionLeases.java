package net.serverprotect.services.runtime;

import java.sql.Connection;
import java.sql.SQLException;

import org.bukkit.command.CommandSender;

import net.serverprotect.ServerProtect;
import net.serverprotect.language.Phrase;
import net.serverprotect.services.ServerProtectRuntime;
import net.serverprotect.services.ServerProtectRuntime.DatabaseReadLease;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.Color;

/**
 * Read lease connection wrapping and command readiness checks.
 */
public final class ReadConnectionLeases {

    private ReadConnectionLeases() {
    }

    public static Connection wrapReadConnection(Connection connection, DatabaseReadLease lease) {
        if (connection == null) {
            if (lease != null) {
                lease.close();
            }
            return null;
        }
        if (lease == null) {
            return connection;
        }
        return new LeasedConnection(connection, lease);
    }

    public static Connection acquirePostOpenReadConnection(Connection connection) throws SQLException {
        if (connection == null) {
            return null;
        }
        if (!ServerProtectRuntime.isReadGated()) {
            return connection;
        }
        DatabaseReadLease lease = ServerProtectRuntime.tryAcquireActiveReadLease();
        if (lease == null) {
            connection.close();
            return null;
        }
        return new LeasedConnection(connection, lease);
    }

    public static boolean checkCommandReadiness(CommandSender sender, boolean requiresServer) {
        if (!ServerProtectRuntime.hasBoundActiveRuntime()) {
            return true;
        }
        ServerProtect instance = ServerProtect.getInstance();
        ServerProtectRuntime runtime = instance != null ? instance.getRuntime() : null;
        if (runtime == null) {
            runtime = ServerProtectRuntime.active();
        }
        if (runtime == null) {
            return true;
        }
        if (!runtime.isReadyForCommand()) {
            if (sender != null) {
                Chat.sendMessage(sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + " - " + Phrase.build(Phrase.CORE_NOT_READY));
            }
            return false;
        }
        if (requiresServer && !runtime.isServerReady()) {
            if (sender != null) {
                Chat.sendMessage(sender, Color.DARK_AQUA + "ServerProtect " + Color.WHITE + " - " + Phrase.build(Phrase.SERVER_NOT_READY));
            }
            return false;
        }
        return true;
    }
}
