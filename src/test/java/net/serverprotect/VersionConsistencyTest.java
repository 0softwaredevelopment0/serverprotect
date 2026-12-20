package net.serverprotect;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.services.BuildMetadata;

/**
 * Guards the startup version check: the plugin disables itself when {@link ConfigHandler#PATCH_VERSION} is older
 * than the version baked into the jar, so both values must stay in sync with {@code gradle.properties}.
 */
class VersionConsistencyTest {

    @Test
    void patchVersionMatchesBuiltPluginVersion() {
        assertEquals(BuildMetadata.pluginVersion(), ConfigHandler.PATCH_VERSION);
    }
}
