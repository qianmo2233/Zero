package dev.akinova.zero.platform.paper.ui.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.akinova.zero.api.ui.Form;
import dev.akinova.zero.bukkit.ui.internal.UiDialog;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.dialog.DialogResponseView;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/**
 * Exercises the provider-free half of Paper dialog conversion, which covers the behaviour Paper's
 * registry-bound builders cannot reach in MockBukkit: Escape semantics (AUD-UI-07), number answer
 * precision (AUD-UI-06) and the clear {@code ZERO-5008} diagnostic when the dialog registry is
 * missing (AUD-E2E-06).
 */
class PaperDialogsTest {

    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    // AUD-UI-07: only notices may be dismissed with Escape; confirm/form must report a callback.
    @Test
    void confirmAndFormDisableEscapeDismissal() {
        AtomicInteger confirm = new AtomicInteger();
        AtomicInteger cancel = new AtomicInteger();
        UiDialog confirmDialog =
                UiDialog.confirm(
                        Component.text("Sure?"),
                        Component.text("Continue?"),
                        Component.text("Yes"),
                        Component.text("No"),
                        confirm::incrementAndGet,
                        cancel::incrementAndGet);
        UiDialog noticeDialog = UiDialog.notice(Component.text("Info"), Component.text("Body"));

        PaperDialogDefinition confirmDefinition = PaperDialogDefinition.of(confirmDialog);
        assertThat(confirmDefinition.canCloseWithEscape()).isFalse();
        // The buttons still dispatch exactly one callback each.
        confirmDefinition.confirm();
        confirmDefinition.cancel();
        assertThat(confirm).hasValue(1);
        assertThat(cancel).hasValue(1);

        assertThat(PaperDialogDefinition.of(noticeDialog).canCloseWithEscape()).isTrue();
    }

    // AUD-UI-06: number answers are formatted in the float domain, so a slider on 0.1 submits
    // "0.1" instead of "0.10000000149011612".
    @Test
    void numberAnswersKeepTheirDecimalPrecision() {
        PaperDialogDefinition definition = numberDefinition(0, 1, 0.1, 0.1);

        assertThat(definition.answers(new FakeResponse(Map.of("rate", 0.1F))))
                .containsEntry("rate", "0.1");
        assertThat(definition.answers(new FakeResponse(Map.of("rate", 2.5F))))
                .containsEntry("rate", "2.5");
        assertThat(definition.answers(new FakeResponse(Map.of("rate", 8.0F))))
                .containsEntry("rate", "8");
        // A missing response value falls back to the initial value, formatted the same way.
        assertThat(definition.answers(new FakeResponse(Map.of()))).containsEntry("rate", "0.1");
    }

    @Test
    void integerNumberAnswersHaveNoTrailingDotZero() {
        PaperDialogDefinition definition = numberDefinition(1, 64, 1, 8);

        assertThat(definition.answers(new FakeResponse(Map.of()))).containsEntry("rate", "8");
        assertThat(definition.answers(new FakeResponse(Map.of("rate", 10.0F))))
                .containsEntry("rate", "10");
    }

    // AUD-UI-06: static formatting helper behaves for negative/fractional values too.
    @Test
    void numberFormattingIsShortestRoundTrip() {
        assertThat(PaperDialogDefinition.formatNumber(0.1F)).isEqualTo("0.1");
        assertThat(PaperDialogDefinition.formatNumber(-2.5F)).isEqualTo("-2.5");
        assertThat(PaperDialogDefinition.formatNumber(10F)).isEqualTo("10");
        assertThat(PaperDialogDefinition.formatNumber(Float.MIN_NORMAL)).isNotEmpty();
    }

    // GAP-8: a blank required text field re-prompts, and no submission happens.
    @Test
    void blankRequiredTextRepromptsInsteadOfSubmitting() {
        AtomicInteger missingRequired = new AtomicInteger();
        AtomicReference<Map<String, String>> submitted = new AtomicReference<>();
        UiDialog dialog =
                UiDialog.form(
                        Component.text("Form"),
                        List.of(
                                new UiDialog.Field(
                                        new Form.TextField("name", Text.plain("Name"), true, ""),
                                        Component.text("Name"),
                                        List.of())),
                        submitted::set,
                        () -> {},
                        missingRequired::incrementAndGet);
        PaperDialogDefinition definition = PaperDialogDefinition.of(dialog);

        assertThat(definition.answers(new FakeResponse(Map.of("name", "  ")))).isNull();
        assertThat(missingRequired).hasValue(1);

        definition.submit(new FakeResponse(Map.of("name", "  ")));
        assertThat(submitted.get()).isNull();

        definition.submit(new FakeResponse(Map.of("name", "Ada")));
        assertThat(submitted.get()).containsEntry("name", "Ada");
    }

