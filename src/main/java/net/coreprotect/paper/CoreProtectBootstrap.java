package net.coreprotect.paper;

import java.util.List;

import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.bootstrap.BootstrapContext;
import io.papermc.paper.plugin.bootstrap.PluginBootstrap;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;

/**
 * Paper plugin bootstrapper.
 * <p>
 * Commands are registered through the Brigadier command API before the server finishes starting,
 * which is the recommended registration point for Paper plugins.
 */
public final class CoreProtectBootstrap implements PluginBootstrap {

    @Override
    public void bootstrap(BootstrapContext context) {
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands commands = event.registrar();
            commands.register("co", "Utilize the plugin", List.of(), new CoreProtectCommand("co", "coreprotect.co"));
            commands.register("core", "Utilize the plugin", List.of(), new CoreProtectCommand("core", "coreprotect.core"));
            commands.register("coreprotect", "Utilize the plugin", List.of(), new CoreProtectCommand("coreprotect", "coreprotect.coreprotect"));
        });
    }
}
