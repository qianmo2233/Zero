package dev.akinova.zero.platform.paper.ui.internal;

import dev.akinova.zero.api.ui.Form;
import dev.akinova.zero.bukkit.ui.internal.UiDialog;
import io.papermc.paper.dialog.DialogResponseView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.kyori.adventure.text.Component;

/**
 * The pure, provider-free half of the {@link UiDialog} to Paper dialog conversion: titles, labels,
 * the Escape flag, typed inputs and answer normalization. Paper's registry-backed builders need a
 * live {@code DialogInstancesProvider}, which test servers such as MockBukkit do not ship, so
 * keeping this half free of those builders makes the interesting behaviour (ESC semantics, number
 * answer precision, required-field re-prompting, callback dispatch) unit testable (AUD-UI-06/07,
 * AUD-E2E-06).
 *
 * <p>Package-private implementation detail.
 */
final class PaperDialogDefinition {

    /** The dialog input family a field maps to. */
    enum InputKind {
        TEXT,
        TOGGLE,
        NUMBER,
        CHOICE
    }

    /** One rendered choice option. */
    record Option(String id, Component label) {

        Option {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(label, "label");
        }
    }

    /**
     * One dialog input. Numeric values are already narrowed to the {@code float} the platform range
     * input uses so the submitted text matches the value the player saw.
     */
    record Input(
            Form.Field source,
            String key,
            Component label,
            InputKind kind,
            String initialText,
            String initialChoice,
            boolean initialToggle,
            float min,
            float max,
            float step,
            float initialNumber,
            List<Option> options) {

        Input {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(kind, "kind");
            options = List.copyOf(options);
        }
    }

    private final UiDialog source;
    private final UiDialog.Kind kind;
    private final Component title;
    private final Component body;
    private final Component confirmLabel;
    private final Component cancelLabel;
    private final boolean closeWithEscape;
    private final List<Input> inputs;

    private PaperDialogDefinition(UiDialog source) {
        this.source = source;
        this.kind = source.kind();
        this.title = source.title();
        this.body = source.body();
        this.confirmLabel = source.confirmLabel();
        this.cancelLabel = source.cancelLabel();
        // Confirmation and form dialogs must report a cancellation: with Escape dismissal enabled
        // Paper closes the dialog silently and the cancel callback would never run (AUD-UI-07).
        this.closeWithEscape = source.kind() == UiDialog.Kind.NOTICE;
        List<Input> converted = new ArrayList<>(source.fields().size());
        for (UiDialog.Field field : source.fields()) {
            converted.add(input(field));
        }
        this.inputs = List.copyOf(converted);
    }

    static PaperDialogDefinition of(UiDialog dialog) {
        Objects.requireNonNull(dialog, "dialog");
        return new PaperDialogDefinition(dialog);
    }

    UiDialog.Kind kind() {
        return kind;
    }

    Component title() {
        return title;
    }

    Component body() {
        return body;
    }

    Component confirmLabel() {
        return confirmLabel;
    }

    Component cancelLabel() {
        return cancelLabel;
    }

    /** Whether the dialog can be dismissed with Escape; only notices allow it. */
    boolean canCloseWithEscape() {
        return closeWithEscape;
    }

    List<Input> inputs() {
        return inputs;
    }

    /** Runs the confirm callback exactly once; the platform closes the dialog first. */
    void confirm() {
        source.onConfirm().run();
    }

    /** Runs the cancel callback exactly once; the platform closes the dialog first. */
    void cancel() {
        source.onCancel().run();
    }

    /**
     * Normalizes the response into the string map {@link UiDialog#onSubmit()} receives.
     *
     * @return the answers, or {@code null} when a required text field is blank (the caller shows
     *     the form again and must not submit)
     */
    Map<String, String> answers(DialogResponseView response) {
        Objects.requireNonNull(response, "response");
        Map<String, String> answers = new LinkedHashMap<>();
        for (Input input : inputs) {
            String value = answer(input, response);
            if (value == null) {
                return null;
            }
            answers.put(input.key(), value);
        }
        return answers;
    }

    /**
     * Runs the submit callback when the response is valid; a blank required field re-prompts
     * instead and no submission happens.
     */
    void submit(DialogResponseView response) {
        Map<String, String> answers = answers(response);
        if (answers != null) {
            source.onSubmit().accept(Map.copyOf(answers));
        }
    }

    /**
     * Formats a slider answer. {@link Float#toString(float)} is the shortest representation that
     * round-trips the float the player saw, so a slider on {@code 0.1} submits {@code "0.1"} rather
     * than the {@code 0.10000000149011612} a {@code float -> double} widening produced (AUD-UI-06).
     */
    static String formatNumber(float value) {
        String text = Float.toString(value);
        return text.endsWith(".0") ? text.substring(0, text.length() - 2) : text;
    }

    private static Input input(UiDialog.Field field) {
        Form.Field source = field.source();
        if (source instanceof Form.TextField text) {
            return new Input(
                    source,
                    field.key(),
                    field.label(),
                    InputKind.TEXT,
                    text.initial(),
                    null,
                    false,
                    0F,
                    0F,
                    0F,
                    0F,
                    List.of());
        }
        if (source instanceof Form.ToggleField toggle) {
            return new Input(
                    source,
                    field.key(),
                    field.label(),
                    InputKind.TOGGLE,
                    null,
                    null,
                    toggle.initial(),
                    0F,
                    0F,
                    0F,
                    0F,
                    List.of());
        }
        if (source instanceof Form.NumberField number) {
            return new Input(
                    source,
                    field.key(),
                    field.label(),
                    InputKind.NUMBER,
                    null,
                    null,
                    false,
                    (float) number.min(),
                    (float) number.max(),
                    (float) number.step(),
                    (float) number.initial(),
                    List.of());
        }
        if (source instanceof Form.ChoiceField choice) {
            List<Option> options = new ArrayList<>(field.options().size());
            for (UiDialog.Option option : field.options()) {
                options.add(new Option(option.id(), option.label()));
            }
            return new Input(
                    source,
                    field.key(),
                    field.label(),
                    InputKind.CHOICE,
                    null,
                    choice.initial(),
                    false,
                    0F,
                    0F,
                    0F,
                    0F,
                    options);
        }
        throw new IllegalStateException("unsupported form field: " + source);
    }

    private String answer(Input input, DialogResponseView response) {
        return switch (input.kind()) {
            case TEXT -> {
                String value = response.getText(input.key());
                if (input.source() instanceof Form.TextField text
                        && text.required()
                        && (value == null || value.isBlank())) {
                    source.onMissingRequired().run();
                    yield null;
                }
                yield value == null ? input.initialText() : value;
            }
            case TOGGLE -> {
                Boolean value = response.getBoolean(input.key());
                yield String.valueOf(value == null ? input.initialToggle() : value);
            }
            case NUMBER -> {
                Float value = response.getFloat(input.key());
                // Stay in the float domain on both branches: widening to double reintroduces the
                // binary-float artifact the dialog does not show (AUD-UI-06).
                yield formatNumber(value == null ? input.initialNumber() : value);
            }
            case CHOICE -> {
                String value = response.getText(input.key());
                yield value == null || value.isBlank() ? input.initialChoice() : value;
            }
        };
    }
}
