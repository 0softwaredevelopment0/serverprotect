package net.serverprotect.database.statement;

import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.Database;

public class CommandStatement {

    private CommandStatement() {
        throw new IllegalStateException("Database class");
    }

    public static void insert(ConsumerWriteBatch batch, int batchCount, long time, int user, int wid, int x, int y, int z, String message) {
        try {
            batch.addCommand(batchCount, time, user, wid, x, y, z, message);
        }
        catch (Exception e) {
            Database.handleWriteFailure(e);
        }
    }
}
