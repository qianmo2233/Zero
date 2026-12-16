package dev.akinova.zero.bukkit.config.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.kernel.config.ConfigFile;
import dev.akinova.zero.kernel.config.ConfigModel;
import dev.akinova.zero.kernel.config.Entry;
import dev.akinova.zero.kernel.config.Range;
import dev.akinova.zero.kernel.config.spi.ConfigConverter;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

/**
 * Regressions for the configuration audit findings AUD-CONF-01..07, AUD-E2E-08 and GAP-06. Each
 * test saves through {@link YamlConfigBinder} and proves the resulting file still loads.
 */
class ConfigRegressionTest {

    private PluginMock plugin;
    private Path file;

    @BeforeEach
    void setUp() throws IOException {
        MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("ConfigRegressionTest");
        Files.createDirectories(plugin.getDataFolder().toPath());
        file = plugin.getDataFolder().toPath().resolve("config.yml");
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private YamlConfigBinder binder() {
        return new YamlConfigBinder(plugin);
    }

    // ---------------------------------------------------------------- AUD-CONF-01

    @Test
    void blockSequenceIsReplacedInPlaceWithoutOrphanedItems() throws IOException {
        write(
                """
                # Front page items.
                shop:
                  featured:
                    - diamond
                    - emerald
                  enabled: true
                """);
        ListConfig config = new ListConfig();
        binder().bind(config, ListConfig.class);
        assertThat(config.featured).containsExactly("diamond", "emerald");

        config.featured = List.of("diamond", "gold");
        config.save();

        String saved = read();
        assertThat(saved).contains("# Front page items.").doesNotContain("- emerald");
        assertThatCode(() -> binder().bind(new ListConfig(), ListConfig.class))
                .as("saved file must load again, was:%n%s", saved)
                .doesNotThrowAnyException();
        ListConfig reread = new ListConfig();
        binder().bind(reread, ListConfig.class);
        assertThat(reread.featured).containsExactly("diamond", "gold");
        assertThat(reread.enabled).isTrue();
    }

    // ---------------------------------------------------------------- AUD-CONF-02

    @Test
    void flatDottedKeyKeepsItsLiteralKey() throws IOException {
        write("shop.max-items: 99\n");
        FlatConfig config = new FlatConfig();
        binder().bind(config, FlatConfig.class);
        assertThat(config.maxItems).isEqualTo(99);

        config.maxItems = 42;
        config.save();

        String saved = read();
        assertThat(saved).contains("shop.max-items: 42").doesNotContain("\nmax-items:");
        FlatConfig reread = new FlatConfig();
        binder().bind(reread, FlatConfig.class);
        assertThat(reread.maxItems).isEqualTo(42);
    }

    @Test
    void missingKeyFollowsTheFlatDottedStyleOfItsSiblings() throws IOException {
        write("shop.max-items: 99\n");
        FlatConfig config = new FlatConfig();
        binder().bind(config, FlatConfig.class);
        config.maxItems = 3;
        config.enabled = false;
        config.save();

        String saved = read();
        assertThat(saved).contains("shop.max-items: 3").contains("shop.enabled:");
        assertThatCode(() -> binder().bind(new FlatConfig(), FlatConfig.class))
                .as("flat-style saved file must load again, was:%n%s", saved)
                .doesNotThrowAnyException();
        FlatConfig reread = new FlatConfig();
        binder().bind(reread, FlatConfig.class);
        assertThat(reread.enabled).isFalse();
    }

    @Test
    void flowListValueIsReplacedInPlace() throws IOException {
        write("shop:\n  tags: [a, b]\n");
        FlowListConfig config = new FlowListConfig();
        binder().bind(config, FlowListConfig.class);
        assertThat(config.tags).containsExactly("a", "b");

        config.tags = List.of("c", "d");
        config.save();

        String saved = read();
        assertThat(saved).contains("tags:");
        assertThatCode(() -> binder().bind(new FlowListConfig(), FlowListConfig.class))
                .as("flow list rewrite must stay valid, was:%n%s", saved)
                .doesNotThrowAnyException();
        FlowListConfig reread = new FlowListConfig();
        binder().bind(reread, FlowListConfig.class);
        assertThat(reread.tags).containsExactly("c", "d");
    }

    // ---------------------------------------------------------------- AUD-CONF-03

    @Test
    void blockScalarIsReplacedWithoutLeavingContinuationLines() throws IOException {
        write(
                """
                motd: |
                  Welcome
                  Enjoy your stay
                """);
        BlockScalarConfig config = new BlockScalarConfig();
        binder().bind(config, BlockScalarConfig.class);
        assertThat(config.motd).isEqualTo("Welcome\nEnjoy your stay\n");

        config.motd = "Hello\nWorld\n";
        config.save();

        String saved = read();
        assertThatCode(() -> binder().bind(new BlockScalarConfig(), BlockScalarConfig.class))
                .as("saved block scalar must stay valid, was:%n%s", saved)
                .doesNotThrowAnyException();
        BlockScalarConfig reread = new BlockScalarConfig();
        binder().bind(reread, BlockScalarConfig.class);
        assertThat(reread.motd).isEqualTo("Hello\nWorld\n");
    }

    @Test
    void missingKeyUsesTheExistingFourSpaceIndentation() throws IOException {
        write(
                """
                section:
                    existing: 7
                """);
        FourSpaceConfig config = new FourSpaceConfig();
        binder().bind(config, FourSpaceConfig.class);
        assertThat(config.existing).isEqualTo(7);
        assertThat(config.missing).isEqualTo(2);

        String saved = read();
        assertThat(saved).contains("    missing: 2");
        assertThatCode(() -> binder().bind(new FourSpaceConfig(), FourSpaceConfig.class))
                .as("4-space generated file must load, was:%n%s", saved)
                .doesNotThrowAnyException();
    }

    @Test
    void quotedKeyIsRewrittenInsteadOfDuplicated() throws IOException {
        write("\"quoted-key\": 1\n");
        QuotedKeyConfig config = new QuotedKeyConfig();
        binder().bind(config, QuotedKeyConfig.class);
        assertThat(config.quoted).isEqualTo(1);

        config.quoted = 2;
        config.save();

        String saved = read();
        assertThat(saved.split("quoted-key", -1)).hasSize(2);
        assertThatCode(() -> binder().bind(new QuotedKeyConfig(), QuotedKeyConfig.class))
                .as("quoted key must stay parseable, was:%n%s", saved)
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- AUD-CONF-04

    @Test
    void declaringAScalarAndItsChildIsRejectedWithZero2101() {
        assertThatThrownBy(
                        () -> binder().bind(new ScalarAndChildConfig(), ScalarAndChildConfig.class))
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isEqualTo(ErrorCode.CONFIG_DUPLICATE_KEY));
        assertThat(Files.exists(file)).isFalse();
    }

    @Test
    void savingAChildOfAnExistingScalarIsRejectedBeforeWriting() throws IOException {
        write("section: 5\n");
        ChildConfig config = new ChildConfig();
        binder().bind(config, ChildConfig.class);
        assertThat(config.child).isEqualTo(3);

        assertThatThrownBy(config::save)
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isEqualTo(ErrorCode.CONFIG_DUPLICATE_KEY));
        assertThat(read()).isEqualTo("section: 5\n");
    }

