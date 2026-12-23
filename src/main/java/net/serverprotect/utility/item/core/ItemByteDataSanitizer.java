package net.serverprotect.utility.item.core;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.bukkit.util.io.BukkitObjectOutputStream;

import net.serverprotect.config.ConfigHandler;
import net.serverprotect.utility.ErrorReporter;

/**
 * Serializes Bukkit metadata to bytes and sanitizes unsupported registry-backed
 * types when serialization fails.
 */
public final class ItemByteDataSanitizer {

    private static final Object UNSERIALIZABLE_VALUE = new Object();
    private static final Logger LOGGER = Logger.getLogger("ServerProtect");
    private static final int MAX_SANITIZE_ATTEMPTS = 2;
    private static final Pattern TYPE_TOKEN_PATTERN = Pattern.compile("([A-Za-z_$][A-Za-z0-9_$\\.]*)\\{");
    private static final Pattern REGISTRY_LOCATION_PATTERN = Pattern.compile("location=([^,\\]\\s]+)");

    private static final class FailureContext {

        private final Set<String> typeTokens;
        private final String registryLocation;

        private FailureContext(Set<String> typeTokens, String registryLocation) {
            this.typeTokens = typeTokens;
            this.registryLocation = registryLocation;
        }
    }

    private static final class SanitizationResult {

        private final Object value;
        private final boolean modified;

        private SanitizationResult(Object value, boolean modified) {
            this.value = value;
            this.modified = modified;
        }
    }

    private ItemByteDataSanitizer() {
        throw new IllegalStateException("Utility class");
    }

    public static byte[] convertByteData(Object data) {
        if (data == null) {
            return null;
        }

        try {
            return serializeByteData(data);
        }
        catch (Exception initialException) {
            Object workingData = data;
            Exception failure = initialException;
            Set<String> problematicTypes = new LinkedHashSet<>();
            String registryLocation = null;
            boolean sanitized = false;

            for (int attempt = 0; attempt < MAX_SANITIZE_ATTEMPTS; attempt++) {
                FailureContext failureContext = parseSerializationFailure(failure);
                problematicTypes.addAll(failureContext.typeTokens);
                if (registryLocation == null && failureContext.registryLocation != null) {
                    registryLocation = failureContext.registryLocation;
                }

                if (problematicTypes.isEmpty()) {
                    break;
                }

                Set<Object> active = Collections.newSetFromMap(new IdentityHashMap<>());
                SanitizationResult sanitizationResult = sanitizeByteData(workingData, problematicTypes, active);
                if (!sanitizationResult.modified || sanitizationResult.value == UNSERIALIZABLE_VALUE) {
                    break;
                }

                sanitized = true;
                workingData = sanitizationResult.value;

                try {
                    byte[] result = serializeByteData(workingData);
                    if (ConfigHandler.EDITION_BRANCH.contains("-dev")) {
                        logSanitizedMetadata(problematicTypes, registryLocation);
                    }
                    return result;
                }
                catch (Exception retryException) {
                    failure = retryException;
                }
            }

            if (sanitized && ConfigHandler.EDITION_BRANCH.contains("-dev")) {
                LOGGER.warning("ServerProtect failed to serialize metadata after targeted type sanitization.");
            }
            ErrorReporter.report(failure, ConfigHandler.EDITION_BRANCH.contains("-dev"));
        }

        return null;
    }

    private static byte[] serializeByteData(Object data) throws Exception {
        try (ByteArrayOutputStream byteStream = new ByteArrayOutputStream(); BukkitObjectOutputStream objectStream = new BukkitObjectOutputStream(byteStream)) {
            objectStream.writeObject(data);
            objectStream.flush();
            return byteStream.toByteArray();
        }
    }

    private static FailureContext parseSerializationFailure(Throwable throwable) {
        Set<String> typeTokens = new LinkedHashSet<>();
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        String registryLocation = null;
        Throwable current = throwable;
        while (current != null && visited.add(current)) {
            String message = current.getMessage();
            if (message != null) {
                Matcher typeMatcher = TYPE_TOKEN_PATTERN.matcher(message);
                while (typeMatcher.find()) {
                    addTypeToken(typeTokens, typeMatcher.group(1));
                }

                if (registryLocation == null) {
                    Matcher locationMatcher = REGISTRY_LOCATION_PATTERN.matcher(message);
                    if (locationMatcher.find()) {
                        registryLocation = locationMatcher.group(1);
                    }
                }
            }

            for (StackTraceElement frame : current.getStackTrace()) {
                if ("serialize".equals(frame.getMethodName())) {
                    addTypeToken(typeTokens, frame.getClassName());
                }
            }

            current = current.getCause();
        }

        return new FailureContext(typeTokens, registryLocation);
    }

    private static void addTypeToken(Set<String> typeTokens, String token) {
        String normalizedToken = normalizeTypeToken(token);
        if (normalizedToken != null) {
            typeTokens.add(normalizedToken);
        }
    }

    private static String normalizeTypeToken(String token) {
        if (token == null) {
            return null;
        }

        String normalized = token.trim();
        if (normalized.isEmpty()) {
            return null;
        }

        int dotIndex = normalized.lastIndexOf('.');
        if (dotIndex >= 0 && dotIndex + 1 < normalized.length()) {
            normalized = normalized.substring(dotIndex + 1);
        }

        int dollarIndex = normalized.lastIndexOf('$');
        if (dollarIndex >= 0 && dollarIndex + 1 < normalized.length()) {
            normalized = normalized.substring(dollarIndex + 1);
        }

        StringBuilder safeToken = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char currentChar = normalized.charAt(i);
            if ((currentChar >= 'A' && currentChar <= 'Z') || (currentChar >= 'a' && currentChar <= 'z') || (currentChar >= '0' && currentChar <= '9') || currentChar == '_') {
                safeToken.append(currentChar);
            }
        }

