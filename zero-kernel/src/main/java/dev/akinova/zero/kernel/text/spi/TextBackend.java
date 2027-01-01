package dev.akinova.zero.kernel.text.spi;

import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.Text;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;

/**
 * The text port: catalog loading, locale lookup and MiniMessage rendering. The only implementation
 * ships in {@code bukkit.text}.
 *
 * <p>Lifecycle: loaded by the composition root during activation and on explicit reload.
 *
 * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#ASYNC} for {@link
 * #load(Path, Locale)}; {@link dev.akinova.zero.kernel.runtime.spi.Affinity#CALLER} for {@link
 * #render(Text, List, Locale)}.
 *
 * @since 0.1.0
 */
public interface TextBackend {

    /**
     * Loads or reloads the catalog directory. A missing directory produces a catalog warning and an
     * empty catalog; a malformed file keeps the previously loaded catalog.
     */
    void load(Path catalogDirectory, Locale fallback);

    /** Number of loaded message entries across all locales. */
    int messageCount();

    /**
     * Whether a path is present in the loaded catalog. The default implementation cannot inspect
     * arbitrary backends and reports {@code false}, so callers use their fallback text.
     */
    default boolean hasMessage(String path) {
        return false;
    }

    /**
     * Whether a path is present in the catalog for one locale, following the same fallback chain
     * {@link #render(Text, List, Locale)} uses. The default implementation ignores the locale and
     * delegates to {@link #hasMessage(String)}, which keeps custom backends source compatible while
     * locale-aware backends override it.
     *
     * @param path the catalog path
     * @param locale the requested locale; {@code null} means the fallback locale
     * @return {@code true} when rendering that path in that locale resolves a catalog entry
     * @since 0.10.0
     */
    default boolean hasMessage(String path, Locale locale) {
        return hasMessage(path);
    }

    /**
     * Renders a text value for a locale. Missing keys fall back through the locale chain and then
     * render as the key itself; they never throw.
     */
    Component render(Text text, List<Arg> args, Locale requested);
}
