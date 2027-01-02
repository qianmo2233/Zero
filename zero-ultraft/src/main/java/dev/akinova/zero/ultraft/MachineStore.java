package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Pdc;
import java.util.*;
import java.util.function.BiFunction;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Each operation refreshes the tile on its owning region. Only the plugin's keys are changed. */
final class MachineStore {
    private final Plugin owner;
    private final NamespacedKey idKey;
    private final NamespacedKey bindingsKey;
    private final NamespacedKey boundId;
    private final Map<Material, Boolean> defaults;
    private final Map<NamespacedKey, Boolean> modelDefaults;
    private final BiFunction<Location, Pdc.View, NamespacedKey> model;
    private final BiFunction<Location, Pdc.View, String> identifier;

    MachineStore(
            Plugin owner,
            Map<Material, Boolean> defaults,
            Map<NamespacedKey, Boolean> modelDefaults,
            BiFunction<Location, Pdc.View, NamespacedKey> model,
            BiFunction<Location, Pdc.View, String> identifier) {
        this.owner = owner;
        this.defaults = Map.copyOf(defaults);
        this.modelDefaults = Map.copyOf(modelDefaults);
        this.model = model;
        this.identifier = identifier;
        idKey = new NamespacedKey(owner, "ultraft/instance");
        boundId = new NamespacedKey(owner, "ultraft/bound_id");
        bindingsKey = new NamespacedKey(owner, "ultraft/bindings");
    }

    private TileState current(Block block) {
        if (!owner.getServer().isOwnedByCurrentRegion(block))
            throw new IllegalStateException("Access the machine on its owning region");
        if (!block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4)
                || !Machine.supports(block.getType())
                || !(block.getState() instanceof TileState state))
            throw new IllegalArgumentException("Expected a loaded automation device");
        return state;
    }

    boolean hasBindings(TileState tile) {
        return tile.getPersistentDataContainer().has(bindingsKey);
    }

    private Set<NamespacedKey> keys(TileState state, String machineId) {
        var data = state.getPersistentDataContainer();
        var keys = new HashSet<NamespacedKey>();
        if (!machineId.equals(data.get(boundId, PersistentDataType.STRING))) return keys;
        for (String raw :
                data.getOrDefault(bindingsKey, PersistentDataType.LIST.strings(), List.of())) {
            NamespacedKey key = NamespacedKey.fromString(raw);
            if (key == null || !key.getNamespace().equals(idKey.getNamespace()))
                throw new IllegalStateException("Invalid saved Ultraft binding");
            keys.add(key);
        }
        return keys;
    }

    private String id(TileState state, boolean initialize) {
        String custom = identifier.apply(state.getLocation(), Pdc.View.of(state));
        if (custom != null) return Machine.checkId(custom);
        var data = state.getPersistentDataContainer();
        String id = data.get(idKey, PersistentDataType.STRING);
        if (id == null) {
            if (!initialize) return "";
            id = UUID.randomUUID().toString();
            data.set(idKey, PersistentDataType.STRING, id);
        }
        return Machine.checkId(id);
    }

    // A foreign event must not change the tile merely to look for a match.
    Machine inspect(TileState state) {
        return snapshot(state, id(state, false));
    }

    Machine read(Block block) {
        TileState state = current(block);
        boolean hasId = state.getPersistentDataContainer().has(idKey);
        String id = id(state, true);
        if (!hasId && state.getPersistentDataContainer().has(idKey)) save(state);
        return snapshot(state, id);
    }

    private Machine snapshot(TileState state, String id) {
        NamespacedKey modelKey = model.apply(state.getLocation(), Pdc.View.of(state));
        boolean allowed = defaults.getOrDefault(state.getType(), false);
        return new Machine(
                state.getType(),
                modelKey,
                id,
                state.getLocation(),
                Set.copyOf(keys(state, id)),
                modelKey == null ? allowed : modelDefaults.getOrDefault(modelKey, allowed));
    }

    boolean change(Block block, String expected, NamespacedKey key, boolean bind) {
        if (!key.getNamespace().equals(idKey.getNamespace()))
            throw new IllegalArgumentException("Recipe must belong to " + owner.getName());
        TileState state = current(block);
        String id = id(state, bind);
        if (expected != null && !expected.equals(id))
            throw new IllegalStateException("Machine was replaced");
        Set<NamespacedKey> keys = keys(state, id);
        if (!(bind ? keys.add(key) : keys.remove(key))) return false;
        var data = state.getPersistentDataContainer();
        if (keys.isEmpty()) {
            data.remove(bindingsKey);
            data.remove(boundId);
        } else {
            data.set(boundId, PersistentDataType.STRING, id);
            data.set(
                    bindingsKey,
                    PersistentDataType.LIST.strings(),
                    keys.stream().map(NamespacedKey::toString).sorted().toList());
        }
        save(state);
        return true;
    }

    private static void save(TileState tile) {
        if (!tile.update(false, false))
            throw new IllegalStateException("Could not commit machine data");
    }
}
