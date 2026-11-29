package net.serverprotect.patch.script;

import java.sql.Statement;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigFile;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.language.Phrase;
import net.serverprotect.language.Selector;
import net.serverprotect.patch.Patch;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ErrorReporter;

public class __2_21_0 {

    protected static boolean patch(Statement statement) {
        try {
            if (Config.getGlobal().MYSQL) {
                try {
                    statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "item ADD COLUMN rolled_back TINYINT DEFAULT 0;");
                }
                catch (Exception e) {
                    Chat.console(Phrase.build(Phrase.PATCH_SKIP_UPDATE, ConfigHandler.prefix + "item", Selector.FIRST, Selector.FIRST));
                }
            }
            else {
                try {
                    statement.executeUpdate("ALTER TABLE " + ConfigHandler.prefix + "item ADD COLUMN rolled_back INTEGER DEFAULT 0;");
                }
                catch (Exception e) {
                    Chat.console(Phrase.build(Phrase.PATCH_SKIP_UPDATE, ConfigHandler.prefix + "item", Selector.FIRST, Selector.FIRST));
                }
            }

            if (!Patch.continuePatch()) {
                return false;
            }

            ConfigFile.modifyLine(ConfigFile.LANGUAGE, "LOOKUP_VIEW_PAGE = \"To view a page, type \\\"{0}\\\".\"", null);
            ConfigFile.modifyLine(ConfigFile.LANGUAGE, "PREVIEW_CONTAINER = \"You can't preview container transactions.\"", null);
            ConfigFile.sortFile(ConfigFile.LANGUAGE);
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }

        return true;
    }

}
