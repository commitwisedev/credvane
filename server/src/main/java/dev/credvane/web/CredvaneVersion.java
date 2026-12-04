package dev.credvane.web;

import jakarta.inject.Singleton;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * The version this build of Credvane shows: the release tag for release images (the build passes
 * {@code -PcredvaneVersion}), {@code main-<commit>} for images built from main, and {@code dev} otherwise.
 */
@Singleton
public class CredvaneVersion {

    private final String version;

    public CredvaneVersion() {
        this.version = read();
    }

    public String get() {
        return version;
    }

    private static String read() {
        try (InputStream in = CredvaneVersion.class.getResourceAsStream("/credvane-version.properties")) {
            if (in == null) {
                return "dev";
            }
            Properties properties = new Properties();
            properties.load(in);
            String value = properties.getProperty("version", "").trim();
            return value.isEmpty() ? "dev" : value;
        } catch (IOException e) {
            return "dev";
        }
    }
}
