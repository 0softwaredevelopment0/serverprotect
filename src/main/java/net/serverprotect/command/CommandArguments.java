package net.serverprotect.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import net.serverprotect.command.parser.ActionParser;
import net.serverprotect.command.parser.MessageFilterParser;
import net.serverprotect.command.parser.RollbackStateParser;
import net.serverprotect.config.Config;
import net.serverprotect.config.core.ConfigSchema;

public final class CommandArguments {
    private static final Set<String> USER_KEYS = Set.of("u:", "user:", "users:", "p:");
    private static final Set<String> LIST_KEYS = Set.of("i:", "include:", "b:", "block:", "blocks:", "item:", "items:", "type:", "e:", "exclude:");
    private static final Set<String> SINGLE_KEYS = Set.of(
            "a:", "action:", "t:", "time:", "r:", "radius:",
            "c:", "coord:", "coords:", "cord:", "cords:", "coordinate:", "coordinates:", "cordinate:", "cordinates:", "location:", "position:"
    );
    private static final Set<String> FILTER_KEYS = Set.of("f:", "filter:");
    private static final Set<String> PAGINATION_KEYS = Set.of("rows:", "row:", "limit:", "page:");
    private static final List<String> VALUE_KEYS = List.of(
            "a:",
            "action:",
            "b:",
            "block:",
            "blocks:",
            "c:",
            "coord:",
            "coords:",
            "cord:",
            "cords:",
            "coordinate:",
            "coordinates:",
            "cordinate:",
            "cordinates:",
            "e:",
            "exclude:",
            "f:",
            "filter:",
            "i:",
            "include:",
            "item:",
            "items:",
            "limit:",
            "location:",
            "p:",
            "page:",
            "position:",
            "r:",
            "radius:",
            "row:",
            "rows:",
            "t:",
            "time:",
            "type:",
            "u:",
            "user:",
            "users:"
    );

    private CommandArguments() {
    }

    /**
     * Expands the public dash-style flags ({@code -u}, {@code -t}, {@code -r}, {@code -a}, {@code -i}, {@code -e},
     * {@code -f}, {@code -c}, {@code -p}, {@code --rows}, etc.) into the internal {@code key:value} tokens
     * understood by the option parsers. The first token (the subcommand) is preserved unchanged.
     */
    public static String[] normalizeDashFlags(String[] args) {
        if (args == null || args.length <= 1) {
            return args;
        }
        List<String> normalized = new ArrayList<>(args.length);
        normalized.add(args[0]);
        for (int index = 1; index < args.length; index++) {
            String raw = args[index];
            String key = dashFlagKey(normalize(raw));
            if (key == null) {
                normalized.add(raw);
                continue;
            }
            if (index + 1 < args.length && !isDashFlag(args[index + 1])) {
                normalized.add(key + args[++index]);
            }
            else {
                normalized.add(key);
            }
        }
        return normalized.toArray(new String[0]);
    }

    static boolean isDashFlag(String raw) {
        return dashFlagKey(normalize(raw)) != null;
    }

    static String dashFlagKey(String normalized) {
        return switch (normalized) {
            case "-u", "--user" -> "u:";
            case "-t", "--time" -> "t:";
            case "-r", "--radius" -> "r:";
            case "-a", "--action" -> "a:";
            case "-i", "--include", "-b", "--block" -> "i:";
            case "-e", "--exclude" -> "e:";
            case "-f", "--filter" -> "f:";
            case "-c", "--coord", "--coords", "--location", "--position" -> "c:";
            case "-p", "--page" -> "page:";
            case "-n", "--row", "--rows", "--limit" -> "rows:";
            default -> null;
        };
    }

