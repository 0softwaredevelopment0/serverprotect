package net.serverprotect.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

import net.serverprotect.command.parser.TimeParser;

class CommandArgumentsTest {

    @Test
    void normalizesLegacyRadiusAndTimeFlags() {
        String[] normalized = CommandArguments.normalizeLegacyFlags(new String[] { "rollback", "-r", "5", "-t", "1s" });
        assertArrayEquals(new String[] { "rollback", "r:5", "t:1s" }, normalized);

        TimeParser.ParsedTime parsed = TimeParser.parseDurationArguments(normalized);
        assertArrayEquals(new long[] { 1L, 0L }, parsed.sortedSeconds());
    }

    @Test
    void normalizesLongFlagAliases() {
        assertArrayEquals(
                new String[] { "lookup", "r:10", "t:1h-2h" },
                CommandArguments.normalizeLegacyFlags(new String[] { "lookup", "--radius", "10", "--time", "1h-2h" }));
    }

    @Test
    void handlesMissingAndAdjacentValues() {
        assertArrayEquals(new String[] { "rollback", "r:" }, CommandArguments.normalizeLegacyFlags(new String[] { "rollback", "-r" }));
        assertArrayEquals(new String[] { "rollback", "r:", "t:1s" },
                CommandArguments.normalizeLegacyFlags(new String[] { "rollback", "-r", "-t", "1s" }));
    }

    @Test
    void leavesCanonicalSyntaxUntouched() {
        String[] args = new String[] { "rollback", "r:5", "t:1s", "u:Notch" };
        assertArrayEquals(args, CommandArguments.normalizeLegacyFlags(args));
    }
}
