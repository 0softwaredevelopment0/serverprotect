package net.serverprotect.paper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import java.util.logging.Level;

import io.papermc.paper.plugin.loader.PluginClasspathBuilder;
import io.papermc.paper.plugin.loader.PluginLoader;
import io.papermc.paper.plugin.loader.library.impl.MavenLibraryResolver;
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
    private static final String DUCKDB_VERSION_RESOURCE = "/duckdb.properties";
    private static final String DUCKDB_VERSION_KEY = "duckdb.version";

    @Override
    public void classloader(PluginClasspathBuilder classpathBuilder) {
        String duckdbVersion = readDuckdbVersion();
        if (duckdbVersion == null || duckdbVersion.isEmpty()) {
            throw new IllegalStateException("Unable to determine the DuckDB version from " + DUCKDB_VERSION_RESOURCE);
        }

        MavenLibraryResolver resolver = new MavenLibraryResolver();
        resolver.addDependency(new Dependency(new DefaultArtifact(DUCKDB_GROUP_ID, DUCKDB_ARTIFACT_ID, "jar", duckdbVersion), null));
        resolver.addRepository(new RemoteRepository.Builder("central", "default", MavenLibraryResolver.MAVEN_CENTRAL_DEFAULT_MIRROR).build());
        classpathBuilder.addLibrary(resolver);
    }

    private static String readDuckdbVersion() {
        Properties properties = new Properties();
        try (InputStream stream = ServerProtectLoader.class.getResourceAsStream(DUCKDB_VERSION_RESOURCE)) {
            if (stream == null) {
                return null;
            }
            properties.load(stream);
        }
        catch (IOException e) {
            java.util.logging.Logger.getLogger(ServerProtectLoader.class.getName()).log(Level.SEVERE, "Unable to read " + DUCKDB_VERSION_RESOURCE, e);
            return null;
        }

        return properties.getProperty(DUCKDB_VERSION_KEY);
    }
}
