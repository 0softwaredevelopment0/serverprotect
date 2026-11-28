package net.serverprotect.worldedit;

import org.bukkit.Bukkit;

import com.sk89q.worldedit.EditSession.Stage;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.util.eventbus.Subscribe;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.ConfigHandler;
import net.serverprotect.language.Phrase;
import net.serverprotect.language.Selector;
import net.serverprotect.thread.Scheduler;
import net.serverprotect.utility.Chat;
import net.serverprotect.utility.ErrorReporter;

public class ServerProtectEditSessionEvent {
    private static volatile boolean initialized = false;
    private static volatile boolean isFAWE = false;
    private static final ServerProtectEditSessionEvent event = new ServerProtectEditSessionEvent();

    public static boolean isInitialized() {
        return initialized;
    }

    public static boolean isFAWE() {
        return isFAWE;
    }

    @Subscribe
    public void onEditSessionEvent(EditSessionEvent event) {
        if (event.getActor() != null && event.getWorld() != null && event.getStage() == Stage.BEFORE_CHANGE) {
            if (isFAWE) {
                event.setExtent(FastAsyncWorldEditLogger.wrap(event.getActor(), event.getWorld(), event.getExtent()));
            }
            else {
                event.setExtent(new ServerProtectLogger(event.getActor(), event.getWorld(), event.getExtent()));
            }
        }
    }

    public static synchronized void register() {
        if (isInitialized()) {
            return;
        }

        try {
            isFAWE = (Bukkit.getServer().getPluginManager().getPlugin("FastAsyncWorldEdit") != null);
            WorldEdit.getInstance().getEventBus().register(event);
            initialized = true;
            ConfigHandler.worldeditEnabled = true;
        }
        catch (Exception | LinkageError e) {
            // Failed to initialize WorldEdit logging
        }

        Scheduler.runTask(ServerProtect.getInstance(), () -> {
            try {
                if (isInitialized()) {
                    Chat.console(Phrase.build(Phrase.INTEGRATION_SUCCESS, isFAWE() ? "FastAsyncWorldEdit" : "WorldEdit", Selector.FIRST));
                }
                else {
                    Chat.console(Phrase.build(Phrase.INTEGRATION_ERROR, isFAWE() ? "FastAsyncWorldEdit" : "WorldEdit", Selector.FIRST));
                }
            }
            catch (Exception e) {
                ErrorReporter.report(e);
            }
        });
    }

    public static synchronized void unregister() {
        if (!isInitialized()) {
            return;
        }

        try {
            WorldEdit.getInstance().getEventBus().unregister(event);
            initialized = false;
            ConfigHandler.worldeditEnabled = false;
            Chat.console(Phrase.build(Phrase.INTEGRATION_SUCCESS, isFAWE() ? "FastAsyncWorldEdit" : "WorldEdit", Selector.SECOND));
        }
        catch (Exception | LinkageError e) {
            Chat.console(Phrase.build(Phrase.INTEGRATION_ERROR, isFAWE() ? "FastAsyncWorldEdit" : "WorldEdit", Selector.SECOND));
        }
    }
}
