package dev.akinova.zero.api.item;

import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.bukkit.enchantments.Enchantment;

/**
 * The immutable typed data-component values owned by an {@link ItemSpec}: glint, enchantments,
 * tooltip hiding, custom model data and the component removal sets. Package-private so the public
 * surface stays on {@link ItemSpec}.
 */
final class ItemComponents {

    private static final int MAX_ENCHANTMENT_LEVEL = 255;
    private static final Set<String> VALUED_KEYS =
            Set.of(
                    DataComponentTypes.MAX_STACK_SIZE.key().asString(),
                    DataComponentTypes.MAX_DAMAGE.key().asString(),
                    DataComponentTypes.DAMAGE.key().asString(),
                    DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE.key().asString(),
                    DataComponentTypes.ITEM_MODEL.key().asString(),
                    DataComponentTypes.TOOLTIP_STYLE.key().asString());
    private static final Set<String> FLAG_KEYS =
            Set.of(DataComponentTypes.UNBREAKABLE.key().asString());

    private final Boolean glint;
    private final Map<Enchantment, Integer> enchantments;
    private final boolean tooltipHidden;
    private final Set<DataComponentType> hiddenComponents;
    private final Integer customModelData;
    private final CustomModelData customModelDataComponent;
    private final Set<DataComponentType> removedComponents;
    private final Set<DataComponentType> resetComponents;

    private ItemComponents(Draft draft) {
        this.glint = draft.glint;
        this.enchantments = Collections.unmodifiableMap(new LinkedHashMap<>(draft.enchantments));
        this.tooltipHidden = draft.tooltipHidden;
        this.hiddenComponents = immutableSet(draft.hiddenComponents);
        this.customModelData = draft.customModelData;
        this.customModelDataComponent = draft.customModelDataComponent;
        this.removedComponents = immutableSet(draft.removedComponents);
        this.resetComponents = immutableSet(draft.resetComponents);
    }

