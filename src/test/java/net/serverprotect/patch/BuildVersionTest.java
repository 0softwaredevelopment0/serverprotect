package net.serverprotect.patch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Covers the workspace version format ({@code major.minor.patch-channel.number}) on top of upstream's
 * {@link BuildVersion} comparator, which the database patch/version check relies on.
 */
class BuildVersionTest {

    private static int compare(String left, String right) {
        return BuildVersion.parse(left).compareTo(BuildVersion.parse(right));
    }

    @Test
    void channelOrderIsAlphaBetaRcRelease() {
        assertTrue(compare("2.28.1.3-alpha.1", "2.28.1.3-beta.1") < 0);
        assertTrue(compare("2.28.1.3-beta.1", "2.28.1.3-rc.1") < 0);
        assertTrue(compare("2.28.1.3-rc.1", "2.28.1.3-release.1") < 0);
    }

    @Test
    void releaseBuildIsNewerThanSameNumericVersionWithoutChannel() {
        assertTrue(compare("2.28.1.3", "2.28.1.3-release.1") < 0);
        assertTrue(compare("2.28.1.3-release.1", "2.28.1.3") > 0);
    }

    @Test
    void channelNumbersIncreaseWithinTheSameChannel() {
        assertTrue(compare("2.28.1.3-alpha.1", "2.28.1.3-alpha.2") < 0);
        assertTrue(compare("2.28.1.3-release.2", "2.28.1.3-release.10") < 0);
        assertEquals(0, compare("2.28.1.3-alpha.4", "2.28.1.3-alpha.4"));
    }

    @Test
    void numericComponentsTakePrecedenceOverChannel() {
        assertTrue(compare("2.28.1.3-alpha.1", "2.28.1.2-release.9") > 0);
        assertTrue(compare("2.28.1.2-release.9", "2.28.1.3-alpha.1") < 0);
    }

    @Test
    void plainVersionsAreStableReleases() {
        assertEquals(0, compare("2.28.1.3", "2.28.1.3-release.0"));
        assertTrue(compare("2.28.1.3", "2.28.1.3-beta.9") > 0);
    }

    @Test
    void unknownSuffixRanksBelowNamedChannels() {
        assertTrue(compare("2.28.1.3-dev.1", "2.28.1.3-alpha.1") < 0);
    }

    @Test
    void invalidVersionIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> BuildVersion.parse(""));
        assertThrows(IllegalArgumentException.class, () -> BuildVersion.parse("ServerProtect"));
        assertThrows(IllegalArgumentException.class, () -> BuildVersion.parse("0.1.0"));
    }
}
