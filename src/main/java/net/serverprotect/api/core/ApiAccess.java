package net.serverprotect.api.core;

import net.serverprotect.ServerProtect;
import net.serverprotect.config.Config;

/**
 * API version and enabled-state gate for {@code ServerProtectAPI}.
 */
public final class ApiAccess {

    /** Current version of the API. */
    public static final int API_VERSION = 13;

    private ApiAccess() {
        throw new IllegalStateException("Utility class");
    }

    public static boolean isEnabled(ServerProtect plugin) {
        return Config.getGlobal().API_ENABLED && (plugin == null || plugin.isEnabled());
    }
}
