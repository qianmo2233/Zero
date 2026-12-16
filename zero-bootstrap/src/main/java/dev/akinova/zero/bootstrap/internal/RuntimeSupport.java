package dev.akinova.zero.bootstrap.internal;

import dev.akinova.zero.api.text.LocaleResolver;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Locale;
import org.bukkit.plugin.java.JavaPlugin;

/** Small composition-root helpers that do not belong in the activation state machine. */
final class RuntimeSupport {

    private RuntimeSupport() {}

    /**
     * Locates the plugin JAR. A test harness or a generated subclass may have no code source, so
     * the walk continues to the first superclass that does, stopping before the server framework.
     */
    static Path pluginLocation(JavaPlugin plugin) {
        try {
            for (Class<?> type = plugin.getClass();
                    type != null && type != Object.class;
                    type = type.getSuperclass()) {
                String name = type.getName();
                if (name.startsWith("org.bukkit.") || name.startsWith("java.")) {
                    break;
                }
                var source = type.getProtectionDomain().getCodeSource();
                if (source != null && source.getLocation() != null) {
                    return Path.of(source.getLocation().toURI());
                }
            }
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED,
                    "Cannot locate the plugin JAR for " + plugin.getName());
        } catch (URISyntaxException failure) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED,
                    "Cannot locate the plugin JAR for " + plugin.getName(),
                    failure);
        }
    }

    static LocaleResolver localeResolver(ZeroSettings settings) {
        return settings.localeResolver() == null
                ? LocaleResolver.playerLocale(settings.localeFallback())
                : settings.localeResolver();
    }

    static String namespace(JavaPlugin plugin) {
        String name = plugin.getName().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        if (name.isEmpty()) {
            throw new ZeroException(
                    ErrorCode.DECLARATION_FAILED,
                    "The plugin name cannot form a message namespace");
        }
        return name;
    }
}
