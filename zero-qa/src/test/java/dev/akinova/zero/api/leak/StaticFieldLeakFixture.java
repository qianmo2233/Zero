package dev.akinova.zero.api.leak;

import org.bukkit.inventory.meta.ItemMeta;

/** Negative fixture: a public static field of a non-allowlisted platform type. */
public final class StaticFieldLeakFixture {
    public static ItemMeta META;
}
