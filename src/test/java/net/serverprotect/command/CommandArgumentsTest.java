package net.serverprotect.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

import net.serverprotect.command.parser.TimeParser;

class CommandArgumentsTest {

    @Test
    void normalizesAllDashFlags() {
        String[] normalized = CommandArguments.normalizeDashFlags(new String[] {
                "rollback", "-r", "5", "-t", "1s", "-u", "Notch", "-a", "-block", "-i", "stone", "-e", "dirt",
                "-c", "1,64,2", "-f", "-/ban", "-p", "2:10", "--rows", "25"
        });
        assertArrayEquals(new String[] {
                "rollback", "r:5", "t:1s", "u:Notch", "a:-block", "i:stone", "e:dirt", "c:1,64,2", "f:-/ban",
                "page:2:10", "rows:25"
        }, normalized);

        TimeParser.ParsedTime parsed = TimeParser.parseDurationArguments(normalized);
        assertArrayEquals(new long[] { 1L, 0L }, parsed.sortedSeconds());
    }

    @Test
    void normalizesLongFlagAliases() {
        assertArrayEquals(
                new String[] { "lookup", "r:10", "t:1h-2h", "u:Notch", "i:stone", "e:dirt", "a:kill", "f:/co", "c:0,64,0" },
                CommandArguments.normalizeDashFlags(new String[] {
                        "lookup", "--radius", "10", "--time", "1h-2h", "--user", "Notch", "--include", "stone",
                        "--exclude", "dirt", "--action", "kill", "--filter", "/co", "--coords", "0,64,0"
                }));
    }

    @Test
    void handlesMissingAndAdjacentValues() {
        assertArrayEquals(new String[] { "rollback", "r:" }, CommandArguments.normalizeDashFlags(new String[] { "rollback", "-r" }));
        assertArrayEquals(new String[] { "rollback", "r:", "t:1s" },
                CommandArguments.normalizeDashFlags(new String[] { "rollback", "-r", "-t", "1s" }));
    }

    @Test
    void stripsTabCompletionAllUsersSentenceAcrossTokens() {
        String[] normalized = CommandArguments.normalizeDashFlags(new String[] {
                "lookup", "-u", "rizer001,Every", "online", "players", "are", "affected"
        });
        assertArrayEquals(
                new String[] { "lookup", "u:rizer001," },
                CommandArguments.stripTabCompletionSentence(normalized));
    }

    @Test
    void preservesInternalAndColonSyntaxForBackwardCompatibility() {
        String[] args = new String[] { "rollback", "r:5", "t:1s", "u:Notch" };
        assertArrayEquals(args, CommandArguments.normalizeDashFlags(args));
    }
}
