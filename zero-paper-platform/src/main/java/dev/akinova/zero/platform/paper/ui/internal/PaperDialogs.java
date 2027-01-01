package dev.akinova.zero.platform.paper.ui.internal;

import dev.akinova.zero.bukkit.ui.internal.UiDialog;
import dev.akinova.zero.kernel.runtime.ErrorCode;
import dev.akinova.zero.kernel.runtime.ZeroException;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;

/**
 * Converts the backend-neutral {@link UiDialog} into Paper's registry-backed dialog API. The pure
 * conversion lives in {@link PaperDialogDefinition}; this class only materializes it.
 *
 * <p>Paper's dialog builder requires a live {@code DialogInstancesProvider}. A server that does not
 * register one (for example MockBukkit) would otherwise leak an opaque {@code
 * NoSuchElementException} from Paper internals; instead the failure is reported as a {@link
 * ZeroException} with {@link ErrorCode#UI_UNAVAILABLE} and an actionable message (AUD-E2E-06).
 */
final class PaperDialogs {

    private static final int BODY_WIDTH = 320;
    private static final int BUTTON_WIDTH = 150;
    private static final ClickCallback.Options ONE_USE =
            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build();

    private PaperDialogs() {}

    static Dialog toDialog(UiDialog dialog) {
        Objects.requireNonNull(dialog, "dialog");
        PaperDialogDefinition definition = PaperDialogDefinition.of(dialog);
        try {
            return switch (definition.kind()) {
                case NOTICE -> notice(definition);
                case CONFIRM -> confirm(definition);
                case FORM -> form(definition);
            };
        } catch (ZeroException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new ZeroException(
                    ErrorCode.UI_UNAVAILABLE,
                    "Paper's dialog API is unavailable (the dialog instances provider is not"
                            + " registered). Run on a real Paper server, or inject a custom"
                            + " DialogPresenter through the platform for tests: "
                            + failure.getMessage(),
                    failure);
        }
    }

    private static Dialog notice(PaperDialogDefinition definition) {
        ActionButton ok =
                ActionButton.create(
                        definition.confirmLabel(),
                        null,
                        BUTTON_WIDTH,
                        DialogAction.customClick((response, audience) -> {}, ONE_USE));
        return Dialog.create(
                factory ->
                        factory.empty()
                                .base(base(definition, List.of()))
                                .type(DialogType.notice(ok)));
    }

    private static Dialog confirm(PaperDialogDefinition definition) {
        ActionButton yes =
                ActionButton.create(
                        definition.confirmLabel(),
                        null,
                        BUTTON_WIDTH,
                        DialogAction.customClick(
                                (response, audience) -> definition.confirm(), ONE_USE));
        ActionButton no =
                ActionButton.create(
                        definition.cancelLabel(),
                        null,
                        BUTTON_WIDTH,
                        DialogAction.customClick(
                                (response, audience) -> definition.cancel(), ONE_USE));
        return Dialog.create(
                factory ->
                        factory.empty()
                                .base(base(definition, List.of()))
                                .type(DialogType.confirmation(yes, no)));
    }

    private static Dialog form(PaperDialogDefinition definition) {
        List<DialogInput> inputs = new ArrayList<>(definition.inputs().size());
        for (PaperDialogDefinition.Input input : definition.inputs()) {
            inputs.add(input(input));
        }
        ActionButton submit =
                ActionButton.create(
                        definition.confirmLabel(),
                        null,
                        BUTTON_WIDTH,
                        DialogAction.customClick(
                                (response, audience) -> definition.submit(response), ONE_USE));
        ActionButton cancel =
                ActionButton.create(
                        definition.cancelLabel(),
                        null,
                        BUTTON_WIDTH,
                        DialogAction.customClick(
                                (response, audience) -> definition.cancel(), ONE_USE));
        return Dialog.create(
                factory ->
                        factory.empty()
                                .base(base(definition, inputs))
                                .type(DialogType.multiAction(List.of(submit), cancel, 1)));
    }

    private static DialogInput input(PaperDialogDefinition.Input input) {
        return switch (input.kind()) {
            case TEXT ->
                    DialogInput.text(input.key(), input.label())
                            .initial(input.initialText())
                            .build();
            case TOGGLE ->
                    DialogInput.bool(input.key(), input.label())
                            .initial(input.initialToggle())
                            .build();
            case NUMBER ->
                    DialogInput.numberRange(input.key(), input.label(), input.min(), input.max())
                            .initial(input.initialNumber())
                            .step(input.step())
                            .build();
            case CHOICE -> {
                List<SingleOptionDialogInput.OptionEntry> entries =
                        new ArrayList<>(input.options().size());
                for (PaperDialogDefinition.Option option : input.options()) {
                    entries.add(
                            SingleOptionDialogInput.OptionEntry.create(
                                    option.id(),
                                    option.label(),
                                    option.id().equals(input.initialChoice())));
                }
                yield DialogInput.singleOption(input.key(), input.label(), entries).build();
            }
        };
    }

    private static DialogBase base(
            PaperDialogDefinition definition, List<? extends DialogInput> inputs) {
        List<DialogBody> bodies =
                definition.body() == null || definition.body().equals(Component.empty())
                        ? List.of()
                        : List.of(DialogBody.plainMessage(definition.body(), BODY_WIDTH));
        return DialogBase.builder(Objects.requireNonNull(definition.title(), "title"))
                .body(bodies)
                .inputs(inputs)
                .canCloseWithEscape(definition.canCloseWithEscape())
                .build();
    }
}
