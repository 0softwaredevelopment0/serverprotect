package net.serverprotect.patch.script;

import java.sql.Statement;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.patch.Patch;
import net.serverprotect.utility.ErrorReporter;

public class __2_18_1 implements PatchScript {

    @Override
    public String version() {
        return "2.18.1";
    }

    @Override
    public boolean apply(Statement statement, DatabaseType databaseType) {
        try {
            Integer[] last_version = Patch.getDatabaseVersion(statement.getConnection(), true);
            if (last_version[0] == 2 && last_version[1] == 18 && last_version[2] == 0) {
                return new __2_18_0().apply(statement, databaseType, false);
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            return false;
        }

        return true;
    }

    protected static boolean patch(Statement statement) {
        DatabaseType databaseType = ConfigHandler.databaseType;
        if (Config.getGlobal().MYSQL && (databaseType == null || databaseType.isSQLite())) {
            databaseType = DatabaseType.MYSQL;
        }
        return new __2_18_1().apply(statement, databaseType);
    }

}
