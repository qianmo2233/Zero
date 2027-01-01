package dev.akinova.zero.api.item;

import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentType;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;

/**
 * The frozen value state of an {@link ItemSpec}: every attribute copied into immutable containers,
 * with the value semantics ({@link #equals(Object)}, {@link #hashCode()}, {@link #toString()}) that
 * {@code ItemSpec} exposes. Keeping the state in its own value type keeps {@code ItemSpec} (a
 * public API type near the file-size budget) focused on its documented accessors.
 *
 * <p>Package-private implementation detail: no public API lives here.
 */
final class ItemSpecValues {

    private final Material material;
    private final int amount;
    private final Text name;
    private final List<Text> lore;
    private final String marker;
    private final Map<DataComponentType, Object> components;
    private final Set<DataComponentType> flags;
    private final Map<DataComponentType, Object> rawComponents;
    private final Set<DataComponentType> rawFlags;
    private final ItemComponents typed;

    ItemSpecValues(ItemSpecDraft draft) {
        this.material = draft.material();
        this.amount = draft.amount();
        this.name = draft.name();
        this.lore = List.copyOf(draft.lore());
        this.marker = draft.marker();
        this.components = Map.copyOf(draft.components());
        this.flags = Set.copyOf(draft.flags());
        this.rawComponents = Map.copyOf(draft.rawComponents());
        this.rawFlags = Set.copyOf(draft.rawFlags());
        this.typed = draft.buildTyped();
    }

    Material material() {
        return material;
    }

    int amount() {
        return amount;
    }

    Text name() {
        return name;
    }

    List<Text> lore() {
        return lore;
    }

    String marker() {
        return marker;
    }

    Map<DataComponentType, Object> components() {
        return components;
    }

    Set<DataComponentType> flags() {
        return flags;
    }

    Map<DataComponentType, Object> rawComponents() {
        return rawComponents;
    }

    Set<DataComponentType> rawFlags() {
        return rawFlags;
    }

    ItemComponents typed() {
        return typed;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof ItemSpecValues values
                        && amount == values.amount
                        && material == values.material
                        && Objects.equals(name, values.name)
                        && lore.equals(values.lore)
                        && Objects.equals(marker, values.marker)
                        && components.equals(values.components)
                        && flags.equals(values.flags)
                        && rawComponents.equals(values.rawComponents)
                        && rawFlags.equals(values.rawFlags)
                        && typed.equals(values.typed);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                material,
                amount,
                name,
                lore,
                marker,
                components,
                flags,
                rawComponents,
                rawFlags,
                typed);
    }

    @Override
    public String toString() {
        return "ItemSpec[material="
                + material
                + ", amount="
                + amount
                + ", name="
                + name
                + ", lore="
                + lore
                + ", marker="
                + marker
                + ", components="
                + components
                + ", flags="
                + flags
                + ", rawComponents="
                + rawComponents
                + ", rawFlags="
                + rawFlags
                + ", "
                + typed
                + ']';
    }
}