    /**
     * Removes the configured tab-completion sentence from the arguments. The sentence may be split across
     * whitespace-separated tokens and may be attached to the end of a comma-separated value, so matching is done on
     * the joined option text and the remaining text is tokenized again.
     */
    public static String[] stripTabCompletionSentence(String[] args) {
        if (args == null || args.length <= 1) {
            return args;
        }
        String sentence = Config.getGlobal().TAB_COMPLETION_ALL_USERS;
        if (sentence == null || sentence.isBlank()) {
            sentence = ConfigSchema.DEFAULT_TAB_COMPLETION_ALL_USERS;
        }
        String joined = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        String lowerJoined = joined.toLowerCase(Locale.ROOT);
        String lowerSentence = sentence.trim().toLowerCase(Locale.ROOT);
        int first = lowerJoined.indexOf(lowerSentence);
        if (first < 0) {
            return args;
        }
        StringBuilder cleaned = new StringBuilder(joined.length());
        int cursor = 0;
        int match;
        while ((match = lowerJoined.indexOf(lowerSentence, cursor)) >= 0) {
            cleaned.append(joined, cursor, match);
            cursor = match + lowerSentence.length();
        }
        cleaned.append(joined, cursor, joined.length());
        List<String> tokens = new ArrayList<>(args.length);
        tokens.add(args[0]);
        String trimmed = cleaned.toString().trim();
        if (!trimmed.isEmpty()) {
            for (String token : trimmed.split("\\s+")) {
                if (!token.isEmpty()) {
                    tokens.add(token);
                }
            }
        }
        return tokens.toArray(new String[0]);
    }

