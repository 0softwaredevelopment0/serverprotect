package net.serverprotect.utility;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import net.serverprotect.config.core.ConfigSchema;

class ChatPrefixTest {

    @Test
    void translatesDefaultPrefixTagsToLegacyColors() {
        String expected = Color.DARK_GREY + "[" + Color.DARK_AQUA + "SP" + Color.DARK_GREY + "]" + Color.RESET + " ";
        assertEquals(expected, Chat.translateTags(ConfigSchema.DEFAULT_PREFIX));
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
