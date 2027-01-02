package dev.akinova.zero.kernel.command.internal;

import static org.assertj.core.api.Assertions.assertThat;

import dev.akinova.zero.kernel.command.annotation.Command;
import dev.akinova.zero.kernel.runtime.Diagnostic;
import dev.akinova.zero.kernel.runtime.Diagnostics;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RoutePatternTest {
    @Command(
            name = " Shop ",
            aliases = {" S ", "s", "shop", "bad name"})
    static class Shop {}

    @Test
    void namesUseOneCaseInsensitiveNamespace() {
        var roots = new HashSet<>(Set.of("s"));
        var problems = new Diagnostics();
        var names =
                CommandNames.compile(
                        Shop.class.getAnnotation(Command.class), "shop", problems, roots);
        assertThat(names.name()).isEqualTo("shop");
        assertThat(names.aliases()).containsExactly("s");
        assertThat(roots).containsExactlyInAnyOrder("shop", "s");
        assertThat(problems.all())
                .extracting(Diagnostic::code)
                .containsExactly(
                        ErrorCode.DUPLICATE_ROUTE,
                        ErrorCode.DUPLICATE_ROUTE,
                        ErrorCode.DECLARATION_FAILED,
                        ErrorCode.DUPLICATE_ROUTE);
    }

    @Test
    void capturesUseRouteOrderAndGreedyArgumentsKeepEveryWord() {
        var route = compile("Shop  BUY <item> [note...]");
        assertThat(route.path()).isEqualTo("shop buy");
        assertThat(route.segments().getLast().specIndex()).isEqualTo(1);
        var match = route.match(List.of("shop", "Buy", "oak", "for", "me"));
        assertThat(match.score()).isEqualTo(203);
        assertThat(match.captured()).containsExactly(List.of("oak"), List.of("for", "me"));
        assertThat(route.match(List.of("shop", "buy", "oak")).captured())
                .containsExactly(List.of("oak"), List.of());
        assertThat(route.match(List.of("shop"))).isNull();
        assertThat(route.match(List.of("shop", "sell", "oak"))).isNull();
        assertThat(route.match(List.of("shop", "buy"))).isNull();
        assertThat(compile("say <text...>").match(List.of("say"))).isNull();
        assertThat(compile("").match(List.of())).isNotNull();
        assertThat(compile("").match(List.of("extra"))).isNull();
    }

    @Test
    void malformedDeclarationsAreDiagnosedAtTheirSource() {
        for (String raw : List.of("!", "<a> b", "<a...> [b]", "[a] <b>", "<a> <a>")) {
            Diagnostics problems = new Diagnostics();
            assertThat(RoutePattern.compile(raw, "source", problems)).isNull();
            assertThat(problems.all())
                    .singleElement()
                    .satisfies(
                            error -> {
                                assertThat(error.code()).isEqualTo(ErrorCode.INVALID_ARGUMENT);
                                assertThat(error.location()).isEqualTo("source");
                            });
        }
    }

    private static RoutePattern compile(String text) {
        Diagnostics problems = new Diagnostics();
        RoutePattern result = RoutePattern.compile(text, "test", problems);
        problems.throwIfAny();
        return result;
    }
}
