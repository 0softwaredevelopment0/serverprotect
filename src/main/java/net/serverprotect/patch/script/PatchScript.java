package net.serverprotect.patch.script;

import java.sql.Statement;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.database.DatabaseType;

public interface PatchScript {

    String version();

    default String minimumPluginVersion() {
        return version();
    }

    boolean apply(Statement statement, DatabaseType databaseType);

    default boolean apply(Statement statement) {
        return apply(statement, ConfigHandler.databaseType);
    }
}