    // ---------------------------------------------------------------- AUD-CONF-05

    @Test
    void yamlKeywordAndNumberLikeStringsRoundTrip() throws IOException {
        write("");
        StringValuesConfig config = new StringValuesConfig();
        binder().bind(config, StringValuesConfig.class);
        config.save();

        StringValuesConfig reread = new StringValuesConfig();
        binder().bind(reread, StringValuesConfig.class);
        assertThat(reread.values)
                .containsExactly(
                        "yes",
                        "no",
                        "on",
                        "off",
                        "100.00",
                        "1e3",
                        "2024-01-01",
                        "null",
                        "~",
                        "0x10",
                        "0123",
                        "Hello world",
                        "a: b",
                        "a#b");
    }

    @Test
    void listElementsWithCommasAndKeywordsRoundTrip() throws IOException {
        write("");
        CollectionValuesConfig config = new CollectionValuesConfig();
        binder().bind(config, CollectionValuesConfig.class);
        config.save();

        CollectionValuesConfig reread = new CollectionValuesConfig();
        binder().bind(reread, CollectionValuesConfig.class);
        assertThat(reread.tags).containsExactly("plain", "a,b", "yes", "on", "100.00", "1e3");
    }

    @Test
    void multilineAndIndicatorStringsDoNotCorruptTheDocument() throws IOException {
        write("");
        MultilineConfig config = new MultilineConfig();
        binder().bind(config, MultilineConfig.class);
        config.save();

        String saved = read();
        assertThatCode(() -> binder().bind(new MultilineConfig(), MultilineConfig.class))
                .as("multiline strings must stay valid YAML, was:%n%s", saved)
                .doesNotThrowAnyException();
        MultilineConfig reread = new MultilineConfig();
        binder().bind(reread, MultilineConfig.class);
        assertThat(reread.newline).isEqualTo("line1\nline2");
        assertThat(reread.dash).isEqualTo("- item");
        assertThat(reread.question).isEqualTo("? item");
    }

