package net.serverprotect.database.statement;

import java.sql.ResultSet;
import java.sql.Statement;

import org.bukkit.block.BlockState;
import org.bukkit.block.Skull;

import net.serverprotect.database.ConsumerWriteBatch;
import net.serverprotect.database.Database;
import net.serverprotect.paper.PaperAdapter;
import net.serverprotect.utility.ErrorReporter;

public class SkullStatement {

    private SkullStatement() {
        throw new IllegalStateException("Database class");
    }

    public static int insert(ConsumerWriteBatch batch, int time, String owner, String skin) {
        try {
            return batch.addSkull(time, owner, skin);
        }
        catch (Exception e) {
            Database.handleWriteFailure(e);
        }

        return 0;
    }

    public static void getData(Statement statement, BlockState block, String query) {
        if (!(block instanceof Skull)) {
            return;
        }

        Skull skull = (Skull) block;
        try (ResultSet resultSet = statement.executeQuery(query)) {
            while (resultSet.next()) {
                String owner = resultSet.getString("owner");
                if (owner != null && !owner.isEmpty()) {
                    PaperAdapter.ADAPTER.setSkullOwner(skull, owner);
                }

                String skin = resultSet.getString("skin");
                if (skin != null && skin.length() > 0) {
                    PaperAdapter.ADAPTER.setSkullSkin(skull, skin);
                }
            }
        }
        catch (Exception e) {
            ErrorReporter.report(e);
        }
    }
}
