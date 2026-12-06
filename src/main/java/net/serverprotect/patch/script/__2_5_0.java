package net.serverprotect.patch.script;

import java.sql.Statement;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.DatabaseType;
import net.serverprotect.patch.Patch;
import net.serverprotect.utility.ErrorReporter;

public class __2_5_0 implements PatchScript {

    @Override
    public String version() {
        return "2.5.0";
    }

    @Override
    public boolean apply(Statement statement, DatabaseType databaseType) {
        try {
            if (databaseType != null && databaseType.isMySQL()) {
                statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "sign MODIFY line_1 VARCHAR(100)");
                statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "sign MODIFY line_2 VARCHAR(100)");
                statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "sign MODIFY line_3 VARCHAR(100)");
                statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "sign MODIFY line_4 VARCHAR(100)");
                statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "user MODIFY user VARCHAR(32)");

                if (!Patch.continuePatch()) {
                    return false;
                }
            }

            LegacyPatchSchema.ensureColumn(statement, databaseType, ConfigHandler.prefix + "block", "meta", "BLOB");
            return true;
        }
        catch (Exception e) {
            ErrorReporter.report(e);
            return false;
        }
    }

    protected static boolean patch(Statement statement) {
        return new __2_5_0().apply(statement);
    }

}
