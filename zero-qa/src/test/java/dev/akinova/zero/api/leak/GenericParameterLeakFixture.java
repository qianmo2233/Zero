package dev.akinova.zero.api.leak;

import java.util.List;
import org.bukkit.inventory.Inventory;

/** Negative fixture: a non-allowlisted platform type inside a generic parameter argument. */
public final class GenericParameterLeakFixture {
    public void apply(List<Inventory> inventories) {}
}
