package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.World;
import org.bukkit.event.*;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.inventory.ItemStack;

/**
 * A batch shares exactly one reagent. Resolve each bottle separately and preserve foreign results.
 */
final class Brewing implements Listener {
    private final Stations stations;

    Brewing(Stations stations) {
        this.stations = stations;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void brew(BrewEvent event) {
        var inventory = event.getContents();
        try {
            Batch batch =
                    plan(
                            stations.recipes.values(),
                            event.getBlock().getWorld(),
                            inventory.getContents(),
                            event.getResults());
            if (batch == null) return;
            event.setCancelled(true);
            if (batch.items() == null) return;
            inventory.setContents(batch.items());
            batch.extra()
                    .forEach(
                            item ->
                                    EquipmentStations.drop(
                                            event.getBlock().getLocation().add(.5, 1, .5), item));
        } catch (RuntimeException ex) {
            event.setCancelled(true);
            stations.failed("brewing", ex);
        }
    }

    record Batch(ItemStack[] items, List<ItemStack> extra) {}

    static Batch plan(
            Collection<Recipes.Active> all,
            World world,
            ItemStack[] contents,
            List<ItemStack> vanilla) {
        ItemStack reagent = contents[3];
        if (Stock.empty(reagent)) return null;
        ItemStack[] updated = Stock.copy(contents);
        List<ItemStack> extra = new ArrayList<>();
        boolean applied = false;
        Cost shared = null;
        CraftContext first = null;
        for (int i = 0; i < 3; i++) {
            if (Stock.empty(contents[i]) || i >= vanilla.size()) continue;
            ItemStack result = vanilla.get(i);
            ItemStack[] inputs = {contents[i], reagent};
            Recipes.Active active = null;
            for (var candidate : all) {
                if (candidate.spec().kind() != Recipes.Kind.BREWING
                        || !candidate.result().equals(result)
                        || !candidate.matchers().get('A').test(inputs[0])
                        || !candidate.matchers().get('B').test(reagent)) continue;
                if (active != null) return new Batch(null, List.of());
                active = candidate;
            }
            if (active == null) {
                updated[i] = Stock.copy(result);
                continue;
            }
            Policy rule = (Policy) active.rules();
            CraftContext ctx =
                    new CraftContext(world, null, inputs, result, -1, Recipes.Kind.BREWING);
            Cost ingredient = rule.costs().get('B');
            if (Inputs.match(active, inputs) == null
                    || (applied && !Objects.equals(shared, ingredient)))
                return new Batch(null, List.of());
            if (!applied) {
                first = ctx;
                shared = ingredient;
            }
            applied = true;
            ItemStack product = rule.product(ctx);
            if (!Stock.fits(product)) return new Batch(null, List.of());
            updated[i] = product.clone();
            Cost bottle = rule.costs().get('A');
            if (bottle != null) {
                var rest = Cost.apply(bottle, ctx.at(0), extra);
                if (rest != null) extra.add(rest);
            }
        }
        if (!applied) return null;
        updated[3] = Cost.apply(shared, first.at(1), extra);
        return new Batch(updated, List.copyOf(extra));
    }
}
