package dev.akinova.zero.api.item;

import dev.akinova.zero.kernel.text.Text;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;

/**
 * An immutable description of a rich item. Render it with {@link Items#render(ItemSpec)}; the
 * resulting stack carries a marker and a JSON snapshot so it can be rebuilt after a restart. Use
 * {@link #toBuilder()} to derive a modified spec without rebuilding every field.
 *
 * <p>Typed data-component fields are snapshot-safe, the controlled allowlist covers the remaining
 * portable components, and the raw escape hatch stays runtime-only.
 *
 * <p>Precedence is typed fields, controlled components, raw components, then {@link
 * Builder#remove(DataComponentType)} and {@link Builder#reset(DataComponentType)}; a later stage
 * wins on a conflict. The typed getters report the value the corresponding typed setter stored;
 * {@link #glow()} and {@link #glint()} are the exception and report the effective glint override
 * after the controlled/raw stages, because a later stage overrides the typed field when the stack
 * is rendered.
 *
 * <p>Raw components are applied to the rendered stack but are deliberately absent from the JSON
 * snapshot, so {@link Items#read(ItemStack)} returns a spec that only carries the snapshotted
 * intent. Two specs are equal when every field is equal under {@link Object#equals(Object)};
 * therefore a raw component value must be an immutable value object with value equality (as Paper's
 * data component values are), otherwise equality and menu caches built on it will misbehave.
 *
 * <p>Thread affinity: {@link dev.akinova.zero.kernel.runtime.spi.Affinity#CALLER}.
 *
 * @since 0.1.0
 */
public final class ItemSpec {

    private final ItemSpecValues values;

    private ItemSpec(ItemSpecValues values) {
        this.values = values;
    }

    public static Builder builder(Material material) {
        return new Builder(new ItemSpecDraft(material));
    }

    /**
     * Copies this specification into a new builder. The returned builder is independent; changing
     * it never mutates this value.
     *
     * @return a builder initialized with every field of this spec
     * @since 0.3.0
     */
    public Builder toBuilder() {
        return new Builder(new ItemSpecDraft(this));
    }

    /** The base material. */
    public Material material() {
        return values.material();
    }

    /** The stack amount, from 1 to 99. */
    public int amount() {
        return values.amount();
    }

    /** The display name template, or an empty optional when the material name is kept. */
    public Optional<Text> name() {
        return Optional.ofNullable(values.name());
    }

    /** The lore lines in display order. */
    public List<Text> lore() {
        return values.lore();
    }

    /**
     * The effective enchantment-glint override that {@link Items#render(ItemSpec)} applies: the
     * typed {@link #glint()} value, overridden by a controlled or raw {@code
     * minecraft:enchantment_glint_override} component, and cleared when the component is removed or
     * reset. {@code true} means the rendered stack is forced to glint, {@code false} means it is
     * forced not to, and a missing override means the material's enchantment rules decide.
     *
     * <p>Raw components are not part of the snapshot, so a spec read back with {@link
     * Items#read(ItemStack)} only reflects the snapshotted typed/controlled intent; it cannot know
     * about a raw override that was present on the rendered stack. This method intentionally does
     * not look at the stack, only at this value.
     *
     * @return {@code true} when the effective override forces a glint
     * @since 0.1.0
     */
    public boolean glow() {
        return glint().orElse(false);
    }

    /**
     * The effective glint override after the typed, controlled and raw stages, or an empty optional
     * when no stage sets one (or a later remove/reset clears it).
     *
     * @return the effective glint override state
     * @since 0.10.0
     */
    public Optional<Boolean> glint() {
        ItemComponents typed = values.typed();
        Optional<Boolean> effective = typed.glint();
        Object controlled = values.components().get(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE);
        if (controlled instanceof Boolean value) {
            effective = Optional.of(value);
        }
        Object raw = values.rawComponents().get(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE);
        if (raw instanceof Boolean value) {
            effective = Optional.of(value);
        }
        if (typed.removedComponents().contains(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)
                || typed.resetComponents()
                        .contains(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)) {
            return Optional.empty();
        }
        return effective;
    }

    /**
     * The enchantments applied as the {@code minecraft:enchantments} component, in insertion order.
     * An empty map means the specification does not set the component.
     *
     * @return an immutable enchantment map
     * @since 0.10.0
     */
    public Map<Enchantment, Integer> enchantments() {
        return values.typed().enchantments();
    }

    /**
     * Whether the whole item tooltip is hidden.
     *
     * @return {@code true} when the tooltip is hidden
     * @since 0.10.0
     */
    public boolean tooltipHidden() {
        return values.typed().tooltipHidden();
    }

    /**
     * The components whose tooltip lines are hidden.
     *
     * @return an immutable component set
     * @since 0.10.0
     */
    public Set<DataComponentType> hiddenComponents() {
        return values.typed().hiddenComponents();
    }