    private static <T> Set<T> immutableSet(Collection<T> values) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(values));
    }

    static boolean isValuedComponent(String key) {
        return VALUED_KEYS.contains(key);
    }

    static boolean isFlagComponent(String key) {
        return FLAG_KEYS.contains(key);
    }

    static DataComponentType allowed(String key) {
        return switch (key) {
            case "minecraft:max_stack_size" -> DataComponentTypes.MAX_STACK_SIZE;
            case "minecraft:max_damage" -> DataComponentTypes.MAX_DAMAGE;
            case "minecraft:damage" -> DataComponentTypes.DAMAGE;
            case "minecraft:enchantment_glint_override" ->
                    DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE;
            case "minecraft:item_model" -> DataComponentTypes.ITEM_MODEL;
            case "minecraft:tooltip_style" -> DataComponentTypes.TOOLTIP_STYLE;
            case "minecraft:unbreakable" -> DataComponentTypes.UNBREAKABLE;
            default -> null;
        };
    }

    Optional<Boolean> glint() {
        return Optional.ofNullable(glint);
    }

    Map<Enchantment, Integer> enchantments() {
        return enchantments;
    }

    boolean tooltipHidden() {
        return tooltipHidden;
    }

    Set<DataComponentType> hiddenComponents() {
        return hiddenComponents;
    }

    OptionalInt customModelData() {
        return customModelData == null ? OptionalInt.empty() : OptionalInt.of(customModelData);
    }

    Optional<CustomModelData> customModelDataComponent() {
        return Optional.ofNullable(customModelDataComponent);
    }

    Set<DataComponentType> removedComponents() {
        return removedComponents;
    }

    Set<DataComponentType> resetComponents() {
        return resetComponents;
    }

    @Override
    public boolean equals(Object other) {
        return this == other
                || other instanceof ItemComponents components
                        && Objects.equals(glint, components.glint)
                        && enchantments.equals(components.enchantments)
                        && tooltipHidden == components.tooltipHidden
                        && hiddenComponents.equals(components.hiddenComponents)
                        && Objects.equals(customModelData, components.customModelData)
                        && Objects.equals(
                                customModelDataComponent, components.customModelDataComponent)
                        && removedComponents.equals(components.removedComponents)
                        && resetComponents.equals(components.resetComponents);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                glint,
                enchantments,
                tooltipHidden,
                hiddenComponents,
                customModelData,
                customModelDataComponent,
                removedComponents,
                resetComponents);
    }

    @Override
    public String toString() {
        return "glint="
                + glint
                + ", enchantments="
                + enchantments
                + ", tooltipHidden="
                + tooltipHidden
                + ", hiddenComponents="
                + hiddenComponents
                + ", customModelData="
                + customModelData
                + ", customModelDataComponent="
                + customModelDataComponent
                + ", removedComponents="
                + removedComponents
                + ", resetComponents="
                + resetComponents;
    }

    /** Mutable builder-side state; {@link #build()} freezes it into a value. */
    static final class Draft {

        private Boolean glint;
        private final Map<Enchantment, Integer> enchantments = new LinkedHashMap<>();
        private boolean tooltipHidden;
        private final Set<DataComponentType> hiddenComponents = new LinkedHashSet<>();
        private Integer customModelData;
        private CustomModelData customModelDataComponent;
        private final Set<DataComponentType> removedComponents = new LinkedHashSet<>();
        private final Set<DataComponentType> resetComponents = new LinkedHashSet<>();

        Draft() {}

        Draft(ItemComponents components) {
            this.glint = components.glint;
            this.enchantments.putAll(components.enchantments);
            this.tooltipHidden = components.tooltipHidden;
            this.hiddenComponents.addAll(components.hiddenComponents);
            this.customModelData = components.customModelData;
            this.customModelDataComponent = components.customModelDataComponent;
            this.removedComponents.addAll(components.removedComponents);
            this.resetComponents.addAll(components.resetComponents);
        }

        void glint(Boolean glint) {
            this.glint = glint;
            // Every setter is the last write for its component, including the clearing value: a
            // null glint means "let the material default apply", which overrides an earlier
            // remove/reset record (ADR-0023).
            clearOperation(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE);
        }

        void customModelData(Integer customModelData) {
            if (customModelData != null && customModelData < 0) {
                throw new IllegalArgumentException("custom model data must not be negative");
            }
            this.customModelData = customModelData;
            if (customModelData != null) {
                // Legacy and modern custom model data map to the same component; the last setter
                // wins, so a legacy value clears an earlier modern one.
                this.customModelDataComponent = null;
            }
            clearOperation(DataComponentTypes.CUSTOM_MODEL_DATA);
        }

        void customModelDataComponent(CustomModelData customModelData) {
            validateCustomModelData(customModelData);
            this.customModelDataComponent = customModelData;
            if (customModelData != null) {
                // Last write wins across the legacy/modern pair.
                this.customModelData = null;
            }
            clearOperation(DataComponentTypes.CUSTOM_MODEL_DATA);
        }

        void enchant(Enchantment enchantment, int level) {
            Objects.requireNonNull(enchantment, "enchantment");
            validateEnchantmentLevel(level);
            enchantments.put(enchantment, level);
            clearOperation(DataComponentTypes.ENCHANTMENTS);
        }

        void enchantments(Map<Enchantment, Integer> source) {
            Objects.requireNonNull(source, "enchantments");
            Map<Enchantment, Integer> validated = new LinkedHashMap<>();
            for (Map.Entry<Enchantment, Integer> entry : source.entrySet()) {
                Enchantment enchantment = Objects.requireNonNull(entry.getKey(), "enchantment");
                Integer level = Objects.requireNonNull(entry.getValue(), "level");
                validateEnchantmentLevel(level);
                validated.put(enchantment, level);
            }
            enchantments.clear();
            enchantments.putAll(validated);
            // An empty map is a last write too: it clears an earlier remove/reset record.
            clearOperation(DataComponentTypes.ENCHANTMENTS);
        }

        void tooltipHidden(boolean hidden) {
            this.tooltipHidden = hidden;
            clearOperation(DataComponentTypes.TOOLTIP_DISPLAY);
        }

        void hiddenComponents(Collection<DataComponentType> source) {
            Objects.requireNonNull(source, "components");
            Set<DataComponentType> validated = new LinkedHashSet<>();
            for (DataComponentType component : source) {
                validated.add(Objects.requireNonNull(component, "component"));
            }
            hiddenComponents.clear();
            hiddenComponents.addAll(validated);
            clearOperation(DataComponentTypes.TOOLTIP_DISPLAY);
        }

        void addHiddenComponent(DataComponentType component) {
            hiddenComponents.add(Objects.requireNonNull(component, "component"));
            clearOperation(DataComponentTypes.TOOLTIP_DISPLAY);
        }

        void remove(DataComponentType type) {
            clearTyped(type);
            resetComponents.remove(type);
            removedComponents.add(type);
        }

        void reset(DataComponentType type) {
            clearTyped(type);
            removedComponents.remove(type);
            resetComponents.add(type);
        }

        /** A later value assignment overrides a previous removal or reset of the same type. */
        void clearOperation(DataComponentType type) {
            removedComponents.remove(type);
            resetComponents.remove(type);
        }

        private void clearTyped(DataComponentType type) {
            switch (type.key().asString()) {
                case "minecraft:custom_model_data" -> {
                    customModelData = null;
                    customModelDataComponent = null;
                }
                case "minecraft:enchantments" -> enchantments.clear();
                case "minecraft:enchantment_glint_override" -> glint = null;
                case "minecraft:tooltip_display" -> {
                    tooltipHidden = false;
                    hiddenComponents.clear();
                }
                default -> {
                    // No typed field owns this component; ItemSpec clears name and lore.
                }
            }
        }

        private static void validateEnchantmentLevel(int level) {
            if (level < 1 || level > MAX_ENCHANTMENT_LEVEL) {
                throw new IllegalArgumentException(
                        "enchantment level must be between 1 and " + MAX_ENCHANTMENT_LEVEL);
            }
        }

        /**
         * Rejects non-finite floats: they cannot be written as JSON, so allowing them would make
         * the rendered stack carry an unreadable snapshot (AUD-ITEM-02).
         */
        private static void validateCustomModelData(CustomModelData customModelData) {
            if (customModelData == null) {
                return;
            }
            for (Float value : customModelData.floats()) {
                if (value == null || !Float.isFinite(value)) {
                    throw new IllegalArgumentException(
                            "custom model data floats must be finite: " + value);
                }
            }
        }

        ItemComponents build() {
            return new ItemComponents(this);
        }
    }
}
