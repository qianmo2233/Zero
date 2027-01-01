package dev.akinova.zero.ultraft;

import java.util.*;
import java.util.function.Function;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;

/** One slot's precondition and pure remainder calculation. */
record Cost(int minimum, Function<CraftContext, ItemStack> remaining, ItemStack extra) {
    Cost {
        if (minimum < 1 || minimum > 99)
            throw new IllegalArgumentException("Quantity must be between 1 and 99");
        Objects.requireNonNull(remaining);
    }

    static Cost take(int count) {
        return new Cost(count, new Take(count), null);
    }

    private record Take(int count) implements Function<CraftContext, ItemStack> {
        @Override
        public ItemStack apply(CraftContext ctx) {
            return subtract(ctx.item(), count);
        }
    }

    static Cost keep() {
        return custom(CraftContext::item);
    }

    static Cost custom(Function<CraftContext, ItemStack> fn) {
        return new Cost(1, fn, null);
    }

    static Cost returning(ItemStack item) {
        if (!Stock.fits(item)) throw new IllegalArgumentException("Invalid return item");
        return new Cost(1, new Take(1), item.clone());
    }

    static Cost damage(int points) {
        if (points < 1) throw new IllegalArgumentException("Damage must be positive");
        return custom(
                ctx -> {
                    var item = ctx.item();
                    if (!(item.getItemMeta() instanceof Damageable meta) || item.getAmount() != 1)
                        throw new IllegalArgumentException("Expected one damageable tool");
                    int max =
                            meta.hasMaxDamage()
                                    ? meta.getMaxDamage()
                                    : item.getType().getMaxDurability();
                    if (max <= 0) throw new IllegalArgumentException("Tool has no durability");
                    if (meta.isUnbreakable()) return item;
                    if (points >= max - meta.getDamage()) return null;
                    meta.setDamage(meta.getDamage() + points);
                    item.setItemMeta(meta);
                    return item;
                });
    }

    private static ItemStack subtract(ItemStack item, int count) {
        return item.getAmount() == count ? null : item.asQuantity(item.getAmount() - count);
    }

    static ItemStack apply(Cost cost, CraftContext ctx, List<ItemStack> extra) {
        ItemStack rest;
        ItemStack byproduct = null;
        if (cost == null) {
            ItemStack item = ctx.item();
            rest = subtract(item, 1);
            switch (ctx.kind()) {
                case SHAPED, SHAPELESS, TRANSMUTE, BREWING -> {
                    var type = item.getType().asItemType().getCraftingRemainingItem();
                    if (type != null) byproduct = type.createItemStack();
                }
                default -> {}
            }
        } else {
            rest = Stock.copy(cost.remaining.apply(ctx));
            byproduct = Stock.copy(cost.extra);
        }
        if (rest != null && !Stock.fits(rest))
            throw new IllegalArgumentException("Invalid remainder");
        if (byproduct != null) {
            if (rest == null) return byproduct;
            extra.add(byproduct);
        }
        return rest;
    }
}
