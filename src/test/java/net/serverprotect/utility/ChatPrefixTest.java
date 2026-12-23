package net.serverprotect.utility;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import net.serverprotect.config.Config;
import net.serverprotect.config.core.ConfigSchema;

class ChatPrefixTest {

    @Test
    void translatesDefaultPrefixTagsToLegacyColors() {
        String expected = Color.DARK_GREY + "[" + Color.DARK_AQUA + "SP" + Color.DARK_GREY + "]" + Color.RESET + " ";
        assertEquals(expected, Chat.translateTags(ConfigSchema.DEFAULT_PREFIX));
    }

    @Test
    void preservesTrailingSpaceFromConfiguredPrefix() throws Exception {
        Config config = new Config();
        config.load(new ByteArrayInputStream(
                ("prefix = \"" + ConfigSchema.DEFAULT_PREFIX + "\"\n").getBytes(StandardCharsets.UTF_8)));
        assertEquals(ConfigSchema.DEFAULT_PREFIX, config.MESSAGE_PREFIX);
        String previous = Config.getGlobal().MESSAGE_PREFIX;
        try {
            Config.getGlobal().MESSAGE_PREFIX = config.MESSAGE_PREFIX;
            assertEquals(
                    Color.DARK_GREY + "[" + Color.DARK_AQUA + "SP" + Color.DARK_GREY + "]" + Color.RESET + " ",
                    Chat.getPrefix());
        }
        finally {
            Config.getGlobal().MESSAGE_PREFIX = previous;
        }
    }

    @Test
    void translatesNamedHexAndFormattingTags() {
        assertEquals(
                Color.RED + "A" + Color.BOLD + "B" + Color.ITALIC + "C",
                Chat.translateTags("<red>A<bold>B<italic>C"));
        String expectedHex = "\u00a7x\u00a7f\u00a7f\u00a70\u00a70\u00a70\u00a70C";
        assertEquals(expectedHex, Chat.translateTags("<#ff0000>C"));
    }
}