    @Test
    void generatedKeywordPathsAreQuotedSoTheyStayStringKeys() throws IOException {
        write("");
        KeywordKeyConfig config = new KeywordKeyConfig();
        binder().bind(config, KeywordKeyConfig.class);
        config.save();

        String saved = read();
        assertThat(saved).contains("\"yes\":").contains("\"no\":").contains("\"off\":");
        assertThatCode(() -> binder().bind(new KeywordKeyConfig(), KeywordKeyConfig.class))
                .as("keyword keys must stay string keys, was:%n%s", saved)
                .doesNotThrowAnyException();
        KeywordKeyConfig reread = new KeywordKeyConfig();
        binder().bind(reread, KeywordKeyConfig.class);
        assertThat(reread.yes).isEqualTo("yes");
        assertThat(reread.no).isEqualTo("no");
        assertThat(reread.off).isEqualTo("off");
    }

    // ---------------------------------------------------------------- AUD-CONF-06

    @Test
    void strictNumericConversionRejectsTruncationAndOverflow() throws IOException {
        assertRejected("shop:\n  max-items: 16.9\n", IntConfig.class);
        assertRejected("number: 9223372036854775808\n", LongConfig.class);
        assertRejected("text: \"9223372036854775808\"\n", TextLongConfig.class);
        assertRejected("scale: 1e40\n", FloatConfig.class);
        assertRejected("ratio: .nan\n", DoubleConfig.class);
    }

    // ---------------------------------------------------------------- AUD-CONF-07

    @Test
    void converterOnAnInterfaceTypedFieldIsUsedOnSaveAndQuoted() throws IOException {
        write("balance: \"100.00\"\n");
        Map<Class<?>, ConfigConverter<?>> converters = Map.of(Money.class, MONEY);
        InterfaceMoneyConfig config = new InterfaceMoneyConfig();
        new YamlConfigBinder(plugin, converters).bind(config, InterfaceMoneyConfig.class);
        assertThat(config.balance.text()).isEqualTo("100.00");

        config.balance = new WalletMoney("250.50");
        config.save();

        String saved = read();
        assertThat(saved).contains("\"250.50\"");
        InterfaceMoneyConfig reread = new InterfaceMoneyConfig();
        new YamlConfigBinder(plugin, converters).bind(reread, InterfaceMoneyConfig.class);
        assertThat(reread.balance.text()).isEqualTo("250.50");
    }

    @Test
    void converterOutputThatLooksNumericStaysAString() throws IOException {
        Map<Class<?>, ConfigConverter<?>> converters = Map.of(MoneyValue.class, MONEY_VALUE);
        MoneyValueConfig config = new MoneyValueConfig();
        new YamlConfigBinder(plugin, converters).bind(config, MoneyValueConfig.class);

        String saved = read();
        assertThat(saved).contains("\"100.00\"");
        MoneyValueConfig reread = new MoneyValueConfig();
        new YamlConfigBinder(plugin, converters).bind(reread, MoneyValueConfig.class);
        assertThat(reread.balance.text()).isEqualTo("100.00");
    }

    // ---------------------------------------------------------------- AUD-E2E-08

