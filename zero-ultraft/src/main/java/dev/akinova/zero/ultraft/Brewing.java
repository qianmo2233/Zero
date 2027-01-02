package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.NamespacedKey;
import org.bukkit.block.BrewingStand;
import org.bukkit.event.*;
import org.bukkit.event.block.BrewingStartEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.inventory.ItemStack;

/** Select independently, commit once. No recipe key is exposed by Paper for a brew. */
final class Brewing implements Listener {
    private final Stations stations;

    Brewing(Stations stations) {
        this.stations = stations;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void start(BrewingStartEvent event) {
        try {
            if (!(event.getBlock().getState() instanceof BrewingStand initial)
                    || !stations.relevant(initial, null)) return;
            Machine device = stations.machines.inspect(initial);
            var stand = initial;
            var items = Stock.copy(stand.getSnapshotInventory().getContents());
            boolean changed = false;
            for (int i = 0; i < 3; i++) {
                ItemStack[] pair = {items[i], items[3]};
                Selection selected =
                        Stock.empty(items[i]) || Stock.empty(items[3])
                                ? Selection.PASS
                                : Selection.choose(stations.recipes, device, null, pair, null);
                if (selected.active() != null && device.id().isEmpty()) {
                    device = stations.machines.read(event.getBlock());
                    stand = (BrewingStand) event.getBlock().getState();
                    selected =
                            new Selection(
                                    selected.key(),
                                    selected.active(),
                                    device,
                                    selected.rank(),
                                    selected.slots());
                }
                changed |= selected != Selection.PASS || stations.work.present(stand, i);
                stations.work.start(stand, i, selected, pair);
            }
            if (changed && !stand.update(false, false))
                throw new IllegalStateException("Could not record brewing start");
        } catch (RuntimeException ex) {
            stations.failed("start brewing", ex);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void brew(BrewEvent event) {
        var inventory = event.getContents();
        try {
            if (!(event.getBlock().getState() instanceof BrewingStand initial)) return;
            if (!stations.relevant(initial, null)
                    && !stations.work.present(initial, 0)
                    && !stations.work.present(initial, 1)
                    && !stations.work.present(initial, 2)) return;
            var machine = stations.machines.inspect(initial);
            var stand = (BrewingStand) event.getBlock().getState();
            var before = Stock.copy(inventory.getContents());
            Selection[] chosen = select(stations.recipes, machine, before, event.getResults());
            boolean applied = false;
            boolean valid = true;
            for (int i = 0; i < 3; i++) {
                boolean pending = stations.work.present(stand, i);
                if (chosen[i] == Selection.PASS && !pending) continue;
                boolean required = stations.work.bound(stand, i);
                boolean same =
                        stations.work.finish(
                                stand, i, chosen[i], new ItemStack[] {before[i], before[3]});
                if (chosen[i] == Selection.PASS && !required) continue;
                applied = true;
                valid &= same;
            }
            if (!applied) return;
            event.setCancelled(true);
            if (!valid) {
                stand.update(false, false);
                return;
            }
            var batch = plan(chosen, before, event.getResults());
            if (batch == null
                    || batch.items() == null
                    || !Arrays.equals(before, Stock.copy(inventory.getContents()))) return;
            var current = stations.machines.read(event.getBlock());
            for (var s : chosen) if (s != Selection.PASS && !s.unchanged(stations, current)) return;
            stand.getSnapshotInventory().setContents(batch.items());
            if (stand.update(false, false))
                batch.extra()
                        .forEach(
                                item ->
                                        EquipmentStations.drop(
                                                event.getBlock().getLocation().add(.5, 1, .5),
                                                item));
        } catch (RuntimeException ex) {
            event.setCancelled(true);
            stations.failed("brewing", ex);
        }
    }

    record Batch(ItemStack[] items, List<ItemStack> extra) {}

    static Selection[] select(
            Map<NamespacedKey, Recipes.Active> recipes,
            Machine machine,
            ItemStack[] contents,
            List<ItemStack> vanilla) {
        Selection[] result = {Selection.PASS, Selection.PASS, Selection.PASS};
        if (!Stock.empty(contents[3]))
            for (int i = 0; i < 3; i++) {
                if (!Stock.empty(contents[i]) && i < vanilla.size())
                    result[i] =
                            Selection.choose(
                                    recipes,
                                    machine,
                                    null,
                                    new ItemStack[] {contents[i], contents[3]},
                                    vanilla.get(i));
            }
        return result;
    }

    static Batch plan(Selection[] choices, ItemStack[] contents, List<ItemStack> vanilla) {
        ItemStack[] updated = Stock.copy(contents);
        List<ItemStack> extra = new ArrayList<>();
        Cost shared = null;
        CraftContext first = null;
        for (int i = 0; i < 3; i++) {
            if (Stock.empty(contents[i]) || i >= vanilla.size()) continue;
            Selection choice = choices[i];
            if (choice == Selection.DENY) return new Batch(null, List.of());
            if (choice == Selection.PASS) {
                updated[i] = Stock.copy(vanilla.get(i));
                continue;
            }
            Policy rule = choice.policy();
            CraftContext ctx =
                    choice.context(
                            new ItemStack[] {contents[i], contents[3]}, choice.active().result());
            Cost ingredient = rule.costs().get('B');
            if (first != null && !Objects.equals(shared, ingredient))
                return new Batch(null, List.of());
            if (first == null) {
                first = ctx;
                shared = ingredient;
            }
            ItemStack product = rule.product(ctx);
            if (!Stock.fits(product)) return new Batch(null, List.of());
            updated[i] = product.clone();
            Cost bottle = rule.costs().get('A');
            if (bottle != null) {
                var rest = Cost.apply(bottle, ctx.at(0), extra);
                if (rest != null) extra.add(rest);
            }
        }
        if (first == null) return null;
        updated[3] = Cost.apply(shared, first.at(1), extra);
        return new Batch(updated, List.copyOf(extra));
    }
}
