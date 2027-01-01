package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonStrictnessTest {

    @Test
    void integralNumbersKeepLongPrecisionAndOversizedIntegersStayBigIntegers() {
        assertThat(Json.parse("9007199254740993")).isEqualTo(9_007_199_254_740_993L);
        assertThat(Json.parse("-9223372036854775808")).isEqualTo(Long.MIN_VALUE);
        assertThat(Json.parse("9223372036854775807")).isEqualTo(Long.MAX_VALUE);
        assertThat(Json.parse("9223372036854775808"))
                .isEqualTo(new BigInteger("9223372036854775808"));
        assertThat(Json.parse("-9223372036854775809"))
                .isEqualTo(new BigInteger("-9223372036854775809"));
        assertThat(Json.parse("-0")).isEqualTo(0L);
        assertThat(Json.parse("1.5")).isEqualTo(1.5D);
        assertThat(Json.parse("1e3")).isEqualTo(1000D);
    }

    @Test
    void malformedJsonIsRejected() {
        List<String> invalid =
                List.of(
                        "",
                        "01",
                        "+1",
                        "1.",
                        ".5",
                        "1e",
                        "1e+",
                        "1e999",
                        "tru",
                        "[1,]",
                        "{\"a\":1,}",
                        "{\"a\":1,\"a\":2}",
                        "\"raw\nline\"",
                        "\"\\u12xy\"",
                        "[1] trailing");
        for (String json : invalid) {
            assertThatThrownBy(() -> Json.parse(json))
                    .as("malformed json %s", json)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void writerRejectsNonFiniteNumbersAndTooDeepNesting() {
        assertThatThrownBy(() -> Json.write(Float.NaN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Json.write(Double.NEGATIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);

        Object nested = "leaf";
        for (int level = 0; level < Json.MAX_DEPTH + 1; level++) {
            nested = List.of(nested);
        }
        Object tooDeep = nested;
        assertThatThrownBy(() -> Json.write(tooDeep))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nesting");
    }

    @Test
    void writerEscapesControlCharactersAndPreservesObjectOrder() {
        Map<String, Object> ordered = new LinkedHashMap<>();
        ordered.put("b", 1);
        ordered.put("a", 2);
        assertThat(Json.write(ordered)).isEqualTo("{\"b\":1,\"a\":2}");
        assertThat(Json.write("\b\f\n\r\t\"\\")).isEqualTo("\"\\b\\f\\n\\r\\t\\\"\\\\\"");
        assertThat(Json.write(List.of(1L, -2L))).isEqualTo("[1,-2]");
    }
}
