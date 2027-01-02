package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;

/** A side-effect-free selection. Never filter by permission until the best tier is unique. */
record Selection(
        NamespacedKey key, Recipes.Active active, Machine machine, int rank, char[] slots) {
    static final Selection PASS = new Selection(null, null, null, -1, null);
    static final Selection OTHER_DEVICE = new Selection(null, null, null, -3, null);
    static final Selection DENY = new Selection(null, null, null, -2, null);

    static Selection choose(
            Map<NamespacedKey, Recipes.Active> recipes,
            Machine machine,
            NamespacedKey nativeKey,
            ItemStack[] inputs,
            ItemStack nativeBottle) {
        boolean brewing = machine.type() == Material.BREWING_STAND;
        boolean owned = nativeKey != null && recipes.containsKey(nativeKey);
        Selection best = PASS;
        boolean ambiguous = false;
        for (var entry : recipes.entrySet()) {
            Recipes.Active active = entry.getValue();
            if (!accepts(machine.type(), active.spec().kind())) continue;
            NamespacedKey key = entry.getKey();
            int rank = ((Policy) active.rules()).targets().rank(machine, key);
            if (brewing
                    && nativeBottle != null
                    && active.result().equals(nativeBottle)
                    && !Stock.empty(inputs[0])
                    && !Stock.empty(inputs[1])
                    && active.matchers().get('A').test(inputs[0])
                    && active.matchers().get('B').test(inputs[1])) owned = true;
            if (rank < 0 || rank < best.rank) continue;
            if (rank == 0
                    && (brewing
                            ? nativeBottle != null && !active.result().equals(nativeBottle)
                            : !owned)) continue;
            char[] match = Inputs.match(active, inputs);
            if (match == null) continue;
            if (rank == best.rank) ambiguous = true;
            else {
                best = new Selection(key, active, machine, rank, match);
                ambiguous = false;
            }
        }
        if (ambiguous) return DENY;
        if (best == PASS && owned) {
            var original = nativeKey == null ? null : recipes.get(nativeKey);
            if (original != null
                    && ((Policy) original.rules()).targets().rank(machine, nativeKey) < 0)
                return OTHER_DEVICE;
            return DENY;
        }
        return best;
    }

    static boolean accepts(Material type, Recipes.Kind kind) {
        return switch (type) {
            case CRAFTER ->
                    kind == Recipes.Kind.SHAPED
                            || kind == Recipes.Kind.SHAPELESS
                            || kind == Recipes.Kind.TRANSMUTE;
            case FURNACE -> kind == Recipes.Kind.FURNACE;
            case BLAST_FURNACE -> kind == Recipes.Kind.BLASTING;
            case SMOKER -> kind == Recipes.Kind.SMOKING;
            case CAMPFIRE, SOUL_CAMPFIRE -> kind == Recipes.Kind.CAMPFIRE;
            case BREWING_STAND -> kind == Recipes.Kind.BREWING;
            default -> false;
        };
    }

    Policy policy() {
        return (Policy) active.rules();
    }

    CraftContext context(ItemStack[] inputs, ItemStack base) {
        return new CraftContext(
                machine.location().getWorld(),
                null,
                inputs,
                base,
                -1,
                active.spec().kind(),
                machine,
                key);
    }

    boolean allowed(ItemStack[] inputs) {
        return active != null && policy().allowed(context(Stock.copy(inputs), active.result()));
    }

    Craft compute(ItemStack[] source, ItemStack base) {
        if (active == null) return null;
        ItemStack[] copy = Stock.copy(source);
        return Craft.finish(policy(), context(copy, base), copy, slots);
    }

    boolean unchanged(Stations stations, Machine current) {
        return active != null && stations.recipes.get(key) == active && machine.equals(current);
    }
}
