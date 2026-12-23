package net.serverprotect.utility;


import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.entity.Player;

import net.serverprotect.config.Config;
import net.serverprotect.config.core.ConfigSchema;
import net.serverprotect.language.Phrase;
import net.serverprotect.paper.PaperAdapter;
import net.serverprotect.spigot.SpigotAdapter;

public final class Chat {

    public static final String COMPONENT_TAG_OPEN = "<COMPONENT>";
    public static final String COMPONENT_TAG_CLOSE = "</COMPONENT>";
    public static final String COMPONENT_COMMAND = "COMMAND";
    public static final String COMPONENT_POPUP = "POPUP";
    public static final String COMPONENT_PIPE = "<PIPE/>";
    public static final String COMPONENT_NEWLINE = "<NEWLINE/>";
    public static final String COMPONENT_TAG_OPEN_ESCAPED = "<COMPONENT_OPEN/>";
    public static final String COMPONENT_TAG_CLOSE_ESCAPED = "<COMPONENT_CLOSE/>";
    public static final String COMPONENT_ESCAPE = "<ESC/>";
    private static final String LINK_TARGET_TOKEN = "\u0007__CP_LINK_TARGET__\u0007";
    private static final Pattern DARK_AQUA_HEX_PATTERN = Pattern.compile("(?i)§x§3§1§b§0§e§8");
    private static final Pattern COLOR_TAG_PATTERN = Pattern.compile("(?i)<([^<>]+)>");

    private Chat() {
        throw new IllegalStateException("Utility class");
    }

    public static String escapeComponentTags(String text) {
        return escape(text, false);
    }

    public static String unescapeComponentTags(String text) {
        return unescape(text, false);
    }

    public static String escapeComponent(String text) {
        return escape(text, true);
    }

    public static String unescapeComponent(String text) {
        return unescape(text, true);
    }

