package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;

final class EquipmentStations implements Listener {
    private final Stations stations;

    EquipmentStations(Stations stations) {
        this.stations = stations;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void smelting(FurnaceStartSmeltEvent event) {
        begin(event, event.getRecipe(), event::setTotalCookTime);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void cooking(CampfireStartEvent event) {
        begin(event, event.getRecipe(), event::setTotalCookTime);
    }

    private void begin(
            InventoryBlockStartEvent event,
            CookingRecipe<?> nativeRecipe,
            java.util.function.IntConsumer time) {
        Block block = event.getBlock();
        try {
            if (!(block.getState() instanceof TileState first)) return;
            int slot = first instanceof Campfire fire ? Campfires.free(fire) : 0;
            if (slot < 0) return;
            if (!stations.relevant(first, nativeRecipe.getKey())
                    && !stations.work.present(first, slot)) return;
            var input = new ItemStack[] {event.getSource().clone()};
            if (first instanceof Campfire) input[0].setAmount(1);
            var selected = stations.select(first, nativeRecipe.getKey(), input);
            TileState tile = (TileState) block.getState();
            if (selected == Selection.PASS && !stations.work.present(tile, slot)) return;
            if (selected == Selection.OTHER_DEVICE
                    && stations.originals.original(nativeRecipe)
                            instanceof CookingRecipe<?> other) {
                time.accept(other.getCookingTime());
                selected = Selection.PASS;
            }
            boolean allowed = stations.work.start(tile, slot, selected, input);
            if (!tile.update(false, false))
                throw new IllegalStateException("Could not start cooking");
            if (allowed) time.accept(selected.active().spec().ticks());
        } catch (RuntimeException ex) {
            stations.failed("start cooking", ex);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void cook(BlockCookEvent event) {
        Block block = event.getBlock();
        boolean campfire =
                block.getType() == Material.CAMPFIRE || block.getType() == Material.SOUL_CAMPFIRE;
        try {
            if (!(block.getState() instanceof TileState first)) return;
            var nativeKey = event.getRecipe() == null ? null : event.getRecipe().getKey();
            int slot =
                    first instanceof Campfire fire
                            ? Campfires.finished(fire, event.getSource())
                            : 0;
            if (slot < 0) {
                if (stations.relevant(first, nativeKey)) event.setResult(event.getSource().clone());
                return;
            }
            if (nativeKey == null) nativeKey = stations.work.startedKey(first, slot);
            if (!stations.relevant(first, nativeKey) && !stations.work.present(first, slot)) return;
            var input = new ItemStack[] {event.getSource().clone()};
            var selected = stations.select(first, nativeKey, input);
            TileState tile = (TileState) block.getState();
            if (selected == Selection.PASS && !stations.work.present(tile, slot)) return;
            if (selected == Selection.OTHER_DEVICE
                    && !stations.work.present(tile, slot)
                    && stations.originals.original(event.getRecipe())
                            instanceof CookingRecipe<?> other) {
                event.setResult(other.getResult());
                return;
            }
            if (campfire) event.setResult(input[0].clone());
            else event.setCancelled(true);
            if (!stations.work.finish(tile, slot, selected, input)) {
                tile.update(false, false);
                return;
            }
            Craft craft = selected.compute(input, selected.active().result());
            if (!selected.unchanged(stations, stations.machines.read(block))) return;
            if (craft == null) {
                tile.update(false, false);
                return;
            }
            if (campfire) {
                if (!tile.update(false, false)) return;
                event.setResult(craft.output());
                Location above = block.getLocation().add(.5, 1, .5);
                if (craft.remaining()[0] != null) drop(above, craft.remaining()[0]);
                craft.overflow().forEach(stack -> drop(above, stack));
                return;
            }
            if (!(tile instanceof Furnace furnace)) return;
            FurnaceInventory inventory = furnace.getSnapshotInventory();
            if (!input[0].equals(inventory.getSmelting())) return;
            var result = new ItemStack[] {Stock.copy(inventory.getResult())};
            if (Stock.insert(result, craft.output(), inventory.getMaxStackSize()) != 0) return;
            inventory.setSmelting(craft.remaining()[0]);
            inventory.setResult(result[0]);
            var recipe = stations.plugin.getServer().getRecipe(selected.key());
            if (!(recipe instanceof CookingRecipe<?> cooking)) return;
            furnace.setRecipeUsedCount(cooking, furnace.getRecipeUsedCount(selected.key()) + 1);
            furnace.setCookTime((short) 0);
            if (furnace.update(false, false))
                craft.overflow().forEach(item -> drop(block.getLocation().add(.5, 1, .5), item));
        } catch (RuntimeException ex) {
            if (campfire) event.setResult(event.getSource().clone());
            else event.setCancelled(true);
            stations.failed("cooking", ex);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void automatic(CrafterCraftEvent event) {
        Block block = event.getBlock();
        try {
            if (!(block.getState() instanceof Crafter crafter)) return;
            var nativeKey = event.getRecipe().getKey();
            if (!stations.relevant(crafter, nativeKey)) return;
            Inventory source = crafter.getInventory();
            ItemStack[] before = Stock.copy(source.getContents());
            var selected = stations.select(crafter, nativeKey, before);
            if (selected == Selection.PASS) return;
            event.setCancelled(true);
            if (selected == Selection.OTHER_DEVICE) {
                var original = stations.originals.original(event.getRecipe());
                if (original != null) {
                    event.setResult(original.getResult());
                    event.setCancelled(false);
                }
                return;
            }
            if (selected == Selection.DENY) return;
            ItemStack base =
                    selected.key().equals(nativeKey)
                            ? event.getResult()
                            : selected.active().result();
            if (!selected.key().equals(nativeKey)
                    && selected.active().spec().kind() == Recipes.Kind.TRANSMUTE) {
                for (int i = 0; i < before.length; i++)
                    if (selected.slots()[i] == 'A')
                        base = before[i].asOne().withType(base.getType());
            }
            var craft = selected.compute(before, base);
            if (craft == null) return;
            String direction =
                    ((org.bukkit.block.data.type.Crafter) block.getBlockData())
                            .getOrientation()
                            .name();
            BlockFace face = BlockFace.valueOf(direction.substring(0, direction.indexOf('_')));
            Block next = block.getRelative(face);
            if (!stations.plugin.getServer().isOwnedByCurrentRegion(next)
                    || !next.getWorld().isChunkLoaded(next.getX() >> 4, next.getZ() >> 4)) return;
            List<ItemStack> eject = new ArrayList<>();
            List<ItemStack> output = new ArrayList<>();
            output.add(craft.output());
            output.addAll(craft.overflow());
            BlockState state = next.getState();
            Inventory destination =
                    state instanceof Container container ? container.getInventory() : null;
            if (destination != null && !safeTarget(destination.getType())) return;
            ItemStack[] target =
                    destination == null ? null : Stock.copy(destination.getStorageContents());
            ItemStack[] original = destination == null ? null : Stock.copy(target);
            for (ItemStack product : output) {
                if (destination == null) {
                    eject.add(product);
                    continue;
                }
                var move = new InventoryMoveItemEvent(source, product.clone(), destination, true);
                if (!move.callEvent()) return;
                ItemStack moved = move.getItem();
                if (!Stock.fits(moved)) return;
                int left =
                        state instanceof Crafter receiver
                                ? Stock.distribute(target, moved, receiver::isSlotDisabled)
                                : Stock.insert(target, moved, destination.getMaxStackSize());
                if (left > 0) eject.add(moved.asQuantity(left));
            }
            if (!Arrays.equals(before, Stock.copy(source.getContents()))) return;
            if (destination != null
                    && !Arrays.equals(original, Stock.copy(destination.getStorageContents())))
                return;
            var current = stations.machines.read(block);
            if (!selected.unchanged(stations, current) || !selected.allowed(before)) return;
            writeChanges(source, before, craft.remaining());
            if (destination != null) writeChanges(destination, original, target);
            Location mouth =
                    block.getLocation().add(.5, .5, .5).add(face.getDirection().multiply(.75));
            eject.forEach(stack -> drop(mouth, stack));
        } catch (RuntimeException ex) {
            event.setCancelled(true);
            stations.failed("automatic craft", ex);
        }
    }

    // Even setting null in an empty crafter slot re-enables it on Paper. Preserve
    // disabled slots by writing only cells that actually changed.
    static void writeChanges(Inventory inventory, ItemStack[] before, ItemStack[] after) {
        for (int i = 0; i < before.length; i++) {
            if (!Objects.equals(before[i], after[i])) inventory.setItem(i, after[i]);
        }
    }

    private static boolean safeTarget(InventoryType type) {
        return switch (type) {
            case CHEST, BARREL, HOPPER, DISPENSER, DROPPER, CRAFTER -> true;
            default -> false;
        };
    }

    static void drop(Location point, ItemStack stack) {
        point.getWorld().dropItem(point, stack.clone());
    }
}
