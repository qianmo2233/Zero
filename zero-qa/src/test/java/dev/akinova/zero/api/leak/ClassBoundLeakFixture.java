package dev.akinova.zero.api.leak;

import org.bukkit.inventory.meta.ItemMeta;

/** Negative fixture: a non-allowlisted platform type as a class type-parameter bound. */
public final class ClassBoundLeakFixture<T extends ItemMeta> {}
