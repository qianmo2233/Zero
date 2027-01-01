package dev.akinova.zero.api.item;

import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;

/**
 * The mutable state behind {@link ItemSpec.Builder}. It owns validation and the "last write wins"
 * bookkeeping (a setter clears the matching remove/reset record and the conflicting custom model
 * data view) so {@link ItemSpec} and its public builder stay small.
 *
 * <p>Package-private implementation detail: no public API lives here.
 */
final class ItemSpecDraft {

    private final Material material;
    private final ItemComponents.Draft typed;
    private final Map<DataComponentType, Object> components = new LinkedHashMap<>();
    private final Set<DataComponentType> flags = new LinkedHashSet<>();
    private final Map<DataComponentType, Object> rawComponents = new LinkedHashMap<>();
    private final Set<DataComponentType> rawFlags = new LinkedHashSet<>();
    private int amount = 1;
    private Text name;
    private List<Text> lore = new ArrayList<>();
    private String marker;

    ItemSpecDraft(Material material) {
        Objects.requireNonNull(material, "material");
        // AIR-like and legacy materials cannot back an item stack; reject them here so callers get
        // a clear error instead of a NullPointerException from a missing ItemMeta (AUD-ITEM-04).
        // Material#isItem() is registry-backed and unusable before/without a live server, so this
        // checks the concrete constants instead.
        if (isNonItem(material)) {
            throw new IllegalArgumentException("material is not an item: " + material.name());
        }
        this.material = material;
        this.typed = new ItemComponents.Draft();
    }

    private static boolean isNonItem(Material material) {
        return material.isLegacy()
                || switch (material) {
                    case AIR, CAVE_AIR, VOID_AIR -> true;
                    default -> false;
                };
    }

    ItemSpecDraft(ItemSpec spec) {
        this.material = spec.material();
        this.amount = spec.amount();
        this.name = spec.name().orElse(null);
        this.lore = new ArrayList<>(spec.lore());
        this.typed = new ItemComponents.Draft(spec.typedComponents());
        this.marker = spec.marker().orElse(null);
        this.components.putAll(spec.components());
        this.flags.addAll(spec.flags());
        this.rawComponents.putAll(spec.rawComponents());
        this.rawFlags.addAll(spec.rawFlags());
    }

    /* Package-private accessors used by ItemSpec when it freezes a value. */

    Material material() {
        return material;
    }

    int amount() {
        return amount;
    }

    Text name() {
        return name;
    }

    List<Text> lore() {
        return lore;
    }

    String marker() {
        return marker;
    }

    Map<DataComponentType, Object> components() {
        return components;
    }

    Set<DataComponentType> flags() {
        return flags;
    }

    Map<DataComponentType, Object> rawComponents() {
        return rawComponents;
    }

    Set<DataComponentType> rawFlags() {
        return rawFlags;
    }

    ItemComponents buildTyped() {
        return typed.build();
    }

    /* Mutators mirroring the public builder; each one validates and records the last write. */

    void amount(int amount) {
        if (amount < 1 || amount > 99) {
            throw new IllegalArgumentException("amount must be between 1 and 99");
        }
        this.amount = amount;
    }

    void name(Text name) {
        this.name = Objects.requireNonNull(name, "name");
        typed.clearOperation(DataComponentTypes.CUSTOM_NAME);
    }

    void lore(Collection<Text> lore) {
        this.lore = new ArrayList<>(Objects.requireNonNull(lore, "lore"));
        typed.clearOperation(DataComponentTypes.LORE);
    }

    void addLore(Text... lines) {
        Objects.requireNonNull(lines, "lines");
        for (Text line : lines) {
            lore.add(Objects.requireNonNull(line, "line"));
        }
        typed.clearOperation(DataComponentTypes.LORE);
    }

    void glint(Boolean glint) {
        typed.glint(glint);
    }

    void enchant(Enchantment enchantment, int level) {
        typed.enchant(enchantment, level);
    }

    void enchantments(Map<Enchantment, Integer> enchantments) {
        typed.enchantments(enchantments);
    }

    void tooltipHidden(boolean hidden) {
        typed.tooltipHidden(hidden);
    }

    void hiddenComponents(Collection<DataComponentType> hiddenComponents) {
        typed.hiddenComponents(hiddenComponents);
    }

    void addHiddenComponent(DataComponentType component) {
        typed.addHiddenComponent(component);
    }

    void customModelData(Integer customModelData) {
        typed.customModelData(customModelData);
    }

    void customModelDataComponent(CustomModelData customModelData) {
        typed.customModelDataComponent(customModelData);
    }

    void marker(String marker) {
        ItemMarker.validate(marker);
        this.marker = marker;
    }

    <T> void component(DataComponentType.Valued<T> type, T value) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        if (!ItemComponents.isValuedComponent(type.key().asString())) {
            throw new IllegalArgumentException("unsupported item component: " + type.key());
        }
        if (type == DataComponentTypes.MAX_STACK_SIZE && value instanceof Integer amount) {
            if (amount < 1 || amount > 99) {
                throw new IllegalArgumentException("max stack size must be between 1 and 99");
            }
        }
        components.put(type, value);
        typed.clearOperation(type);
    }

    void flag(DataComponentType.NonValued type) {
        Objects.requireNonNull(type, "type");
        if (!ItemComponents.isFlagComponent(type.key().asString())) {
            throw new IllegalArgumentException("unsupported item flag: " + type.key());
        }
        flags.add(type);
        typed.clearOperation(type);
    }

    <T> void data(DataComponentType.Valued<T> type, T value) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        rawComponents.put(type, value);
        typed.clearOperation(type);
    }

    void data(DataComponentType.NonValued type) {
        Objects.requireNonNull(type, "type");
        rawFlags.add(type);
        typed.clearOperation(type);
    }

    void remove(DataComponentType type) {
        Objects.requireNonNull(type, "type");
        components.remove(type);
        flags.remove(type);
        rawComponents.remove(type);
        rawFlags.remove(type);
        clearTextual(type);
        typed.remove(type);
    }

    void reset(DataComponentType type) {
        Objects.requireNonNull(type, "type");
        components.remove(type);
        flags.remove(type);
        rawComponents.remove(type);
        rawFlags.remove(type);
        clearTextual(type);
        typed.reset(type);
    }

    private void clearTextual(DataComponentType type) {
        switch (type.key().asString()) {
            case "minecraft:custom_name" -> name = null;
            case "minecraft:lore" -> lore.clear();
            default -> {
                // Name and lore are not represented by this component key.
            }
        }
    }
}
