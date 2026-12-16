package dev.akinova.zero.api.text;

import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.MessageKey;
import dev.akinova.zero.kernel.text.Text;
import dev.akinova.zero.kernel.text.spi.TextBackend;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;

/**
 * The plugin's message facade, bound to one namespace and one catalog directory. Messages are
 * rendered in each recipient's {@linkplain LocaleResolver resolved locale} and fall back through
 * the plugin fallback locale; a missing key renders as the key and logs one warning, never an
 * exception.
 *
 * <p>Lifecycle: created by the composition root, reloaded explicitly; the backend is loaded during
 * activation.
 *
 * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#CALLER} for rendering;
 * sending follows the audience's own thread contract (players expect the server thread); {@link
 * dev.akinova.zero.kernel.runtime.spi.Affinity#CALLER} for {@link #reload()}, which performs file
 * I/O on the calling thread.
 *
 * @since 0.1.0
 */
public final class Messages {

    private static final String NAMESPACE_PATTERN = "[a-z0-9_-]+";

    /** The fade-in duration used when {@link #sendTitle} is called without explicit times. */
    private static final Duration DEFAULT_FADE_IN = Duration.ofMillis(500);

    /** The stay duration used when {@link #sendTitle} is called without explicit times. */
    private static final Duration DEFAULT_STAY = Duration.ofSeconds(3);

    /** The fade-out duration used when {@link #sendTitle} is called without explicit times. */
    private static final Duration DEFAULT_FADE_OUT = Duration.ofSeconds(1);

    private final String namespace;
    private final TextBackend backend;
    private final Locale fallback;
    private final LocaleResolver localeResolver;
    private final Path catalogDirectory;

    /** Creates a facade with the default per-player locale resolver. */
    public Messages(String namespace, TextBackend backend, Locale fallback, Path catalogDirectory) {
        this(namespace, backend, fallback, LocaleResolver.playerLocale(fallback), catalogDirectory);
    }

    /**
     * Creates a facade with an explicit locale resolver.
     *
     * @param namespace the plugin namespace used by {@link #key(String)}
     * @param backend the rendering backend
     * @param fallback the locale used when the resolver returns {@code null}
     * @param localeResolver the per-recipient locale resolver
     * @param catalogDirectory the catalog directory relative to the plugin data folder
     * @since 0.2.0
     */
    public Messages(
            String namespace,
            TextBackend backend,
            Locale fallback,
            LocaleResolver localeResolver,
            Path catalogDirectory) {
        Objects.requireNonNull(namespace, "namespace");
        if (!namespace.matches(NAMESPACE_PATTERN)) {
            throw new IllegalArgumentException("Invalid message namespace: " + namespace);
        }
        this.namespace = namespace;
        this.backend = Objects.requireNonNull(backend, "backend");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        this.localeResolver = Objects.requireNonNull(localeResolver, "localeResolver");
        this.catalogDirectory = Objects.requireNonNull(catalogDirectory, "catalogDirectory");
    }

    /** Creates a key in this plugin's namespace. */
    public MessageKey key(String path) {
        return new MessageKey(namespace, path);
    }

    /**
     * Reloads the catalog and returns the number of loaded entries. The call reads the catalog
     * directory on the calling thread; schedule it off the main thread when the directory is large.
     */
    public int reload() {
        backend.load(catalogDirectory, fallback);
        return backend.messageCount();
    }

    /** Renders a text value with the fallback locale. */
    public Component render(Text text, Arg... args) {
        Objects.requireNonNull(text, "text");
        return backend.render(text, mergedArguments(text, args), fallback);
    }

    /** Renders a catalog key with the fallback locale. */
    public Component render(MessageKey key, Arg... args) {
        return render(Text.key(key), args);
    }