    private static String escape(String text, boolean escapeDelimiters) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.indexOf('<') < 0 && (!escapeDelimiters || (text.indexOf('|') < 0 && text.indexOf('\n') < 0))) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (ch == '<') {
                if (text.startsWith(COMPONENT_ESCAPE, i)) {
                    out.append(COMPONENT_ESCAPE).append('E');
                    i += COMPONENT_ESCAPE.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_TAG_OPEN, i)) {
                    out.append(COMPONENT_TAG_OPEN_ESCAPED);
                    i += COMPONENT_TAG_OPEN.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_TAG_CLOSE, i)) {
                    out.append(COMPONENT_TAG_CLOSE_ESCAPED);
                    i += COMPONENT_TAG_CLOSE.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_TAG_OPEN_ESCAPED, i)) {
                    out.append(COMPONENT_ESCAPE).append('O');
                    i += COMPONENT_TAG_OPEN_ESCAPED.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_TAG_CLOSE_ESCAPED, i)) {
                    out.append(COMPONENT_ESCAPE).append('C');
                    i += COMPONENT_TAG_CLOSE_ESCAPED.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_PIPE, i)) {
                    out.append(COMPONENT_ESCAPE).append('P');
                    i += COMPONENT_PIPE.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_NEWLINE, i)) {
                    out.append(COMPONENT_ESCAPE).append('N');
                    i += COMPONENT_NEWLINE.length();
                    continue;
                }
            }
            else if (escapeDelimiters) {
                if (ch == '|') {
                    out.append(COMPONENT_PIPE);
                    i++;
                    continue;
                }
                if (ch == '\n') {
                    out.append(COMPONENT_NEWLINE);
                    i++;
                    continue;
                }
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }

    private static String unescape(String text, boolean unescapeDelimiters) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.indexOf('<') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        int i = 0;
        while (i < text.length()) {
            char ch = text.charAt(i);
            if (ch == '<') {
                if (text.startsWith(COMPONENT_ESCAPE, i)) {
                    int codeIndex = i + COMPONENT_ESCAPE.length();
                    if (codeIndex < text.length()) {
                        char code = text.charAt(codeIndex);
                        String decoded = null;
                        if (code == 'E') {
                            decoded = COMPONENT_ESCAPE;
                        }
                        else if (code == 'O') {
                            decoded = COMPONENT_TAG_OPEN_ESCAPED;
                        }
                        else if (code == 'C') {
                            decoded = COMPONENT_TAG_CLOSE_ESCAPED;
                        }
                        else if (code == 'P') {
                            decoded = COMPONENT_PIPE;
                        }
                        else if (code == 'N') {
                            decoded = COMPONENT_NEWLINE;
                        }
                        if (decoded != null) {
                            out.append(decoded);
                            i = codeIndex + 1;
                            continue;
                        }
                    }
                }
                if (text.startsWith(COMPONENT_TAG_OPEN_ESCAPED, i)) {
                    out.append(COMPONENT_TAG_OPEN);
                    i += COMPONENT_TAG_OPEN_ESCAPED.length();
                    continue;
                }
                if (text.startsWith(COMPONENT_TAG_CLOSE_ESCAPED, i)) {
                    out.append(COMPONENT_TAG_CLOSE);
                    i += COMPONENT_TAG_CLOSE_ESCAPED.length();
                    continue;
                }
                if (unescapeDelimiters && text.startsWith(COMPONENT_PIPE, i)) {
                    out.append('|');
                    i += COMPONENT_PIPE.length();
                    continue;
                }
                if (unescapeDelimiters && text.startsWith(COMPONENT_NEWLINE, i)) {
                    out.append('\n');
                    i += COMPONENT_NEWLINE.length();
                    continue;
                }
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }

    public static String translateColorCodes(String text) {
        if (text == null) {
            return null;
        }
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    public static String getPrefix() {
        String raw = Config.getGlobal().MESSAGE_PREFIX;
        if (raw == null || raw.isBlank()) {
            raw = ConfigSchema.DEFAULT_PREFIX;
        }
        return translateColorCodes(translateTags(raw));
    }

    public static String translateTags(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        Matcher matcher = COLOR_TAG_PATTERN.matcher(text);
        StringBuilder result = new StringBuilder(text.length());
        int cursor = 0;
        while (matcher.find()) {
            result.append(text, cursor, matcher.start());
            String token = matcher.group(1).trim().toLowerCase(Locale.ROOT);
            String replacement = tagReplacement(token);
            if (replacement == null) {
                result.append(matcher.group());
            }
            else {
                result.append(replacement);
            }
            cursor = matcher.end();
        }
        result.append(text, cursor, text.length());
        return result.toString();
    }

    private static String tagReplacement(String token) {
        switch (token) {
            case "black":
                return Color.BLACK;
            case "dark_blue":
                return Color.DARK_BLUE;
            case "dark_green":
                return Color.DARK_GREEN;
            case "dark_aqua":
                return Color.DARK_AQUA;
            case "dark_red":
                return Color.DARK_RED;
            case "dark_purple":
                return Color.DARK_PURPLE;
            case "gold":
                return Color.GOLD;
            case "gray":
            case "grey":
                return Color.GREY;
            case "dark_gray":
            case "dark_grey":
                return Color.DARK_GREY;
            case "blue":
                return Color.BLUE;
            case "green":
                return Color.GREEN;
            case "aqua":
                return Color.AQUA;
            case "red":
                return Color.RED;
            case "light_purple":
                return Color.LIGHT_PURPLE;
            case "yellow":
                return Color.YELLOW;
            case "white":
                return Color.WHITE;
            case "reset":
            case "r":
                return Color.RESET;
            case "bold":
            case "b":
                return Color.BOLD;
            case "italic":
            case "i":
            case "em":
                return Color.ITALIC;
            case "underlined":
            case "u":
                return Color.UNDERLINE;
            case "strikethrough":
            case "st":
                return Color.STRIKETHROUGH;
            case "obfuscated":
            case "obf":
                return Color.MAGIC;
            default:
                return hexTagReplacement(token);
        }
    }

    private static String hexTagReplacement(String token) {
        if (token.length() != 7 || token.charAt(0) != '#') {
            return null;
        }
        StringBuilder result = new StringBuilder(14);
        result.append(ChatColor.COLOR_CHAR).append('x');
        for (int index = 1; index < token.length(); index++) {
            char digit = token.charAt(index);
            if (Character.digit(digit, 16) < 0) {
                return null;
            }
            result.append(ChatColor.COLOR_CHAR).append(digit);
        }
        return result.toString();
    }

    public static String downsampleDarkAqua(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String legacyDarkAqua = ChatColor.DARK_AQUA.toString();
        String result = text;
        if (Color.DARK_AQUA != null && !Color.DARK_AQUA.isEmpty() && !legacyDarkAqua.equals(Color.DARK_AQUA)) {
            result = result.replace(Color.DARK_AQUA, legacyDarkAqua);
        }
        if (result.indexOf('§') >= 0) {
            result = DARK_AQUA_HEX_PATTERN.matcher(result).replaceAll(Matcher.quoteReplacement(legacyDarkAqua));
        }
        return result;
    }

    public static void sendComponent(CommandSender sender, String string, String bypass) {
        if (sender == null || string == null) {
            return;
        }
        if (PaperAdapter.ADAPTER != null && PaperAdapter.ADAPTER.sendComponent(sender, string, bypass)) {
            return;
        }
        if (SpigotAdapter.ADAPTER != null) {
            SpigotAdapter.ADAPTER.sendComponent(sender, string, bypass);
            return;
        }
        String plain = bypass == null ? string : string + bypass;
        sendMessage(sender, plain);
    }

    public static void sendComponent(CommandSender sender, String string) {
        sendComponent(sender, string, null);
    }

    public static void sendLookupComponents(CommandSender sender, String result) {
        if (result.indexOf('\n') >= 0) {
            for (String line : result.split("\n")) {
                sendComponent(sender, line);
            }
        }
        else if (!result.isEmpty()) {
            sendComponent(sender, result);
        }
    }

    public static void sendLookupComponents(CommandSender sender, Iterable<String> results) {
        for (String line : results) {
            sendComponent(sender, line);
        }
    }

    public static void sendSignLookupComponents(CommandSender sender, Iterable<String> results) {
        for (String row : results) {
            String[] parts = row.split("\n", 2);
            if (!parts[0].isEmpty()) {
                sendComponent(sender, parts[0], parts.length == 2 ? parts[1] : null);
            }
        }
    }

    public static void sendMessage(CommandSender sender, String message) {
        if (sender == null || message == null) {
            return;
        }
        if (sender instanceof ConsoleCommandSender) {
            message = downsampleDarkAqua(message);
        }
        else if (sender instanceof Player && containsUrlCandidate(message)) {
            if (PaperAdapter.ADAPTER != null && PaperAdapter.ADAPTER.sendMessage(sender, message)) {
                return;
            }
            if (SpigotAdapter.ADAPTER != null) {
                SpigotAdapter.ADAPTER.sendMessage(sender, message);
                return;
            }
        }

        sender.sendMessage(message);
    }

    public static void sendLink(CommandSender sender, String label, String display, String url) {
        sendLink(sender, label, display, null, url);
    }

    public static void sendLink(CommandSender sender, String label, String display, String suffix, String url) {
        if (sender == null) {
            return;
        }
        String safeLabel = label == null ? "" : label;
        String safeDisplay = display == null ? "" : display;
        String safeSuffix = suffix == null ? "" : suffix;
        if (sender instanceof ConsoleCommandSender || !(sender instanceof Player) || !isValidHttpUrl(url)) {
            String plain = safeLabel + safeDisplay + safeSuffix;
            if (sender instanceof ConsoleCommandSender) {
                plain = downsampleDarkAqua(plain);
            }
            sender.sendMessage(plain);
            return;
        }

        if (PaperAdapter.ADAPTER != null && PaperAdapter.ADAPTER.sendLink(sender, safeLabel, safeDisplay, safeSuffix, url)) {
            return;
        }
        if (SpigotAdapter.ADAPTER == null) {
            sender.sendMessage(safeLabel + safeDisplay + safeSuffix);
            return;
        }

        if (safeSuffix.isEmpty()) {
            SpigotAdapter.ADAPTER.sendLink(sender, safeLabel, safeDisplay, url);
        }
        else {
            SpigotAdapter.ADAPTER.sendLink(sender, safeLabel, safeDisplay, safeSuffix, url);
        }
    }

    public static void sendLink(CommandSender sender, String prefix, Phrase phrase, String valueColor, String display, String url) {
        String safePrefix = prefix == null ? "" : prefix;
        String safeDisplay = display == null ? "" : display;
        String safeValueColor = valueColor == null ? "" : valueColor;
        String token = selectLinkTargetToken(phrase);
        boolean phraseColor = Color.WHITE.equals(safeValueColor) || Color.DARK_AQUA.equals(safeValueColor);
        String built = phraseColor
                ? Phrase.build(phrase, safeValueColor, token)
                : Phrase.build(phrase, token);
        int tokenIndex = built.indexOf(token);
        if (tokenIndex >= 0 && !safeDisplay.isEmpty()) {
            String before = built.substring(0, tokenIndex);
            String after = built.substring(tokenIndex + token.length());
            String label = safePrefix + before;
            String styledDisplay = (!safeValueColor.isEmpty() && !before.endsWith(safeValueColor))
                    ? safeValueColor + safeDisplay
                    : safeDisplay;
            String cleanAfter = after.indexOf(token) >= 0 ? after.replace(token, styledDisplay) : after;
            sendLink(sender, label, styledDisplay, cleanAfter, url);
            return;
        }
        String fallback = tokenIndex >= 0 ? built.replace(token, safeDisplay) : built;
        sendMessage(sender, safePrefix + fallback);
    }

    private static String selectLinkTargetToken(Phrase phrase) {
        String translated = phrase == null ? null : phrase.getTranslatedPhrase();
        String user = phrase == null ? null : phrase.getUserPhrase();
        String base = phrase == null ? null : phrase.getPhrase();
        String token = LINK_TARGET_TOKEN;
        int suffix = 0;
        while ((translated != null && translated.contains(token))
                || (user != null && user.contains(token))
                || (base != null && base.contains(token))) {
            token = "\u0007__CP_LINK_TARGET_" + suffix++ + "__\u0007";
        }
        return token;
    }

    public static void sendConsoleMessage(String string) {
        if (string != null) {
            string = downsampleDarkAqua(string);
        }
        Bukkit.getServer().getConsoleSender().sendMessage(string);
    }

    private static boolean containsUrlCandidate(String message) {
        if (message == null || message.length() < 4) {
            return false;
        }
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("http://") || lower.contains("https://") || lower.contains("www.");
    }

    private static boolean isValidHttpUrl(String url) {
        if (url == null) {
            return false;
        }
        String value = url.trim();
        if (value.isEmpty()) {
            return false;
        }
        boolean wasWww = value.regionMatches(true, 0, "www.", 0, 4);
        if (wasWww) {
            value = "https://" + value;
        }
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https"))
                    || host == null || host.isEmpty()) {
                return false;
            }
            boolean hasAlnum = false;
            for (int i = 0; i < host.length(); i++) {
                char ch = host.charAt(i);
                if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9')) {
                    hasAlnum = true;
                    break;
                }
            }
            if (!hasAlnum) {
                return false;
            }
            if (wasWww) {
                int dotAfterWww = host.indexOf('.', 4);
                return dotAfterWww > 4 && dotAfterWww < host.length() - 1;
            }
            return true;
        }
        catch (URISyntaxException e) {
            return false;
        }
    }

    public static void console(String string) {
        if (string.startsWith("-") || string.startsWith("[")) {
            Bukkit.getLogger().log(Level.INFO, string);
        }
        else {
            Bukkit.getLogger().log(Level.INFO, "[ServerProtect] " + string);
        }
    }

    public static void sendGlobalMessage(CommandSender user, String string) {
        if (user instanceof ConsoleCommandSender) {
            sendMessage(user, getPrefix() + Color.WHITE + string);
            return;
        }

        Server server = Bukkit.getServer();
        server.getConsoleSender().sendMessage("[ServerProtect] " + string);
        for (Player player : server.getOnlinePlayers()) {
            if (player.isOp() && !player.getName().equals(user.getName())) {
                sendMessage(player, Chat.getPrefix() + string);
            }
        }
        if (user instanceof Player) {
            if (((Player) user).isOnline()) {
                sendMessage(user, Chat.getPrefix() + string);
            }
        }
    }

}