        if (safeToken.length() == 0) {
            return null;
        }

        return safeToken.toString().toLowerCase(Locale.ROOT);
    }

    private static boolean isProblematicType(Object value, Set<String> problematicTypes) {
        Class<?> valueType = value.getClass();
        if (value instanceof String || value instanceof Boolean || value instanceof Character || value instanceof UUID || valueType.isArray()
                || (value instanceof Number && valueType.getModule() == Number.class.getModule())) {
            return false;
        }

        String typeToken = normalizeTypeToken(valueType.getSimpleName());
        if (typeToken == null) {
            return false;
        }

        for (String problematicType : problematicTypes) {
            if (typeToken.startsWith(problematicType)) {
                return true;
            }
        }

        return false;
    }

    private static SanitizationResult sanitizeByteData(Object data, Set<String> problematicTypes, Set<Object> active) {
        if (data == null) {
            return new SanitizationResult(null, false);
        }

        if (!(data instanceof Map<?, ?>) && !(data instanceof List<?>) && !(data instanceof Set<?>) && !(data instanceof Object[])) {
            return isProblematicType(data, problematicTypes) ? new SanitizationResult(UNSERIALIZABLE_VALUE, true) : new SanitizationResult(data, false);
        }
        if (!active.add(data)) {
            return new SanitizationResult(UNSERIALIZABLE_VALUE, true);
        }

        try {
            return sanitizeByteDataContainer(data, problematicTypes, active);
        }
        finally {
            active.remove(data);
        }
    }

    private static SanitizationResult sanitizeByteDataContainer(Object data, Set<String> problematicTypes, Set<Object> active) {
        if (data instanceof Map<?, ?>) {
            Map<?, ?> sourceMap = (Map<?, ?>) data;
            Map<Object, Object> sanitizedMap = new LinkedHashMap<>();
            boolean modified = false;
            for (Map.Entry<?, ?> entry : sourceMap.entrySet()) {
                SanitizationResult sanitizedKey = sanitizeByteData(entry.getKey(), problematicTypes, active);
                SanitizationResult sanitizedValue = sanitizeByteData(entry.getValue(), problematicTypes, active);
                if (sanitizedKey.value == UNSERIALIZABLE_VALUE || sanitizedValue.value == UNSERIALIZABLE_VALUE) {
                    modified = true;
                    continue;
                }

                modified |= sanitizedKey.modified || sanitizedValue.modified;
                sanitizedMap.put(sanitizedKey.value, sanitizedValue.value);
            }

            if (!modified) {
                return new SanitizationResult(data, false);
            }

            return new SanitizationResult(sanitizedMap, true);
        }

        if (data instanceof List<?>) {
            List<?> sourceList = (List<?>) data;
            List<Object> sanitizedList = new ArrayList<>(sourceList.size());
            boolean modified = false;
            for (Object value : sourceList) {
                SanitizationResult sanitizedValue = sanitizeByteData(value, problematicTypes, active);
                if (sanitizedValue.value == UNSERIALIZABLE_VALUE) {
                    sanitizedList.add(null);
                    modified = true;
                }
                else {
                    sanitizedList.add(sanitizedValue.value);
                    modified |= sanitizedValue.modified;
                }
            }

            if (!modified) {
                return new SanitizationResult(data, false);
            }

            return new SanitizationResult(sanitizedList, true);
        }

        if (data instanceof Set<?>) {
            Set<Object> sanitizedSet = new LinkedHashSet<>();
            boolean modified = false;
            for (Object value : (Set<?>) data) {
                SanitizationResult sanitizedValue = sanitizeByteData(value, problematicTypes, active);
                if (sanitizedValue.value != UNSERIALIZABLE_VALUE) {
                    sanitizedSet.add(sanitizedValue.value);
                }
                modified |= sanitizedValue.modified;
            }
            return new SanitizationResult(modified ? sanitizedSet : data, modified);
        }

        Object[] sourceArray = (Object[]) data;
        Object[] sanitizedArray = sourceArray.clone();
        Class<?> componentType = sourceArray.getClass().getComponentType();
        boolean modified = false;
        for (int index = 0; index < sourceArray.length; index++) {
            SanitizationResult sanitizedValue = sanitizeByteData(sourceArray[index], problematicTypes, active);
            Object value = sanitizedValue.value == UNSERIALIZABLE_VALUE ? null : sanitizedValue.value;
            if (value != null && !componentType.isInstance(value)) {
                sanitizedArray = Arrays.copyOf(sanitizedArray, sanitizedArray.length, Object[].class);
                componentType = Object.class;
            }
            sanitizedArray[index] = value;
            modified |= sanitizedValue.modified;
        }
        return new SanitizationResult(modified ? sanitizedArray : data, modified);
    }

    private static void logSanitizedMetadata(Set<String> problematicTypes, String registryLocation) {
        StringBuilder message = new StringBuilder("ServerProtect sanitized unsupported metadata during byte serialization (types: ");
        message.append(String.join(", ", problematicTypes));
        if (registryLocation != null) {
            message.append(", missing key: ").append(registryLocation);
        }
        message.append(").");
        LOGGER.warning(message.toString());
    }
}
