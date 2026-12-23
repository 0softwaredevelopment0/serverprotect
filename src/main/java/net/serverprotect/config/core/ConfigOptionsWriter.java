package net.serverprotect.config.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.Map;

import net.serverprotect.config.Config;
import net.serverprotect.config.ConfigFile;

/**
 * Appends missing default options and their comments to a TOML config file.
 */
public final class ConfigOptionsWriter {

    private ConfigOptionsWriter() {
        throw new IllegalStateException("Config class");
    }

    public static void addMissingOptions(final Config config, final File file) throws IOException {
        final boolean writeHeader = !file.exists() || file.length() == 0;
        StringBuilder additions = new StringBuilder();
        if (writeHeader) {
            additions.append(ConfigSchema.DEFAULT_FILE_HEADER).append(ConfigSchema.LINE_SEPARATOR);
        }

        for (Map.Entry<String, String> entry : ConfigSchema.defaults().entrySet()) {
            String key = entry.getKey();
            if (config.hasOption(key)) {
                continue;
            }

            String defaultValue = entry.getValue();
            if (key.equals("database-type") && !writeHeader) {
                defaultValue = ConfigSchema.parseBoolean(config.getRawOption("use-mysql"), false) ? "mysql" : "sqlite";
            }

            String[] header = ConfigSchema.header(key);
            if (header != null) {
                additions.append(ConfigSchema.LINE_SEPARATOR);
                for (String headerLine : header) {
                    additions.append(headerLine).append(ConfigSchema.LINE_SEPARATOR);
                }
            }

            additions.append(key).append(" = ").append(ConfigFile.toTomlValue(defaultValue)).append(ConfigSchema.LINE_SEPARATOR);
        }

        if (additions.length() > 0) {
            Files.writeString(file.toPath(), additions, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
    }
}
