package net.serverprotect.patch.script;

import java.sql.Statement;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.patch.Patch;
import net.serverprotect.utility.ErrorReporter;

public class __2_23_1 implements PatchScript {

    @Override
    public String version() {
        return "2.23.1";
    }

    @Override
    public boolean apply(Statement statement, DatabaseType databaseType) {
        try {
            LegacyPatchSchema.ensureColumn(statement, databaseType, ConfigHandler.prefix + "skull", "skin", "TEXT");
            return (databaseType != null && databaseType.isMySQL()) || Patch.continuePatch();
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            return false;
        }
    }

    protected static boolean patch(Statement statement) {
        return new __2_23_1().apply(statement);
    }

}