    @Test
    void formAnswersCoverEveryTypedFieldAndDeliverTheSubmission() {
        AtomicReference<Map<String, String>> submitted = new AtomicReference<>();
        Form form =
                Form.builder(Text.plain("Form"))
                        .text("name", Text.plain("Name"), false)
                        .toggle("enabled", Text.plain("Enabled"), true)
                        .choice(
                                "mode",
                                Text.plain("Mode"),
                                List.of(
                                        new Form.Option("buy", Text.plain("Buy")),
                                        new Form.Option("sell", Text.plain("Sell"))),
                                "buy")
                        .number("amount", Text.plain("Amount"), 1, 64, 1, 8)
                        .onSubmit(submitted::set)
                        .build();
        UiDialog dialog = toDialog(form, submitted::set);
        PaperDialogDefinition definition = PaperDialogDefinition.of(dialog);

        definition.submit(
                new FakeResponse(
                        Map.of("name", "Ada", "enabled", false, "mode", "sell", "amount", 2.5F)));

        assertThat(submitted.get())
                .containsEntry("name", "Ada")
                .containsEntry("enabled", "false")
                .containsEntry("mode", "sell")
                .containsEntry("amount", "2.5");
        // Unchanged fields fall back to their declared initial values.
        definition.submit(new FakeResponse(Map.of()));
        assertThat(submitted.get())
                .containsEntry("name", "")
                .containsEntry("enabled", "true")
                .containsEntry("mode", "buy")
                .containsEntry("amount", "8");
    }

    // AUD-E2E-06: the missing Paper dialog registry surfaces as ZERO-5008 instead of a bare
    // NoSuchElementException from Paper internals.
    @Test
    void missingPaperDialogRegistryIsReportedAsZero5008() {
        UiDialog dialog = UiDialog.notice(Component.text("Info"), Component.text("Body"));

        assertThatThrownBy(() -> PaperDialogs.toDialog(dialog))
                .isInstanceOf(ZeroException.class)
                .hasMessageContaining(ErrorCode.UI_UNAVAILABLE.code())
                .hasMessageContaining("dialog");
    }

    @Test
    void paperDialogPresenterReportsTheSameDiagnostic() {
        PlayerMock player = server.addPlayer("Dana");
        PaperDialogPresenter presenter = new PaperDialogPresenter();
        UiDialog dialog = UiDialog.notice(Component.text("Info"), Component.text("Body"));

        assertThatThrownBy(() -> presenter.show(player, dialog))
                .isInstanceOf(ZeroException.class)
                .hasMessageContaining(ErrorCode.UI_UNAVAILABLE.code());
    }

    private static PaperDialogDefinition numberDefinition(
            double min, double max, double step, double initial) {
        Form form =
                Form.builder(Text.plain("Rate"))
                        .number("rate", Text.plain("Rate"), min, max, step, initial)
                        .onSubmit(values -> {})
                        .build();
        return PaperDialogDefinition.of(toDialog(form, values -> {}));
    }

    private static UiDialog toDialog(
            Form form, java.util.function.Consumer<Map<String, String>> onSubmit) {
        List<UiDialog.Field> fields = new java.util.ArrayList<>(form.fields().size());
        for (Form.Field field : form.fields()) {
            List<UiDialog.Option> options = List.of();
            if (field instanceof Form.ChoiceField choice) {
                options =
                        choice.options().stream()
                                .map(
                                        option ->
                                                new UiDialog.Option(
                                                        option.id(), Component.text(option.id())))
                                .toList();
            }
            fields.add(new UiDialog.Field(field, Component.text(field.key()), options));
        }
        return UiDialog.form(Component.text("Form"), fields, onSubmit, () -> {}, () -> {});
    }

    /** Minimal {@link DialogResponseView} for provider-free answer tests. */
    private static final class FakeResponse implements DialogResponseView {

        private final Map<String, Object> values;

        private FakeResponse(Map<String, Object> values) {
            this.values = values;
        }

        @Override
        public BinaryTagHolder payload() {
            return null;
        }

        @Override
        public String getText(String key) {
            return values.get(key) instanceof String text ? text : null;
        }

        @Override
        public Boolean getBoolean(String key) {
            return values.get(key) instanceof Boolean value ? value : null;
        }

        @Override
        public Float getFloat(String key) {
            return values.get(key) instanceof Number number ? number.floatValue() : null;
        }
    }
}
