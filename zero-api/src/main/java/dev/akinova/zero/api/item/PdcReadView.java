package dev.akinova.zero.api.item;

import io.papermc.paper.persistence.PersistentDataContainerView;
import io.papermc.paper.persistence.PersistentDataKey;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Package-private read-only view over one persistent data holder. Item stacks resolve their current
 * metadata on every read because {@link ItemStack#getItemMeta()} returns a copy; other holders keep
 * the live container view handed out when the view was created.
 */
final class PdcReadView implements Pdc.View {

    private final ItemStack stack;
    private final PersistentDataContainerView container;

    private PdcReadView(ItemStack stack, PersistentDataContainerView container) {
        this.stack = stack;
        this.container = container;
    }

    static PdcReadView of(ItemStack stack) {
        return new PdcReadView(Objects.requireNonNull(stack, "stack"), null);
    }

    static PdcReadView of(PersistentDataContainerView container) {
        return new PdcReadView(null, Objects.requireNonNull(container, "container"));
    }

    @Override
    public <T> Optional<T> get(Pdc.Key<T> key) {
        Objects.requireNonNull(key, "key");
        PersistentDataContainerView current = container();
        if (current == null) {
            return Optional.empty();
        }
        PersistentDataKey<T> dataKey = key.dataKey();
        try {
            if (!current.has(dataKey)) {
                return Optional.empty();
            }
            return Optional.ofNullable(current.get(dataKey));
        } catch (RuntimeException failure) {
            // A foreign or corrupt value is absent for this typed read; callers scanning holders
            // should not have to catch platform conversion failures.
            return Optional.empty();
        }
    }

    @Override
    public boolean has(Pdc.Key<?> key) {
        Objects.requireNonNull(key, "key");
        PersistentDataContainerView current = container();
        if (current == null) {
            return false;
        }
        try {
            return current.has(key.dataKey());
        } catch (RuntimeException failure) {
            return false;
        }
    }

    @Override
    public Set<NamespacedKey> keys() {
        PersistentDataContainerView current = container();
        if (current == null) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(current.getKeys()));
    }

    @Override
    public boolean isEmpty() {
        PersistentDataContainerView current = container();
        return current == null || current.isEmpty();
    }

    private PersistentDataContainerView container() {
        if (stack == null) {
            return container;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer();
    }
}
