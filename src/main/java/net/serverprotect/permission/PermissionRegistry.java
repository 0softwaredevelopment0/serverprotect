package net.serverprotect.permission;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;

/**
 * Registers the plugin's permissions in code.
 * <p>
 * Permissions are declared here instead of {@code paper-plugin.yml} so that they are defined in one place next to the
 * code that checks them.
 */
public final class PermissionRegistry {

    private static final String LOOKUP = "serverprotect.lookup";

    private static final String[] LOOKUP_CHILDREN = {
            LOOKUP + ".near",
            LOOKUP + ".chat",
            LOOKUP + ".command",
            LOOKUP + ".session",
            LOOKUP + ".username",
            LOOKUP + ".block",
            LOOKUP + ".sign",
            LOOKUP + ".click",
            LOOKUP + ".container",
            LOOKUP + ".inventory",
            LOOKUP + ".item",
            LOOKUP + ".kill",
            LOOKUP + ".spawn" };

    private static final List<PermissionDefinition> DEFINITIONS = List.of(
            def("serverprotect.*", "Gives access to all ServerProtect actions and commands", PermissionDefault.OP, wildcardChildren()),
            def("serverprotect.co", "Has permission to access the ServerProtect /co command", PermissionDefault.TRUE),
            def("serverprotect.core", "Has permission to access the ServerProtect /core command", PermissionDefault.FALSE),
            def("serverprotect.serverprotect", "Has permission to access the ServerProtect /serverprotect command", PermissionDefault.FALSE),
            def(LOOKUP, "Has permission to use the lookup command", PermissionDefault.OP, children(LOOKUP_CHILDREN)),
            def(LOOKUP + ".near", "Has permission to lookup nearby changes via the near command", PermissionDefault.OP),
            def(LOOKUP + ".chat", "Has permission to lookup chat messages", PermissionDefault.OP),
            def(LOOKUP + ".command", "Has permission to lookup player commands", PermissionDefault.OP),
            def(LOOKUP + ".session", "Has permission to lookup player sessions", PermissionDefault.OP),
            def(LOOKUP + ".username", "Has permission to lookup player username changes", PermissionDefault.OP),
            def(LOOKUP + ".block", "Has permission to lookup block data", PermissionDefault.OP),
            def(LOOKUP + ".sign", "Has permission to lookup sign messages", PermissionDefault.OP),
            def(LOOKUP + ".click", "Has permission to lookup player interactions", PermissionDefault.OP),
            def(LOOKUP + ".container", "Has permission to lookup container transactions", PermissionDefault.OP),
            def(LOOKUP + ".inventory", "Has permission to lookup inventory transactions", PermissionDefault.OP),
            def(LOOKUP + ".item", "Has permission to lookup item transactions", PermissionDefault.OP),
            def(LOOKUP + ".kill", "Has permission to lookup entity kills", PermissionDefault.OP),
            def(LOOKUP + ".spawn", "Has permission to lookup entity spawns", PermissionDefault.OP),
            def("serverprotect.rollback", "Has permission to perform rollbacks", PermissionDefault.OP),
            def("serverprotect.restore", "Has permission to perform restores", PermissionDefault.OP),
            def("serverprotect.inspect", "Has permission to use the inspector", PermissionDefault.OP),
            def("serverprotect.help", "Has permission to use the help command", PermissionDefault.OP),
            def("serverprotect.purge", "Has permission to use the purge command", PermissionDefault.OP),
            def("serverprotect.teleport", "Has permission to use the teleport command", PermissionDefault.OP),
            def("serverprotect.reload", "Has permission to use the reload command", PermissionDefault.OP),
            def("serverprotect.status", "Has permission to use the status command", PermissionDefault.OP),
            def("serverprotect.consumer", "Has permission to use the consumer command", PermissionDefault.OP),
            def("serverprotect.networking", "Has permission to use the networking API", PermissionDefault.OP),
            def("serverprotect.migrate", "Has permission to migrate the database", PermissionDefault.OP),
            def("serverprotect.give", "Has permission to use the give command", PermissionDefault.FALSE));

    private PermissionRegistry() {
        throw new IllegalStateException("Utility class");
    }

    /**
     * Registers every permission the plugin defines, skipping any permission that is already registered (for example
     * by another plugin).
     *
     * @param pluginManager
     *            The server's plugin manager
     */
    public static void register(PluginManager pluginManager) {
        for (PermissionDefinition definition : DEFINITIONS) {
            Permission permission = definition.toPermission();
            if (pluginManager.getPermission(permission.getName()) == null) {
                pluginManager.addPermission(permission);
            }
        }
    }

    private static PermissionDefinition def(String name, String description, PermissionDefault defaultValue) {
        return def(name, description, defaultValue, Map.of());
    }

    private static PermissionDefinition def(String name, String description, PermissionDefault defaultValue, Map<String, Boolean> children) {
        return new PermissionDefinition(name, description, defaultValue, children);
    }

    private static Map<String, Boolean> children(String... names) {
        Map<String, Boolean> children = new LinkedHashMap<>();
        for (String name : names) {
            children.put(name, true);
        }
        return children;
    }

    /**
     * Builds the children of the wildcard permission. Everything is granted except the give command, which is opt-in.
     */
    private static Map<String, Boolean> wildcardChildren() {
        Map<String, Boolean> children = new LinkedHashMap<>();
        children.put("serverprotect.rollback", true);
        children.put("serverprotect.restore", true);
        children.put("serverprotect.inspect", true);
        children.put("serverprotect.help", true);
        children.put("serverprotect.purge", true);
        children.put(LOOKUP, true);
        for (String lookupChild : LOOKUP_CHILDREN) {
            children.put(lookupChild, true);
        }
        children.put("serverprotect.teleport", true);
        children.put("serverprotect.reload", true);
        children.put("serverprotect.status", true);
        children.put("serverprotect.consumer", true);
        children.put("serverprotect.networking", true);
        children.put("serverprotect.give", false);
        return children;
    }

    private record PermissionDefinition(String name, String description, PermissionDefault defaultValue, Map<String, Boolean> children) {

        Permission toPermission() {
            if (children.isEmpty()) {
                return new Permission(name, description, defaultValue);
            }
            return new Permission(name, description, defaultValue, new LinkedHashMap<>(children));
        }
    }
}
