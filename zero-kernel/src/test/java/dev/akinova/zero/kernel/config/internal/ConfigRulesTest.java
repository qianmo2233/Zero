package dev.akinova.zero.kernel.config.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.kernel.config.Pattern;
import dev.akinova.zero.kernel.config.Range;
import dev.akinova.zero.kernel.config.Size;
import dev.akinova.zero.kernel.runtime.Diagnostic;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConfigRulesTest {
    @Range(min = 1, max = 2)
    public double amount;

    @Pattern("[a-z]+")
    public String key;

    @Pattern("[")
    public String malformed;

    @Size(min = 1, max = 3)
    public List<String> items;

    @Test
    void pathsRejectDuplicatesAndDetectParentsInEitherOrder() {
        var paths = new ConfigPaths("config.yml");
        for (String bad : List.of("", ".x", "x.", "x..y", "x y")) {
            assertThat(paths.add(bad).code()).isEqualTo(ErrorCode.CONFIG_VALIDATION_FAILED);
        }
        assertThat(paths.add("user.first-name")).isNull();
        assertThat(paths.add("user")).isNull();
        assertThat(paths.add("users")).isNull();
        assertThat(paths.add("user.last_name")).isNull();
        assertThat(paths.add("user").code()).isEqualTo(ErrorCode.CONFIG_DUPLICATE_KEY);
        var errors = new ArrayList<Diagnostic>();
        paths.checkParents(errors);
        assertThat(errors)
                .extracting(Diagnostic::location)
                .containsExactly("config.yml:user", "config.yml:user");
        assertThat(errors.getFirst().message()).contains("user.first-name");
    }

    @Test
    void typeAndValueViolationsAreSeparate() throws Exception {
        var number =
                new ConfigConstraints(
                        double.class,
                        getClass().getField("amount").getAnnotation(Range.class),
                        null,
                        null,
                        false);
        assertThat(number.validate(1.5)).isNull();
        assertThat(number.validate(2.1)).contains("2.1");
        assertThat(number.validate(Double.NaN)).isNotNull();
        assertThat(number.validate("1")).contains("number");
        var text =
                new ConfigConstraints(
                        String.class,
                        null,
                        getClass().getField("key").getAnnotation(Pattern.class),
                        null,
                        false);
        assertThat(text.validate("abc")).isNull();
        assertThat(text.validate("ABC")).contains("match");
        assertThat(text.validate(1)).contains("string");
        var bad =
                new ConfigConstraints(
                        String.class,
                        null,
                        getClass().getField("malformed").getAnnotation(Pattern.class),
                        null,
                        false);
        assertThat(bad.validate("a")).contains("invalid @Pattern");
        var size =
                new ConfigConstraints(
                        List.class,
                        null,
                        null,
                        getClass().getField("items").getAnnotation(Size.class),
                        false);
        assertThat(size.validate(List.of("a"))).isNull();
        assertThat(size.validate(List.of())).contains("length");
        assertThat(size.validate("long")).contains("length");
        assertThat(size.validate(null)).contains("@Size");
        var required = new ConfigConstraints(String.class, null, null, null, true);
        assertThat(required.validate("")).contains("empty");
        assertThat(required.validate("ok")).isNull();
        assertThat(required.validate(42)).contains("@NotEmpty");
    }
}
