package net.serverprotect.paper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
import net.serverprotect.config.core.ConfigSchema;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.repository.RemoteRepository;

/**
 * Paper plugin loader.
 * <p>
 * Replaces the legacy {@code libraries} entry from plugin.yml by resolving the DuckDB JDBC driver
 * through Paper's {@link MavenLibraryResolver} before the plugin classloader is created.
 */
public final class ServerProtectLoader implements PluginLoader {

    private static final String DUCKDB_GROUP_ID = "org.duckdb";
    private static final String DUCKDB_ARTIFACT_ID = "duckdb_jdbc";
    private static final String CONFIG_FILE = "config.toml";
    private static final String DUCKDB_VERSION_KEY = "duckdb-version";

    @Override
    public void classloader(PluginClasspathBuilder classpathBuilder) {
        String duckdbVersion = readDuckdbVersion(classpathBuilder.getContext().getDataDirectory());
        if (duckdbVersion == null || duckdbVersion.isEmpty()) {
            duckdbVersion = ConfigSchema.defaultValue(DUCKDB_VERSION_KEY);
        }
        if (duckdbVersion == null || duckdbVersion.isEmpty()) {
            throw new IllegalStateException("Unable to determine the DuckDB version from " + CONFIG_FILE);
        }

        MavenLibraryResolver resolver = new MavenLibraryResolver();
        resolver.addDependency(new Dependency(new DefaultArtifact(DUCKDB_GROUP_ID, DUCKDB_ARTIFACT_ID, "jar", duckdbVersion), null));
        resolver.addRepository(new RemoteRepository.Builder("central", "default", MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR).build());
        classpathBuilder.addLibrary(resolver);
    }

    private static String readDuckdbVersion(Path dataDirectory) {
        if (dataDirectory == null) {
            return null;
        }
        Path configPath = dataDirectory.resolve(CONFIG_FILE);
        if (!Files.isRegularFile(configPath)) {
            return null;
        }
        try {
            List<String> lines = Files.readAllLines(configPath, StandardCharsets.UTF_8);
            for (String line : lines) {
                String trimmed = line.strip();
                if (trimmed.startsWith("\uFEFF")) {
                    trimmed = trimmed.substring(1).strip();
                }
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int split = trimmed.indexOf('=');
                if (split < 0) {
                    continue;
                }
                String key = unquote(trimmed.substring(0, split).strip());
                if (!DUCKDB_VERSION_KEY.equals(key)) {
                    continue;
                }
                return unquote(stripComment(trimmed.substring(split + 1).strip()));
            }
        }
        catch (IOException e) {
            java.util.logging.Logger.getLogger(ServerProtectLoader.class.getName()).log(java.util.logging.Level.WARNING, "Unable to read " + configPath, e);
        }
        return null;
    }

    private static String stripComment(String value) {
        boolean quoted = false;
        char quote = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (quoted) {
                if (c == quote) {
                    quoted = false;
                }
            }
            else if (c == '"' || c == '\'') {
                quoted = true;
                quote = c;
            }
            else if (c == '#') {
                return value.substring(0, i).strip();
            }
        }
        return value;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1).strip();
            }
        }
        return value;
    }
}