    @Test
    void failedSaveRestoresTheLastValidInMemoryValues() throws IOException {
        write("limit: 5\n");
        RangedConfig config = new RangedConfig();
        binder().bind(config, RangedConfig.class);
        String before = read();

        config.limit(99);
        assertThat(config.limit()).isEqualTo(99);
        assertThatThrownBy(config::save)
                .isInstanceOf(ZeroException.class)
                .satisfies(
                        failure ->
                                assertThat(((ZeroException) failure).code())
                                        .isEqualTo(ErrorCode.CONFIG_VALIDATION_FAILED));
        assertThat(config.limit()).as("failed save must roll the field back").isEqualTo(5);
        assertThat(read()).isEqualTo(before);

        config.limit(7);
        config.save();
        assertThat(read()).contains("limit: 7");
    }

    // ---------------------------------------------------------------- GAP-06

    @Test
    void bomIsStrippedAndCrlfIsPreserved() throws IOException {
        Files.writeString(file, "\uFEFFsection:\r\n  existing: 7\r\n", StandardCharsets.UTF_8);
        FourSpaceConfig config = new FourSpaceConfig();
        binder().bind(config, FourSpaceConfig.class);
        assertThat(config.existing).isEqualTo(7);

        config.missing = 9;
        config.save();
        String saved = read();
        assertThat(saved).doesNotStartWith("\uFEFF").contains("\r\n");
        assertThat(saved).contains("existing: 7");
        assertThatCode(() -> binder().bind(new FourSpaceConfig(), FourSpaceConfig.class))
                .as("BOM/CRLF file must load after save, was:%n%s", saved)
                .doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- comments & unknown keys

    @Test
    void savePreservesTopLevelCommentsInlineCommentsAndUnknownKeys() throws IOException {
        write(
                """
                # top comment
                shop:
                  max-items: 2 # inline
                  enabled: false
                unknown:
                  keep: [a, b]
                """);
        InlineConfig config = new InlineConfig();
        binder().bind(config, InlineConfig.class);
        config.maxItems(42);
        config.enabled(true);
        config.save();

        String saved = read();
        assertThat(saved)
                .contains("# top comment")
                .contains("max-items: 42 # inline")
                .contains("enabled: true")
                .contains("keep: [a, b]");
        InlineConfig reread = new InlineConfig();
        binder().bind(reread, InlineConfig.class);
        assertThat(reread.maxItems()).isEqualTo(42);
        assertThat(reread.enabled()).isTrue();
    }

    private void assertRejected(String content, Class<? extends ConfigModel> type)
            throws IOException {
        write(content);
        ConfigModel model = newModel(type);
        assertThatThrownBy(() -> binder().bind(model, type))
                .as("value in %s must be rejected", content.strip())
                .isInstanceOf(ZeroException.class);
    }

    private static ConfigModel newModel(Class<? extends ConfigModel> type) {
        try {
            return type.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private void write(String content) throws IOException {
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private String read() throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- models

    @ConfigFile("config.yml")
    public static final class ListConfig extends ConfigModel {

        @Entry(path = "shop.featured")
        private List<String> featured = List.of("diamond");

        @Entry(path = "shop.enabled")
        private boolean enabled = true;
    }

    @ConfigFile("config.yml")
    public static final class FlatConfig extends ConfigModel {

        @Entry(path = "shop.max-items")
        private int maxItems = 5;

        @Entry(path = "shop.enabled")
        private boolean enabled = true;
    }

    @ConfigFile("config.yml")
    public static final class FlowListConfig extends ConfigModel {

        @Entry(path = "shop.tags")
        private List<String> tags = List.of("a");
    }

    @ConfigFile("config.yml")
    public static final class BlockScalarConfig extends ConfigModel {

        @Entry(path = "motd")
        private String motd = "Welcome";
    }

    @ConfigFile("config.yml")
    public static final class FourSpaceConfig extends ConfigModel {

        @Entry(path = "section.existing")
        private int existing = 1;

        @Entry(path = "section.missing")
        private int missing = 2;
    }

    @ConfigFile("config.yml")
    public static final class QuotedKeyConfig extends ConfigModel {

        @Entry(path = "quoted-key")
        private int quoted = 5;
    }

    @ConfigFile("config.yml")
    public static final class ScalarAndChildConfig extends ConfigModel {

        @Entry(path = "a")
        private String a = "x";

        @Entry(path = "a.b")
        private int b = 2;
    }

    @ConfigFile("config.yml")
    public static final class ChildConfig extends ConfigModel {

        @Entry(path = "section.child")
        private int child = 3;
    }

    @ConfigFile("config.yml")
    public static final class StringValuesConfig extends ConfigModel {

        @Entry(path = "values")
        private List<String> values =
                List.of(
                        "yes",
                        "no",
                        "on",
                        "off",
                        "100.00",
                        "1e3",
                        "2024-01-01",
                        "null",
                        "~",
                        "0x10",
                        "0123",
                        "Hello world",
                        "a: b",
                        "a#b");
    }

    @ConfigFile("config.yml")
    public static final class CollectionValuesConfig extends ConfigModel {

        @Entry(path = "values.tags")
        private List<String> tags = List.of("plain", "a,b", "yes", "on", "100.00", "1e3");
    }

    @ConfigFile("config.yml")
    public static final class MultilineConfig extends ConfigModel {

        @Entry(path = "v.newline")
        private String newline = "line1\nline2";

        @Entry(path = "v.dash")
        private String dash = "- item";

        @Entry(path = "v.question")
        private String question = "? item";
    }

    @ConfigFile("config.yml")
    public static final class KeywordKeyConfig extends ConfigModel {

        @Entry(path = "flags.yes")
        private String yes = "yes";

        @Entry(path = "flags.no")
        private String no = "no";

        @Entry(path = "flags.off")
        private String off = "off";
    }

    @ConfigFile("config.yml")
    public static final class IntConfig extends ConfigModel {

        @Entry(path = "shop.max-items")
        @Range(min = 1, max = 64)
        private int maxItems = 16;
    }

    @ConfigFile("config.yml")
    public static final class LongConfig extends ConfigModel {

        @Entry(path = "number")
        private long number = 1;
    }

    @ConfigFile("config.yml")
    public static final class TextLongConfig extends ConfigModel {

        @Entry(path = "text")
        private long text = 1;
    }

    @ConfigFile("config.yml")
    public static final class FloatConfig extends ConfigModel {

        @Entry(path = "scale")
        private float scale = 1f;
    }

    @ConfigFile("config.yml")
    public static final class DoubleConfig extends ConfigModel {

        @Entry(path = "ratio")
        private double ratio = 0.5;
    }

    interface Money {
        String text();
    }

    static final class WalletMoney implements Money {

        private final String value;

        WalletMoney(String value) {
            this.value = value;
        }

        @Override
        public String text() {
            return value;
        }

        @Override
        public String toString() {
            return "WALLET";
        }
    }

    private static final ConfigConverter<Money> MONEY =
            new ConfigConverter<>() {
                @Override
                public Money read(Object raw) {
                    return new WalletMoney(String.valueOf(raw));
                }

                @Override
                public Object write(Money value) {
                    return value.text();
                }
            };

    @ConfigFile("config.yml")
    public static final class InterfaceMoneyConfig extends ConfigModel {

        @Entry(path = "balance")
        private Money balance = new WalletMoney("100.00");
    }

    record MoneyValue(String text) {}

    private static final ConfigConverter<MoneyValue> MONEY_VALUE =
            new ConfigConverter<>() {
                @Override
                public MoneyValue read(Object raw) {
                    return new MoneyValue(String.valueOf(raw));
                }

                @Override
                public Object write(MoneyValue value) {
                    return value.text();
                }
            };

    @ConfigFile("config.yml")
    public static final class MoneyValueConfig extends ConfigModel {

        @Entry(path = "balance")
        private MoneyValue balance = new MoneyValue("100.00");
    }

    @ConfigFile("config.yml")
    public static final class RangedConfig extends ConfigModel {

        @Entry(path = "limit")
        @Range(min = 1, max = 10)
        private int limit = 5;

        int limit() {
            return limit;
        }

        void limit(int value) {
            this.limit = value;
        }
    }

    @ConfigFile("config.yml")
    public static final class InlineConfig extends ConfigModel {

        @Entry(path = "shop.max-items", comment = "Maximum items")
        @Range(min = 1, max = 100)
        private int maxItems = 16;

        @Entry(path = "shop.enabled")
        private boolean enabled = true;

        int maxItems() {
            return maxItems;
        }

        boolean enabled() {
            return enabled;
        }

        void maxItems(int value) {
            this.maxItems = value;
        }

        void enabled(boolean value) {
            this.enabled = value;
        }
    }
}
