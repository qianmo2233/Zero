package dev.akinova.zero.bukkit.item.internal;

import dev.akinova.zero.api.item.ItemMarker;
import dev.akinova.zero.api.item.ItemSpec;
import dev.akinova.zero.api.item.Items;
import dev.akinova.zero.api.item.spi.ItemRenderer;
import dev.akinova.zero.api.text.Messages;
import java.util.Objects;
import net.kyori.adventure.audience.Audience;
import org.bukkit.inventory.ItemStack;

/**
 * The default platform renderer: literal and parsed text is rendered by {@link Items}, while
 * catalog keys are resolved through the plugin's {@link Messages} for the viewer's locale.
 *
 * <p>The renderer has exactly one marker identity: both overloads write and read the marker keys
 * the renderer was constructed with ({@code zero.items()} receives {@link ItemMarker#forPlugin}).
 * The no-viewer overload resolves catalog keys in the fallback locale, so a stack rendered for a
 * console path reads back with the same {@code ItemMarker} instance (AUD-E2E-03).
 */
public final class MessagesItemRenderer implements ItemRenderer {

    private final Messages messages;
    private final ItemMarker marker;

    public MessagesItemRenderer(Messages messages) {
        this(messages, ItemMarker.defaultMarker());
    }

    public MessagesItemRenderer(Messages messages, ItemMarker marker) {
        this.messages = Objects.requireNonNull(messages, "messages");
        this.marker = Objects.requireNonNull(marker, "marker");
    }

    @Override
    public ItemStack render(ItemSpec spec) {
        return Items.render(spec, messages, null, marker);
    }

    @Override
    public ItemStack render(ItemSpec spec, Audience viewer) {
        return Items.render(spec, messages, viewer, marker);
    }
}
