package net.serverprotect.paper;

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
public final class ServerProtectBootstrap implements PluginBootstrap {

    @Override
    public void bootstrap(BootstrapContext context) {
        context.getLifecycleManager().registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            Commands commands = event.registrar();
            commands.register(new ServerProtectCommandTree("co", "serverprotect.co").build(), "Utilize the plugin", List.of());
            commands.register(new ServerProtectCommandTree("core", "serverprotect.core").build(), "Utilize the plugin", List.of());
            commands.register(new ServerProtectCommandTree("serverprotect", "serverprotect.serverprotect").build(), "Utilize the plugin", List.of());
        });
    }
}