    /**
     * The legacy custom model data value, or an empty optional when none is set. Legacy and modern
     * custom model data map to the same component and are mutually exclusive: setting one clears
     * the other, so at most one of {@link #customModelData()} and {@link
     * #customModelDataComponent()} is present.
     */
    public OptionalInt customModelData() {
        return values.typed().customModelData();
    }

    /**
     * The modern custom model data component, or an empty optional when none is set. See {@link
     * #customModelData()} for the exclusivity rule.
     *
     * @return the modern component value
     * @since 0.10.0
     */
    public Optional<CustomModelData> customModelDataComponent() {
        return values.typed().customModelDataComponent();
    }

    /** The marker value written to the persistent data container, when set. */
    public Optional<String> marker() {
        return Optional.ofNullable(values.marker());
    }

    /** The controlled data components applied when the stack is rendered. */
    public Map<DataComponentType, Object> components() {
        return values.components();
    }

    /** The controlled non-valued data components (flags) applied when the stack is rendered. */
    public Set<DataComponentType> flags() {
        return values.flags();
    }

    /**
     * The valued data components added through {@link Builder#data(DataComponentType.Valued,
     * Object)}. They are applied to the rendered stack but are deliberately absent from the JSON
     * snapshot, so {@link Items#read(ItemStack)} cannot recover them.
     *
     * @return the raw valued components, keyed by component type
     * @since 0.4.0
     */
    public Map<DataComponentType, Object> rawComponents() {
        return values.rawComponents();
    }

    /**
     * The non-valued data components added through {@link
     * Builder#data(DataComponentType.NonValued)}. Like {@link #rawComponents()} they are applied
     * but not snapshotted.
     *
     * @return the raw non-valued components
     * @since 0.4.0
     */
    public Set<DataComponentType> rawFlags() {
        return values.rawFlags();
    }

    /**
     * The components removed with {@code ItemStack#unsetData} after the other components are
     * applied.
     *
     * @return an immutable component set
     * @since 0.10.0
     */
    public Set<DataComponentType> removedComponents() {
        return values.typed().removedComponents();
    }

    /**
     * The components restored to their material prototype with {@code ItemStack#resetData} after
     * the other components are applied.
     *
     * @return an immutable component set
     * @since 0.10.0
     */
    public Set<DataComponentType> resetComponents() {
        return values.typed().resetComponents();
    }

    /** Resolves one of the controlled component keys, or returns {@code null}. */
    public static DataComponentType allowedComponent(String key) {
        return ItemComponents.allowed(key);
    }

