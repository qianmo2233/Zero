package dev.akinova.zero.api.leak;

import org.bukkit.inventory.meta.ItemMeta;

/** Negative fixture: a non-allowlisted platform array return type. */
public final class ArrayReturnLeakFixture {
    public ItemMeta[] meta() {
        return new ItemMeta[0];
    }
}
