package net.serverprotect.config;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import net.serverprotect.ServerProtect;

/**
 * Converts legacy YAML-style ServerProtect files to TOML on first startup.
 * The legacy files were not real YAML: each line contained a bare {@code key: value}
 * pair. This class rewrites those pairs as {@code key = value} and removes the
 * legacy file once the TOML file has been written successfully.
 */
public final class ConfigMigration {

    private ConfigMigration() {
        throw new IllegalStateException("Utility class");
    }

    public static void migrate(File dataFolder) throws IOException {
        if (dataFolder == null) {
            return;
        }

        Path folder = dataFolder.toPath();
        Files.createDirectories(folder);

        migrateFile(new File(dataFolder, ConfigFile.LEGACY_CONFIG), new File(dataFolder, ConfigFile.CONFIG));
        migrateFile(new File(dataFolder, ConfigFile.LEGACY_LANGUAGE), new File(dataFolder, ConfigFile.LANGUAGE));
        migrateFile(new File(dataFolder, ConfigFile.LEGACY_LANGUAGE_CACHE), new File(dataFolder, ConfigFile.LANGUAGE_CACHE));

        File[] files = dataFolder.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile() || name.startsWith(".") || name.equals(ConfigFile.LEGACY_CONFIG) || name.equals(ConfigFile.LEGACY_LANGUAGE)
                    || !(name.endsWith(".yml") || name.endsWith(".yaml"))) {
                continue;
            }
            String baseName = name.endsWith(".yaml") ? name.substring(0, name.length() - ".yaml".length()) : name.substring(0, name.length() - ".yml".length());
            migrateFile(file, new File(dataFolder, baseName + ".toml"));
        }
    }

    private static void migrateFile(File legacy, File target) throws IOException {
        if (!legacy.isFile() || target.exists()) {
            return;
        }

        byte[] data = Files.readAllBytes(legacy.toPath());
        byte[] converted = convert(data).getBytes(StandardCharsets.UTF_8);
        DatabaseConfigWriter.writeAtomically(target.toPath(), converted);

        try {
            ServerProtect.getInstance().getLogger().info("Migrated " + legacy.getName() + " to " + target.getName() + ".");
        }
        catch (Throwable ignored) {
            // Logging must never block a successful conversion.
        }

        Files.delete(legacy.toPath());
    }

    static String convert(byte[] data) {
        String content = new String(data, StandardCharsets.UTF_8);
        String[] lines = content.split("\r\n|\r|\n", -1);
        List<String> converted = new ArrayList<>(lines.length + 1);

        boolean firstLine = true;
        for (String line : lines) {
            if (firstLine) {
                firstLine = false;
                if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                    line = line.substring(1);
                }
            }

            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                converted.add(trimmed);
                continue;
            }

            int split = line.indexOf(':');
            if (split < 0) {
                // Already TOML (or an unknown line); keep it unchanged.
                converted.add(line);
                continue;
            }

            String key = line.substring(0, split).trim();
            if (key.isEmpty()) {
                converted.add(line);
                continue;
            }

            String rawValue = line.substring(split + 1);
            int valueStart = 0;
            while (valueStart < rawValue.length() && Character.isWhitespace(rawValue.charAt(valueStart))) {
                valueStart++;
            }
            int commentIndex = DatabaseConfigWriter.findComment(rawValue, valueStart);
            String comment = "";
            if (commentIndex >= 0) {
                comment = " " + rawValue.substring(commentIndex).trim();
                rawValue = rawValue.substring(0, commentIndex);
            }

            String value = rawValue.trim();
            if (value.isEmpty()) {
                value = "\"\"";
            }
            else if (!isQuoted(value) && !isTomlLiteral(value)) {
                value = "\"" + ConfigFile.escapeQuotedValue(value) + "\"";
            }

            converted.add(key + " = " + value + comment);
        }

        return String.join(Config.LINE_SEPARATOR, converted);
    }

    private static boolean isQuoted(String value) {
        if (value.length() < 2) {
            return false;
        }
        char quote = value.charAt(0);
        return (quote == '"' || quote == '\'') && value.charAt(value.length() - 1) == quote;
    }

    private static boolean isTomlLiteral(String value) {
        return value.equals("true") || value.equals("false") || value.matches("-?[0-9]+");
    }
}
