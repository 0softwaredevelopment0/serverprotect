package net.serverprotect.patch.script;

import java.sql.Statement;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.patch.Patch;
import net.serverprotect.utility.ErrorReporter;

public class __2_23_1 {

    protected static boolean patch(Statement statement) {
        try {
            LegacyPatchSchema.ensureColumn(statement, ConfigHandler.prefix + "skull", "skin", "TEXT");
            return ConfigHandler.databaseType.isMySQL() || Patch.continuePatch();
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            return false;
        }
    }

}