    /** Compares every attribute by value, including text templates and component values. */
    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof ItemSpec spec && values.equals(spec.values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    @Override
    public String toString() {
        return values.toString();
    }

    /** The typed glint field as assigned, without the effective-override stages. */
    Optional<Boolean> typedGlint() {
        return values.typed().glint();
    }

    /** The frozen typed component values, used to copy a spec into a new draft. */
    ItemComponents typedComponents() {
        return values.typed();
    }

    /**
     * Builds a validated spec; all text values are rendered when the stack is created.
     *
     * @since 0.1.0
     */
    public static final class Builder {

        private final ItemSpecDraft draft;

        private Builder(ItemSpecDraft draft) {
            this.draft = draft;
        }

        /**
         * Sets the stack amount.
         *
         * @param amount the amount, from 1 to 99
         * @return this builder
         * @throws IllegalArgumentException when the amount is outside 1..99
         */
        public Builder amount(int amount) {
            draft.amount(amount);
            return this;
        }

        public Builder name(Text name) {
            draft.name(name);
            return this;
        }

        public Builder lore(Collection<Text> lore) {
            draft.lore(lore);
            return this;
        }

        public Builder lore(Text... lore) {
            return lore(List.of(lore));
        }

        /**
         * Appends lore lines to the existing list instead of replacing it.
         *
         * @param lines the lines to append
         * @return this builder
         * @since 0.4.0
         */
        public Builder addLore(Text... lines) {
            draft.addLore(lines);
            return this;
        }

        /**
         * Makes the rendered stack glint without adding an enchantment. Equivalent to {@link
         * #glint(Boolean)} with {@code true}.
         *
         * @return this builder
         */
        public Builder glow() {
            return glint(true);
        }

        /**
         * Sets or clears the glint override. A present {@code false} explicitly disables the glint
         * of an item whose prototype glints.
         *
         * @param glint {@code true}, {@code false} or {@code null} to clear the override
         * @return this builder
         * @since 0.10.0
         */
        public Builder glint(Boolean glint) {
            draft.glint(glint);
            return this;
        }

        /**
         * Adds or replaces one enchantment.
         *
         * @param enchantment the enchantment
         * @param level the level, from 1 to 255
         * @return this builder
         * @throws IllegalArgumentException when the level is outside 1..255
         * @since 0.10.0
         */
        public Builder enchant(Enchantment enchantment, int level) {
            draft.enchant(enchantment, level);
            return this;
        }

        /**
         * Replaces the enchantment map. An empty map clears the typed enchantments and any earlier
         * {@code remove}/{@code reset} record for the component; use {@link
         * #remove(DataComponentType)} with {@link DataComponentTypes#ENCHANTMENTS} to suppress
         * prototype enchantments.
         *
         * @param enchantments the enchantments to apply
         * @return this builder
         * @throws IllegalArgumentException when a level is outside 1..255
         * @since 0.10.0
         */
        public Builder enchantments(Map<Enchantment, Integer> enchantments) {
            draft.enchantments(enchantments);
            return this;
        }

        /**
         * Hides the whole tooltip.
         *
         * @param hidden whether the tooltip is hidden
         * @return this builder
         * @since 0.10.0
         */
        public Builder tooltipHidden(boolean hidden) {
            draft.tooltipHidden(hidden);
            return this;
        }

        /**
         * Replaces the components whose tooltip lines are hidden. Any component type is accepted.
         *
         * @param components the components to hide
         * @return this builder
         * @since 0.10.0
         */
        public Builder hiddenComponents(Collection<DataComponentType> components) {
            draft.hiddenComponents(components);
            return this;
        }

        /**
         * Hides one more component in the tooltip.
         *
         * @param component the component to hide
         * @return this builder
         * @since 0.10.0
         */
        public Builder addHiddenComponent(DataComponentType component) {
            draft.addHiddenComponent(component);
            return this;
        }

        /**
         * Sets the legacy custom model data value, or clears it with {@code null}. Legacy and
         * modern custom model data map to the same component: setting a non-null value clears an
         * earlier {@link #customModelDataComponent(CustomModelData)} value, so the last setter
         * wins.
         *
         * @param customModelData the legacy value, or {@code null} to clear it
         * @return this builder
         * @throws IllegalArgumentException when the value is negative
         */
        public Builder customModelData(Integer customModelData) {
            draft.customModelData(customModelData);
            return this;
        }

        /**
         * Sets the modern custom model data component, or clears it with {@code null}. A non-null
         * value clears an earlier legacy {@link #customModelData(Integer)} value, so the last
         * setter wins.
         *
         * @param customModelData the component value, or {@code null} to clear
         * @return this builder
         * @throws IllegalArgumentException when a float value is not finite
         * @since 0.10.0
         */
        public Builder customModelDataComponent(CustomModelData customModelData) {
            draft.customModelDataComponent(customModelData);
            return this;
        }

        public Builder marker(String marker) {
            draft.marker(marker);
            return this;
        }

        /** Applies a controlled valued data component. */
        public <T> Builder component(DataComponentType.Valued<T> type, T value) {
            draft.component(type, value);
            return this;
        }

        /** Applies a controlled non-valued data component. */
        public Builder flag(DataComponentType.NonValued type) {
            draft.flag(type);
            return this;
        }

        /**
         * Applies any valued data component, including one outside the controlled allowlist. The
         * component is applied to the rendered stack after the controlled components, so it wins on
         * a conflict, and it is <strong>not</strong> written to the JSON snapshot: {@link
         * Items#read(ItemStack)} returns a spec without it.
         *
         * @param type the component type
         * @param value the component value, of the type the component expects
         * @param <T> the component value type
         * @return this builder
         * @since 0.4.0
         */
        public <T> Builder data(DataComponentType.Valued<T> type, T value) {
            draft.data(type, value);
            return this;
        }

        /**
         * Applies any non-valued data component outside the controlled allowlist. It is applied but
         * not snapshotted, like {@link #data(DataComponentType.Valued, Object)}.
         *
         * @param type the component type
         * @return this builder
         * @since 0.4.0
         */
        public Builder data(DataComponentType.NonValued type) {
            draft.data(type);
            return this;
        }

        /**
         * Removes a component after rendering with {@code ItemStack#unsetData}. The same component
         * key is cleared from the typed fields, the controlled table and the raw table; a later
         * setter for that component wins again.
         *
         * @param type the component to remove
         * @return this builder
         * @since 0.10.0
         */
        public Builder remove(DataComponentType type) {
            draft.remove(type);
            return this;
        }

        /**
         * Restores a component to the item prototype after rendering with {@code
         * ItemStack#resetData}. Unlike {@link #remove(DataComponentType)} this keeps the value the
         * material provides by default.
         *
         * @param type the component to reset
         * @return this builder
         * @since 0.10.0
         */
        public Builder reset(DataComponentType type) {
            draft.reset(type);
            return this;
        }

        public ItemSpec build() {
            return new ItemSpec(new ItemSpecValues(draft));
        }
    }
}