    public static List<String> mergeSeparatedValues(List<String> args) {
        if (args == null || args.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> merged = new ArrayList<>(args.size());
        String pendingKey = null;
        for (String raw : args) {
            String token = raw == null ? "" : raw.trim();
            if (token.isEmpty()) {
                if (pendingKey != null) {
                    merged.add(pendingKey);
                    pendingKey = null;
                }
                continue;
            }
            String normalized = normalize(token);
            if (pendingKey != null) {
                if (!isLookupTerminator(normalized) || isSeparatedUserValue(pendingKey, normalized)) {
                    merged.add(pendingKey + token);
                    pendingKey = null;
                    continue;
                }
                merged.add(pendingKey);
                pendingKey = null;
            }
            if (isValueKey(normalized)) {
                pendingKey = token;
                continue;
            }
            merged.add(token);
        }
        if (pendingKey != null) {
            merged.add(pendingKey);
        }
        return merged;
    }

    public static boolean isLookupTerminator(String raw) {
        String normalized = normalize(raw);
        if (!normalized.isEmpty() && isReservedUserToken(normalized)) {
            return true;
        }
        for (String key : VALUE_KEYS) {
            if (normalized.startsWith(key)) {
                return true;
            }
        }
        return false;
    }

    public static List<String> valueKeys() {
        return VALUE_KEYS;
    }

    private static boolean isValueKey(String normalized) {
        return VALUE_KEYS.contains(normalized);
    }

    private static boolean isSeparatedUserValue(String key, String value) {
        return !value.startsWith("#") && USER_KEYS.contains(normalize(key)) && isReservedUserToken(value);
    }

    private static boolean isReservedUserToken(String normalized) {
        if (normalized.contains(":")) {
            return false;
        }
        return "#global".equals(normalized)
                || "#container".equals(normalized)
                || ActionParser.isModifier(normalized)
                || RollbackStateParser.isModifier(normalized)
                || MessageFilterParser.isLookupTerminator(normalized);
    }

    public static boolean isCountFlag(String normalized) {
        return "#count".equals(normalized) || "#sum".equals(normalized) || "count".equals(normalized) || "sum".equals(normalized);
    }

    public static String findUnknownKeyValueArgument(String[] args, boolean allowMessageFilter, boolean allowPaginationKeys) {
        if (args == null || args.length <= 1) {
            return null;
        }
        KeyContinuation continuation = KeyContinuation.NONE;
        for (int index = 1; index < args.length; index++) {
            String raw = args[index];
            String normalized = normalize(raw);
            if (normalized.isEmpty()) {
                continue;
            }
            if (continuation == KeyContinuation.LIST) {
                if (!startsWithKey(normalized, VALUE_KEYS)) {
                    continuation = normalized.endsWith(",") ? KeyContinuation.LIST : KeyContinuation.NONE;
                    continue;
                }
                continuation = KeyContinuation.NONE;
            }
            else if (continuation == KeyContinuation.USER) {
                if (!isLookupTerminator(normalized)) {
                    continuation = normalized.endsWith(",") ? KeyContinuation.USER : KeyContinuation.NONE;
                    continue;
                }
                continuation = KeyContinuation.NONE;
            }
            else if (continuation == KeyContinuation.SINGLE_RADIUS) {
                continuation = KeyContinuation.NONE;
                if (!startsWithKey(normalized, VALUE_KEYS) && (normalized.indexOf(':') < 0 || normalized.startsWith("#"))) {
                    continue;
                }
            }
            else if (continuation == KeyContinuation.SINGLE_PAGE) {
                continuation = KeyContinuation.NONE;
                if (!startsWithKey(normalized, VALUE_KEYS) && (normalized.indexOf(':') < 0 || isPageRowsPair(normalized))) {
                    continue;
                }
            }
            else if (continuation == KeyContinuation.SINGLE) {
                continuation = KeyContinuation.NONE;
                if (!startsWithKey(normalized, VALUE_KEYS) && normalized.indexOf(':') < 0) {
                    continue;
                }
            }

            if (normalized.indexOf(':') < 0) {
                continue;
            }

            String matchedPrefix = findMatchingPrefix(normalized, USER_KEYS);
            if (matchedPrefix != null) {
                String value = normalized.substring(matchedPrefix.length());
                if (value.isEmpty() || value.endsWith(",")) {
                    continuation = KeyContinuation.USER;
                }
                continue;
            }

            matchedPrefix = findMatchingPrefix(normalized, LIST_KEYS);
            if (matchedPrefix != null) {
                String value = normalized.substring(matchedPrefix.length());
                if (value.isEmpty() || value.endsWith(",")) {
                    continuation = KeyContinuation.LIST;
                }
                continue;
            }

            matchedPrefix = findMatchingPrefix(normalized, SINGLE_KEYS);
            if (matchedPrefix != null) {
                if (normalized.length() == matchedPrefix.length()) {
                    continuation = (matchedPrefix.equals("r:") || matchedPrefix.equals("radius:"))
                            ? KeyContinuation.SINGLE_RADIUS
                            : KeyContinuation.SINGLE;
                }
                continue;
            }

            if (allowMessageFilter && findMatchingPrefix(normalized, FILTER_KEYS) != null) {
                continue;
            }

            if (allowPaginationKeys) {
                matchedPrefix = findMatchingPrefix(normalized, PAGINATION_KEYS);
                if (matchedPrefix != null) {
                    if (normalized.length() == matchedPrefix.length()) {
                        continuation = "page:".equals(matchedPrefix) ? KeyContinuation.SINGLE_PAGE : KeyContinuation.SINGLE;
                    }
                    continue;
                }
            }

            return raw.trim();
        }
        return null;
    }

    private static boolean isPageRowsPair(String normalized) {
        int colon = normalized.indexOf(':');
        if (colon <= 0 || colon >= normalized.length() - 1 || normalized.indexOf(':', colon + 1) >= 0) {
            return false;
        }
        return isAsciiDigits(normalized, 0, colon) && isAsciiDigits(normalized, colon + 1, normalized.length());
    }

    private static boolean isAsciiDigits(String value, int start, int end) {
        for (int i = start; i < end; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return start < end;
    }

    private static boolean startsWithKey(String normalized, Iterable<String> keys) {
        return findMatchingPrefix(normalized, keys) != null;
    }

    private static String findMatchingPrefix(String normalized, Iterable<String> prefixes) {
        for (String prefix : prefixes) {
            if (normalized.startsWith(prefix)) {
                return prefix;
            }
        }
        return null;
    }

    private enum KeyContinuation {
        NONE,
        LIST,
        USER,
        SINGLE,
        SINGLE_PAGE,
        SINGLE_RADIUS
    }

    static String normalize(String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT).replace("\\", "").replace("'", "");
    }
}
