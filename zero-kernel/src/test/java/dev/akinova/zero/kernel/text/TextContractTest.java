package dev.akinova.zero.kernel.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class TextContractTest {

    @Test
    void textValuesKeepTheirMode() {
        assertThat(Text.plain("<red>x").isParsed()).isFalse();
        assertThat(Text.parsed("<red>x").isParsed()).isTrue();
        assertThat(Text.key(MessageKey.of("demo:hello")).isKey()).isTrue();
        assertThat(Text.plain("x").toString()).isEqualTo("x");
    }

    @Test
    void textCanCarryNamedArguments() {
        Text text =
                Text.of(
                        MessageKey.of("demo:hello"),
                        Arg.string("name", "Ada"),
                        Arg.number("count", 2));

        assertThat(text.isKey()).isTrue();
        assertThat(text.arguments()).extracting(Arg::name).containsExactly("name", "count");
        assertThat(text.arguments()).extracting(Arg::value).containsExactly("Ada", "2");
        assertThatThrownBy(
                        () ->
                                Text.of(
                                        MessageKey.of("demo:hello"),
                                        Arg.string("name", "Ada"),
                                        Arg.string("name", "Grace")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Duplicate");
        assertThat(Text.parsed("<x>", Arg.string("x", "y")).arguments()).hasSize(1);
    }

    @Test
    void argumentsCarryParsingTrust() {
        assertThat(Arg.string("name", "<red>").parsed()).isFalse();
        assertThat(Arg.number("n", 3).value()).isEqualTo("3");
        assertThat(Arg.parsed("trusted", "<red>").parsed()).isTrue();
        assertThatThrownBy(() -> Arg.string("bad name", "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // AUD-TEXT-01: names must be valid MiniMessage tag names, so rendering can never throw for a
    // placeholder the caller could construct.
    @Test
    void argumentNamesMatchMiniMessageTagGrammar() {
        assertThat(Arg.string("user_name", "Alice").name()).isEqualTo("user_name");
        assertThat(Arg.string("user-name", "Alice").name()).isEqualTo("user-name");
        assertThat(Arg.string("item2", "Stone").name()).isEqualTo("item2");
        assertThatThrownBy(() -> Arg.string("user.name", "Alice"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("placeholder name");
        assertThatThrownBy(() -> Arg.string("User", "Alice"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Arg.number("count.value", 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Arg.parsed("bad name", "<red>"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void messageKeysAreNamespacedPaths() {
        MessageKey key = MessageKey.of("demo:shop.bought");
        assertThat(key.namespace()).isEqualTo("demo");
        assertThat(key.path()).isEqualTo("shop.bought");
        assertThat(key.toString()).isEqualTo("demo:shop.bought");
        assertThatThrownBy(() -> MessageKey.of("missing-colon"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MessageKey("BAD", "x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void textValuesCompareByContent() {
        MessageKey key = MessageKey.of("demo:hello");

        assertThat(Text.plain("x")).isEqualTo(Text.plain("x")).hasSameHashCodeAs(Text.plain("x"));
        assertThat(Text.plain("x")).isNotEqualTo(Text.parsed("x"));
        assertThat(Text.of(key, Arg.string("name", "Ada")))
                .isEqualTo(Text.of(key, Arg.string("name", "Ada")));
        assertThat(Text.of(key, Arg.string("name", "Ada")))
                .isNotEqualTo(Text.of(key, Arg.string("name", "Grace")));
        assertThat(Text.key(key)).isEqualTo(Text.key(key)).isNotEqualTo(Text.plain(""));
        assertThat(Text.plain("x")).isNotEqualTo(null).isNotEqualTo("x");
    }
}
