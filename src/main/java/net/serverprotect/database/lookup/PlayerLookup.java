package net.serverprotect.database.lookup;

import java.sql.Connection;
import net.serverprotect.database.Database;
import net.serverprotect.database.statement.UserStatement;

public class PlayerLookup {

    public static boolean playerExists(Connection connection, String user) {
        try {
            return UserStatement.findId(connection, user) > -1;
        }
        catch (Exception e) {
            Database.reportDatabaseFailure(e);
        }

        return false;
    }

}
