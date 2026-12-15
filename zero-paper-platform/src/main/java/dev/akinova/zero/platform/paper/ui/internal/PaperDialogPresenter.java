package dev.akinova.zero.platform.paper.ui.internal;

import dev.akinova.zero.bukkit.ui.internal.DialogPresenter;
import dev.akinova.zero.bukkit.ui.internal.UiDialog;
import java.util.Objects;
import org.bukkit.entity.Player;

/**
 * Shows dialogs through {@link Player#showDialog(io.papermc.paper.dialog.DialogLike)}.
 *
 * <p>Implementation package. It is public so {@code PaperPlatform} can construct it across
 * packages; it is not part of the public contract.
 */
public final class PaperDialogPresenter implements DialogPresenter {

    @Override
    public void show(Player player, UiDialog dialog) {
        player.showDialog(PaperDialogs.toDialog(Objects.requireNonNull(dialog, "dialog")));
    }

    @Override
    public void close(Player player) {
        player.closeDialog();
    }
}
