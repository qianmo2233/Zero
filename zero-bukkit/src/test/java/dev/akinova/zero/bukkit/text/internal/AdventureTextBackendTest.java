package dev.akinova.zero.bukkit.text.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.kernel.text.Arg;
import dev.akinova.zero.kernel.text.MessageKey;
import dev.akinova.zero.kernel.text.Text;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AdventureTextBackendTest {

    private static final PlainTextComponentSerializer PLAIN =
            PlainTextComponentSerializer.plainText();

    private final AdventureTextBackend backend = new AdventureTextBackend(Logger.getLogger("test"));

    @Test
    void rendersCatalogTemplatesWithUnparsedArguments(@TempDir Path directory) throws IOException {
        write(
                directory,
                "en.yml",
                """
                shop:
                  bought: "<green>Bought <item> for <price>."
                  escaped: "<item>"
                """);

        backend.load(directory, Locale.US);

        assertThat(backend.messageCount()).isEqualTo(2);
        assertThat(
                        PLAIN.serialize(
                                backend.render(
                                        Text.key(MessageKey.of("demo:shop.bought")),
                                        List.of(
                                                Arg.string("item", "Diamond"),
                                                Arg.number("price", 3)),
                                        Locale.US)))
                .isEqualTo("Bought Diamond for 3.");
        assertThat(
                        PLAIN.serialize(
                                backend.render(
                                        Text.key(MessageKey.of("demo:shop.escaped")),
                                        List.of(Arg.string("item", "<red>injected")),
                                        Locale.US)))
                .isEqualTo("<red>injected");
    }

    @Test
    void plainTextIsNeverParsed(@TempDir Path directory) throws IOException {
        write(directory, "en.yml", "hello: \"<green>hi\"\n");
        backend.load(directory, Locale.US);

        assertThat(
                        PLAIN.serialize(
                                backend.render(Text.plain("<green>literal"), List.of(), Locale.US)))
                .isEqualTo("<green>literal");
        assertThat(
                        PLAIN.serialize(
                                backend.render(Text.parsed("<green>parsed"), List.of(), Locale.US)))
                .isEqualTo("parsed");
    }

    @Test
    void missingKeysFallBackToTheKey(@TempDir Path directory) throws IOException {
        write(directory, "en.yml", "hello: \"hi\"\n");
        backend.load(directory, Locale.US);

        assertThat(
                        PLAIN.serialize(
                                backend.render(
                                        Text.key(MessageKey.of("demo:missing")),
                                        List.of(),
                                        Locale.US)))
                .isEqualTo("demo:missing");
    }

    @Test
    void localeChainUsesLanguageThenFallback(@TempDir Path directory) throws IOException {
        write(directory, "en.yml", "hello: \"Hello <name>\"\n");
        write(directory, "de.yml", "hello: \"Hallo <name>\"\n");
        backend.load(directory, Locale.US);

        assertThat(
                        PLAIN.serialize(
                                backend.render(
                                        Text.key(MessageKey.of("demo:hello")),
                                        List.of(Arg.string("name", "Ada")),
                                        Locale.GERMAN)))
                .isEqualTo("Hallo Ada");
        assertThat(
                        PLAIN.serialize(
                                backend.render(
                                        Text.key(MessageKey.of("demo:hello")),
                                        List.of(Arg.string("name", "Ada")),
                                        Locale.FRENCH)))
                .isEqualTo("Hello Ada");
    }

    @Test
    void malformedCatalogKeepsThePreviousSnapshot(@TempDir Path directory) throws IOException {
        write(directory, "en.yml", "hello: \"hi\"\n");
        backend.load(directory, Locale.US);
        assertThat(backend.messageCount()).isEqualTo(1);

        write(directory, "broken.yml", "hello: [unclosed\n");
        backend.load(directory, Locale.US);

        assertThat(backend.messageCount()).isEqualTo(1);
    }

    @Test
    void missingDirectoryIsAnEmptyCatalog(@TempDir Path directory) {
        backend.load(directory.resolve("absent"), Locale.US);
        assertThat(backend.messageCount()).isZero();
    }

    // AUD-TEXT-03: hasMessage(path, locale) follows the same chain as rendering, unlike the
    // catalog-wide hasMessage(path).
    @Test
    void localeAwareHasFollowsTheLocaleChain(@TempDir Path directory) throws IOException {
        write(directory, "en.yml", "hello: \"Hello\"\n");
        write(directory, "de.yml", "hello: \"Hallo\"\nonly_de: \"Nur Deutsch\"\n");
        backend.load(directory, Locale.US);

        assertThat(backend.hasMessage("hello")).isTrue();
        assertThat(backend.hasMessage("hello", Locale.US)).isTrue();
        assertThat(backend.hasMessage("hello", Locale.GERMAN)).isTrue();
        assertThat(backend.hasMessage("only_de")).isTrue();
        assertThat(backend.hasMessage("only_de", Locale.US)).isFalse();
        assertThat(backend.hasMessage("only_de", Locale.GERMAN)).isTrue();
        // A language the catalogs do not define falls back to the fallback locale.
        assertThat(backend.hasMessage("hello", Locale.FRENCH)).isTrue();
        assertThat(backend.hasMessage("missing", Locale.US)).isFalse();
    }

    // AUD-TEXT-01: rendering never throws, even for an invalid MiniMessage template.
    @Test
    void renderingAMalformedTemplateFallsBackToTheLiteralText(@TempDir Path directory)
            throws IOException {
        write(directory, "en.yml", "bad: \"<color:notacolor>oops\"\n");
        backend.load(directory, Locale.US);

        String rendered =
                PLAIN.serialize(
                        backend.render(Text.key(MessageKey.of("demo:bad")), List.of(), Locale.US));

        assertThat(rendered).isEqualTo("<color:notacolor>oops");
    }

    // AUD-TEXT-02: reload publishes one immutable snapshot, so concurrent renders never observe a
    // half-loaded catalog and never race on shared warning state.
    @Test
    void concurrentReloadAndRenderStayConsistent(@TempDir Path directory) throws Exception {
        write(directory, "en.yml", "hello: \"Hello\"\n");
        backend.load(directory, Locale.US);
        Text hello = Text.key(MessageKey.of("demo:hello"));
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int rendererIndex = 0; rendererIndex < 4; rendererIndex++) {
                futures.add(
                        pool.submit(
                                () -> {
                                    try {
                                        start.await();
                                        for (int iteration = 0; iteration < 300; iteration++) {
                                            String rendered =
                                                    PLAIN.serialize(
                                                            backend.render(
                                                                    hello, List.of(), Locale.US));
                                            if (!rendered.equals("Hello")
                                                    && !rendered.equals("Hallo")
                                                    && !rendered.equals("demo:hello")) {
                                                throw new AssertionError(rendered);
                                            }
                                            backend.hasMessage("hello");
                                            backend.hasMessage("hello", Locale.US);
                                        }
                                    } catch (Throwable thrown) {
                                        failure.compareAndSet(null, thrown);
                                    }
                                }));
            }
            futures.add(
                    pool.submit(
                            () -> {
                                try {
                                    start.await();
                                    for (int iteration = 0; iteration < 100; iteration++) {
                                        write(directory, "en.yml", "hello: \"Hello\"\n");
                                        backend.load(directory, Locale.US);
                                        write(directory, "en.yml", "hello: \"Hallo\"\n");
                                        backend.load(directory, Locale.US);
                                    }
                                } catch (Throwable thrown) {
                                    failure.compareAndSet(null, thrown);
                                }
                            }));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(failure.get()).isNull();
        // The final reload wins; the snapshot is complete and readable.
        assertThat(backend.messageCount()).isEqualTo(1);
        assertThat(PLAIN.serialize(backend.render(hello, List.of(), Locale.US))).isEqualTo("Hallo");
    }

    // GOV-16: catalog diagnostics use the ErrorCode registry instead of a bare literal.
    @Test
    void catalogWarningsUseTheErrorCodeRegistry(@TempDir Path directory) {
        Logger logger = Logger.getLogger("adventure-backend-code-test");
        List<String> messages = Collections.synchronizedList(new ArrayList<>());
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        messages.add(record.getMessage());
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        logger.addHandler(handler);
        try {
            AdventureTextBackend local = new AdventureTextBackend(logger);
            local.load(directory.resolve("absent"), Locale.US);
            local.render(Text.key(MessageKey.of("demo:missing")), List.of(), Locale.US);
            assertThat(messages)
                    .isNotEmpty()
                    .allSatisfy(message -> assertThat(message).contains("ZERO-5004"));
        } finally {
            logger.removeHandler(handler);
        }
    }

    private static void write(Path directory, String name, String content) throws IOException {
        Files.writeString(directory.resolve(name), content, StandardCharsets.UTF_8);
    }
}
