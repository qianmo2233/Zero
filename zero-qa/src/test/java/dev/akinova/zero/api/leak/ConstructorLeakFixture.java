package dev.akinova.zero.api.leak;

import java.util.List;
import org.bukkit.inventory.Inventory;

/** Negative fixture: a non-allowlisted platform type in a public constructor parameter. */
public final class ConstructorLeakFixture {
    public ConstructorLeakFixture(List<Inventory> inventories) {}
}
