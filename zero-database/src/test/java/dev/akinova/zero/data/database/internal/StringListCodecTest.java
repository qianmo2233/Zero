package dev.akinova.zero.data.database.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class StringListCodecTest {

    @Test
    void roundTripsEscapedAndUnicodeStrings() {
        List<String> values = List.of("plain", "quote\"slash\\", "line\nbreak\t", "\u0001");
        assertThat(StringListCodec.decode(StringListCodec.encode(values)))
                .containsExactlyElementsOf(values);
        assertThat(StringListCodec.encode(List.of())).isEqualTo("[]");
        assertThat(StringListCodec.decode(" [ \"a\" , \"b\" ] ")).containsExactly("a", "b");
        assertThat(StringListCodec.decode("[\"\\u0041\\/\\b\\f\\r\"]")).containsExactly("A/\b\f\r");
    }

    @Test
    void rejectsMalformedArrays() {
        for (String malformed :
                List.of(
                        "",
                        "{}",
                        "[\"a\"",
                        "[\"a\",]",
                        "[\"a\"]x",
                        "[\"a]",
                        "[1]",
                        "[\"\\x\"]",
                        "[\"\\u12\"]",
                        "[\"\\uZZZZ\"]",
                        "[\"a\nb\"]",
                        "[\"\\")) {
            assertThatThrownBy(() -> StringListCodec.decode(malformed))
                    .as("input %s", malformed)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("JSON string array");
        }
        assertThatThrownBy(() -> StringListCodec.decode(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