    /**
     * Renders a text value in an explicit locale.
     *
     * @param text the text to render
     * @param locale the locale to render in
     * @param args arguments that override arguments carried by {@code text}
     * @return the rendered component
     * @since 0.3.0
     */
    public Component render(Text text, Locale locale, Arg... args) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(locale, "locale");
        return backend.render(text, mergedArguments(text, args), locale);
    }

    /**
     * Renders a catalog key in an explicit locale.
     *
     * @param key the catalog key
     * @param locale the locale to render in
     * @param args named arguments
     * @return the rendered component
     * @since 0.3.0
     */
    public Component render(MessageKey key, Locale locale, Arg... args) {
        return render(Text.key(key), locale, args);
    }

    /** Renders a text value for the audience's locale. */
    public Component render(Audience audience, Text text, Arg... args) {
        Objects.requireNonNull(text, "text");
        return backend.render(text, mergedArguments(text, args), localeOf(audience));
    }

    /** Renders a catalog key for the audience's locale. */
    public Component render(Audience audience, MessageKey key, Arg... args) {
        return render(audience, Text.key(key), args);
    }

    /**
     * Renders a catalog path in this plugin's namespace for the audience's locale.
     *
     * @param audience the audience
     * @param path the catalog path, without the namespace
     * @param args the placeholder arguments
     * @return the rendered component
     * @since 0.4.0
     */
    public Component render(Audience audience, String path, Arg... args) {
        return render(audience, key(path), args);
    }

    /**
     * Renders once per recipient of a (possibly forwarding) audience and passes each rendered
     * component to the action. This is the correct primitive for broadcasting: a server or
     * forwarding audience is expanded into its recipients, so each player gets their own locale.
     *
     * <p>A simple audience is passed to the action exactly once.
     *
     * @param audience the audience to expand
     * @param text the text to render
     * @param action the action invoked for each recipient with its rendered component
     * @param args the placeholder arguments
     * @since 0.2.0
     */
    public void forEachRecipient(
            Audience audience, Text text, BiConsumer<Audience, Component> action, Arg... args) {
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(action, "action");
        List<Arg> arguments = mergedArguments(text, args);
        audience.forEachAudience(
                recipient ->
                        action.accept(
                                recipient, backend.render(text, arguments, localeOf(recipient))));
    }

    /** Sends a text value to every recipient in their own locale. */
    public void send(Audience audience, Text text, Arg... args) {
        forEachRecipient(audience, text, Audience::sendMessage, args);
    }

    /** Sends a catalog key to every recipient in their own locale. */
    public void send(Audience audience, MessageKey key, Arg... args) {
        send(audience, Text.key(key), args);
    }

    /**
     * Sends a catalog path in this plugin's namespace to every recipient in their own locale.
     *
     * @param audience the audience
     * @param path the catalog path, without the namespace
     * @param args the placeholder arguments
     * @since 0.4.0
     */
    public void send(Audience audience, String path, Arg... args) {
        send(audience, key(path), args);
    }

    /**
     * Sends action-bar text to every recipient in their own locale.
     *
     * @since 0.2.0
     */
    public void sendActionBar(Audience audience, Text text, Arg... args) {
        forEachRecipient(audience, text, Audience::sendActionBar, args);
    }

    /**
     * Sends action-bar text for a catalog key to every recipient in their own locale.
     *
     * @since 0.2.0
     */
    public void sendActionBar(Audience audience, MessageKey key, Arg... args) {
        sendActionBar(audience, Text.key(key), args);
    }

    /**
     * Sends action-bar text for a catalog path in this plugin's namespace to every recipient in
     * their own locale.
     *
     * @param audience the audience
     * @param path the catalog path, without the namespace
     * @param args the placeholder arguments
     * @since 0.4.0
     */
    public void sendActionBar(Audience audience, String path, Arg... args) {
        sendActionBar(audience, key(path), args);
    }

    /**
     * Shows a title and subtitle to every recipient in their own locale, using the default fade
     * times: 500 ms in, 3 s stay and 1 s out. Both parts resolve their own arguments; call-site
     * arguments override an embedded argument with the same name.
     *
     * @param audience the audience to expand into recipients
     * @param title the title template
     * @param subtitle the subtitle template
     * @param args named arguments applied to both parts
     * @since 0.4.0
     */
    public void sendTitle(Audience audience, Text title, Text subtitle, Arg... args) {
        sendTitle(audience, title, subtitle, DEFAULT_FADE_IN, DEFAULT_STAY, DEFAULT_FADE_OUT, args);
    }

    /**
     * Shows a title and subtitle to every recipient in their own locale with explicit fade times.
     * The rendered values are built per recipient, so a catalog key such as {@code shop.opened}
     * resolves in that player's language.
     *
     * @param audience the audience to expand into recipients
     * @param title the title template
     * @param subtitle the subtitle template
     * @param fadeIn how long the title fades in; must not be negative
     * @param stay how long the title stays; must not be negative
     * @param fadeOut how long the title fades out; must not be negative
     * @param args named arguments applied to both parts
     * @throws IllegalArgumentException when a duration is negative
     * @since 0.4.0
     */
    public void sendTitle(
            Audience audience,
            Text title,
            Text subtitle,
            Duration fadeIn,
            Duration stay,
            Duration fadeOut,
            Arg... args) {
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(subtitle, "subtitle");
        Title.Times times = times(fadeIn, stay, fadeOut);
        List<Arg> titleArguments = mergedArguments(title, args);
        List<Arg> subtitleArguments = mergedArguments(subtitle, args);
        audience.forEachAudience(
                recipient ->
                        recipient.showTitle(
                                Title.title(
                                        backend.render(title, titleArguments, localeOf(recipient)),
                                        backend.render(
                                                subtitle, subtitleArguments, localeOf(recipient)),
                                        times)));
    }

    /**
     * Shows a title and subtitle for a catalog key in this plugin's namespace, using the default
     * fade times.
     *
     * @param audience the audience to expand into recipients
     * @param key the title catalog key
     * @param subtitle the subtitle template
     * @param args the placeholder arguments
     * @since 0.4.0
     */
    public void sendTitle(Audience audience, MessageKey key, Text subtitle, Arg... args) {
        sendTitle(audience, Text.key(key), subtitle, args);
    }

    /**
     * Shows a title and subtitle that are both catalog keys in this plugin's namespace, using the
     * default fade times.
     *
     * @param audience the audience to expand into recipients
     * @param title the title catalog key
     * @param subtitle the subtitle catalog key
     * @param args the placeholder arguments
     * @since 0.4.0
     */
    public void sendTitle(Audience audience, MessageKey title, MessageKey subtitle, Arg... args) {
        sendTitle(audience, Text.key(title), Text.key(subtitle), args);
    }

    /**
     * Shows a title and subtitle for a catalog path in this plugin's namespace, using the default
     * fade times.
     *
     * @param audience the audience to expand into recipients
     * @param path the title catalog path, without the namespace
     * @param subtitle the subtitle template
     * @param args the placeholder arguments
     * @since 0.4.0
     */
    public void sendTitle(Audience audience, String path, Text subtitle, Arg... args) {
        sendTitle(audience, key(path), subtitle, args);
    }

    /**
     * Whether the loaded catalog defines this key in <strong>any</strong> locale. Missing keys
     * render as the key itself and never throw, so this can choose between a catalog entry and a
     * fallback before rendering.
     *
     * <p>This is catalog-wide and not recipient-specific: a key that only exists in a foreign
     * locale reports {@code true}, and rendering it for a recipient whose locale chain does not
     * define it produces the raw key. Use {@link #has(MessageKey, Audience)} when the decision must
     * follow the recipient's locale and the fallback chain.
     *
     * @param key the catalog key
     * @return {@code true} when at least one loaded locale defines the path
     * @since 0.4.0
     */
    public boolean has(MessageKey key) {
        Objects.requireNonNull(key, "key");
        return backend.hasMessage(key.path());
    }

    /**
     * Whether the loaded catalog defines this path in any locale. See {@link #has(MessageKey)} for
     * the catalog-wide caveat.
     *
     * @param path the catalog path, without the namespace
     * @return {@code true} when at least one loaded locale defines the path
     * @since 0.4.0
     */
    public boolean has(String path) {
        Objects.requireNonNull(path, "path");
        return has(key(path));
    }

    /**
     * Whether the catalog resolves this key for a recipient, following the recipient's locale chain
     * and the fallback locale. This is the recipient-aware counterpart of {@link #has(MessageKey)}
     * and is the right predicate for {@code renderOrDefault}/{@code sendOrDefault} style fallbacks.
     *
     * @param key the catalog key
     * @param audience the recipient whose locale is used
     * @return {@code true} when rendering this key for that recipient resolves a catalog entry
     * @since 0.10.0
     */
    public boolean has(MessageKey key, Audience audience) {
        Objects.requireNonNull(key, "key");
        return backend.hasMessage(key.path(), localeOf(audience));
    }

    /**
     * Whether the catalog resolves this key for an explicit locale, following the locale chain and
     * the fallback locale.
     *
     * @param key the catalog key
     * @param locale the locale to resolve for
     * @return {@code true} when rendering this key in that locale resolves a catalog entry
     * @since 0.10.0
     */
    public boolean has(MessageKey key, Locale locale) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(locale, "locale");
        return backend.hasMessage(key.path(), locale);
    }

    /**
     * Whether the catalog resolves this path in this plugin's namespace for a recipient.
     *
     * @param path the catalog path, without the namespace
     * @param audience the recipient whose locale is used
     * @return {@code true} when rendering this path for that recipient resolves a catalog entry
     * @since 0.10.0
     */
    public boolean has(String path, Audience audience) {
        Objects.requireNonNull(path, "path");
        return has(key(path), audience);
    }

    /**
     * Sends the catalog entry when it exists, otherwise the supplied fallback text. Framework
     * messages use this to stay localizable without requiring every plugin to ship a catalog.
     *
     * <p>The choice is made per recipient: when the recipient's locale chain resolves the key the
     * localized catalog entry is sent, otherwise the fallback text is sent. This keeps the helper
     * honest for partial catalogs where the key only exists in another locale.
     */
    public void sendOrDefault(Audience audience, MessageKey key, Text fallback, Arg... args) {
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fallback, "fallback");
        Text catalogText = Text.key(key);
        List<Arg> catalogArgs = mergedArguments(catalogText, args);
        List<Arg> fallbackArgs = mergedArguments(fallback, args);
        audience.forEachAudience(
                recipient -> {
                    Locale locale = localeOf(recipient);
                    recipient.sendMessage(
                            backend.hasMessage(key.path(), locale)
                                    ? backend.render(catalogText, catalogArgs, locale)
                                    : backend.render(fallback, fallbackArgs, locale));
                });
    }

    /**
     * Renders a catalog entry when it resolves for the audience, otherwise the supplied fallback
     * text. The decision follows the audience locale chain and the fallback locale, unlike the
     * catalog-wide {@link #has(MessageKey)}.
     */
    public Component renderOrDefault(
            Audience audience, MessageKey key, Text fallback, Arg... args) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(fallback, "fallback");
        Locale locale = localeOf(audience);
        return backend.hasMessage(key.path(), locale)
                ? backend.render(Text.key(key), mergedArguments(Text.key(key), args), locale)
                : backend.render(fallback, mergedArguments(fallback, args), locale);
    }

    /** The namespace bound to this facade. */
    public String namespace() {
        return namespace;
    }

    /** The fallback locale used when the resolver returns {@code null}. */
    public Locale fallback() {
        return fallback;
    }

    private static List<Arg> mergedArguments(Text text, Arg... args) {
        Objects.requireNonNull(args, "args");
        if (text.arguments().isEmpty() && args.length == 0) {
            return List.of();
        }
        Map<String, Arg> merged = new LinkedHashMap<>();
        for (Arg argument : text.arguments()) {
            merged.put(argument.name(), argument);
        }
        for (Arg argument : args) {
            Arg value = Objects.requireNonNull(argument, "argument");
            merged.put(value.name(), value);
        }
        return List.copyOf(merged.values());
    }

    private Locale localeOf(Audience audience) {
        Locale locale = localeResolver.resolve(audience);
        return locale == null ? fallback : locale;
    }

    private static Title.Times times(Duration fadeIn, Duration stay, Duration fadeOut) {
        requireNonNegative(fadeIn, "fadeIn");
        requireNonNegative(stay, "stay");
        requireNonNegative(fadeOut, "fadeOut");
        return Title.Times.times(fadeIn, stay, fadeOut);
    }

    private static void requireNonNegative(Duration duration, String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative: " + duration);
        }
    }
}
