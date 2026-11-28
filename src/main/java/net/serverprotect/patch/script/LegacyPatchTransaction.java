package net.serverprotect.patch.script;

import java.sql.SQLException;
import java.sql.Statement;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.Database;
import net.serverprotect.database.DatabaseType;

final class LegacyPatchTransaction {

    private LegacyPatchTransaction() {
    }

    @FunctionalInterface
    interface Work {
        void run() throws SQLException;
    }

    static void run(Statement statement, Work work) throws SQLException {
        DatabaseType databaseType = ConfigHandler.databaseType;
        Database.beginTransaction(statement, databaseType);
        boolean readyToCommit = false;
        try {
            work.run();
            readyToCommit = true;
        }
        finally {
            if (!readyToCommit) {
                Database.rollbackTransaction(statement, databaseType);
            }
        }
        Database.commitTransaction(statement, databaseType);
    }
}
