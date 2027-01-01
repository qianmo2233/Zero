package dev.akinova.zero.api.item;

import dev.akinova.zero.api.item.spi.ItemRenderer;
import java.util.*;
import java.util.function.Predicate;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Native recipe factories for plugin authors. Builders are caller-confined. Specs are reusable
 * snapshots. Register through Zero.recipes() on the global thread or return a spec from a {@link
 * RegisterRecipe} method. Unlabelled ingredients use declaration order.
 *
 * @since 0.11.0
 */
public final class Recipes {
    private Recipes() {}

    /** Native station families. @since 0.11.0 */
    public enum Kind {
        SHAPED,
        SHAPELESS,
        FURNACE,
        BLASTING,
        SMOKING,
        CAMPFIRE,
        STONECUTTING,
        SMITHING_TRANSFORM,
        SMITHING_TRIM,
        TRANSMUTE,
        BREWING;

        public boolean cooking() {
            return this == FURNACE || this == BLASTING || this == SMOKING || this == CAMPFIRE;
        }
    }

    /**
     * Per-instance registration service. All operations require the global thread.
     *
     * @since 0.11.0
     */
    public interface Registry extends AutoCloseable {
        Registration register(String path, Spec spec);

        @Override
        void close();
    }

    /**
     * Global-thread handle. Closing twice is harmless. Replacements keep the same key.
     *
     * @since 0.11.0
     */
    public interface Registration extends AutoCloseable {
        NamespacedKey key();

        void replace(Spec spec);

        @Override
        void close();
    }

    /** Immutable extension data carried only by special recipes. @since 0.11.0 */
    public interface Rules {
        /** Resolve renderer-dependent state on the global thread. */
        default Rules bind(ItemRenderer renderer) {
            return this;
        }
    }

    /**
     * Read-only, globally prepared input matchers and result for the station event thread.
     *
     * @since 0.11.0
     */
    public static final class Active {
        private final Spec spec;
        private final Rules rules;
        private final Map<Character, Predicate<ItemStack>> matchers;
        private final ItemStack result;

        public Active(Spec spec, ItemRenderer renderer, ItemMarker marker, ItemStack output) {
            this.spec = spec;
            rules = spec.rules().orElseThrow().bind(renderer);
            Map<Character, Predicate<ItemStack>> compiled = new LinkedHashMap<>();
            spec.inputs().forEach((k, v) -> compiled.put(k, v.matcher(renderer, marker)));
            matchers = Collections.unmodifiableMap(compiled);
            result = output.clone();
        }

        public Spec spec() {
            return spec;
        }

        public Rules rules() {
            return rules;
        }

        public Map<Character, Predicate<ItemStack>> matchers() {
            return matchers;
        }

        public ItemStack result() {
            return result.clone();
        }
    }

    /**
     * Optional provider installed by the introducing plugin. The map is a live read-only view.
     * Installation and cleanup run on the global thread. @since 0.11.0
     */
    public interface Extension {
        boolean supports(Rules rules);

        AutoCloseable install(Plugin owner, Map<NamespacedKey, Active> recipes);
    }

    /**
     * Immutable choice with a display sample. Exact matches ignore stack size. A marked spec
     * matches the plugin marker and base material, including after renaming.
     *
     * @since 0.11.0
     */
    public static final class Ingredient {
        private final Material material;
        private final ItemSpec spec;
        private final ItemStack sample;
        private final Predicate<ItemStack> predicate;

        private Ingredient(
                Material type, ItemSpec spec, ItemStack sample, Predicate<ItemStack> predicate) {
            this.material = Objects.requireNonNull(type);
            if (type.isAir() || !type.isItem())
                throw new IllegalArgumentException("Expected an item material: " + type);
            this.spec = spec;
            this.sample = sample == null ? null : sample.clone();
            if (sample != null && sample.getAmount() <= 0)
                throw new IllegalArgumentException("Empty item");
            this.predicate = predicate;
        }

        public static Ingredient of(Material type) {
            return new Ingredient(type, null, null, null);
        }

        public static Ingredient of(ItemSpec item) {
            return new Ingredient(item.material(), item, null, null);
        }

        public static Ingredient exact(ItemStack item) {
            return new Ingredient(item.getType(), null, item, null);
        }

        /** For extensions. The predicate receives a copy and must be side-effect free. */
        public static Ingredient matching(ItemStack example, Predicate<ItemStack> test) {
            return new Ingredient(example.getType(), null, example, Objects.requireNonNull(test));
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof Ingredient other
                    && material == other.material
                    && Objects.equals(spec, other.spec)
                    && Objects.equals(sample, other.sample)
                    && predicate == other.predicate;
        }

        @Override
        public int hashCode() {
            return Objects.hash(material, spec, sample, predicate);
        }

        public Material material() {
            return material;
        }

        public boolean materialOnly() {
            return sample == null && spec == null;
        }

        public boolean conditional() {
            return predicate != null || spec != null && spec.marker().isPresent();
        }

        public ItemStack render(ItemRenderer renderer) {
            if (spec != null) return renderer.render(spec).clone();
            return sample == null ? new ItemStack(material) : sample.clone();
        }

        /** Compiles a matcher once, keeping rendering off region event paths. */
        public Predicate<ItemStack> matcher(ItemRenderer renderer, ItemMarker marker) {
            if (predicate != null)
                return stack -> {
                    // Paper may ask outside an event, e.g. while finding a native candidate.
                    try {
                        return predicate.test(stack.clone());
                    } catch (RuntimeException failure) {
                        return false;
                    }
                };
            if (materialOnly()) return stack -> stack.getType() == material;
            if (conditional())
                return stack ->
                        stack.getType() == material && marker.readFrom(stack).equals(spec.marker());
            ItemStack fixed = render(renderer);
            return fixed::isSimilar;
        }
    }

    /**
     * Validated recipe snapshot. Shaped keys are the specified symbols. Other keys follow input
     * order starting at A. Trims derive their output from the input equipment.
     *
     * @since 0.11.0
     */
    public static final class Spec {
        private final Kind kind;
        private final List<String> shape;
        private final Map<Character, Ingredient> inputs;
        private final Ingredient result;
        private final int ticks;
        private final float experience;
        private final NamespacedKey pattern;
        private final boolean copy;
        private final Rules rules;

        private Spec(Builder<?> builder) {
            kind = builder.kind;
            shape = List.copyOf(builder.shape);
            inputs = Collections.unmodifiableMap(new LinkedHashMap<>(builder.inputs));
            result = builder.output;
            ticks = builder.ticks;
            experience = builder.experience;
            pattern = builder.pattern;
            copy = builder.copy;
            rules = builder.rules();
            RecipeValidation.check(this);
        }

        /** Whether the native recipe can be retained while changing just its runtime rules. */
        public boolean sameNativeDefinition(Spec other) {
            return kind == other.kind
                    && shape.equals(other.shape)
                    && inputs.equals(other.inputs)
                    && Objects.equals(result, other.result)
                    && ticks == other.ticks
                    && experience == other.experience
                    && Objects.equals(pattern, other.pattern)
                    && copy == other.copy;
        }

        public Kind kind() {
            return kind;
        }

        public List<String> shape() {
            return shape;
        }

        public Map<Character, Ingredient> inputs() {
            return inputs;
        }

        public Optional<Ingredient> result() {
            return Optional.ofNullable(result);
        }

        public int ticks() {
            return ticks;
        }

        public float experience() {
            return experience;
        }

        public Optional<NamespacedKey> pattern() {
            return Optional.ofNullable(pattern);
        }

        public boolean copyComponents() {
            return copy;
        }

        public Optional<Rules> rules() {
            return Optional.ofNullable(rules);
        }
    }

    /**
     * Fluent recipe declaration. Use symbols for shaped recipes. For other types declare inputs in
     * order: template, equipment, addition for smithing; main, addition for transmutation; bottle,
     * reagent for brewing.
     *
     * @param <B> concrete fluent builder
     * @since 0.11.0
     */
    public static class Builder<B extends Builder<B>> {
        private final Kind kind;
        private List<String> shape = List.of();
        private final Map<Character, Ingredient> inputs = new LinkedHashMap<>();
        private Ingredient output;
        private int ticks;
        private float experience;
        private NamespacedKey pattern;
        private boolean copy = true;
        private Character last;

        protected Builder(Kind kind) {
            this.kind = Objects.requireNonNull(kind);
            ticks =
                    switch (kind) {
                        case CAMPFIRE -> 600;
                        case FURNACE -> 200;
                        case BLASTING, SMOKING -> 100;
                        default -> 0;
                    };
        }

        @SuppressWarnings("unchecked")
        private B self() {
            return (B) this;
        }

        protected final char lastInput() {
            if (last == null) throw new IllegalStateException("Declare an ingredient first");
            return last;
        }

        protected Rules rules() {
            return null;
        }

        public B shape(String... rows) {
            if (kind != Kind.SHAPED)
                throw new IllegalStateException("Only shaped recipes have rows");
            shape = List.of(rows);
            return self();
        }

        public B ingredient(char key, Material type) {
            return ingredient(key, Ingredient.of(type));
        }

        public B ingredient(char key, ItemSpec spec) {
            return ingredient(key, Ingredient.of(spec));
        }

        public B ingredient(char key, ItemStack exact) {
            return ingredient(key, Ingredient.exact(exact));
        }

        public B ingredient(char key, Ingredient choice) {
            if (kind != Kind.SHAPED || key == 0 || Character.isWhitespace(key))
                throw new IllegalArgumentException("Expected a non-space shaped symbol");
            return add(key, choice);
        }

        public B ingredient(Material type) {
            return ingredient(Ingredient.of(type));
        }

        public B ingredient(ItemSpec spec) {
            return ingredient(Ingredient.of(spec));
        }

        public B ingredient(ItemStack exact) {
            return ingredient(Ingredient.exact(exact));
        }

        public B ingredient(Ingredient choice) {
            if (kind == Kind.SHAPED)
                throw new IllegalStateException("Shaped ingredients require a symbol");
            return add((char) ('A' + inputs.size()), choice);
        }

        private B add(char key, Ingredient choice) {
            if (inputs.putIfAbsent(key, Objects.requireNonNull(choice)) != null)
                throw new IllegalArgumentException("Duplicate ingredient: " + key);
            last = key;
            return self();
        }

        public B result(Material type) {
            output = Ingredient.of(type);
            return self();
        }

        public B result(ItemSpec spec) {
            output = Ingredient.of(spec);
            return self();
        }

        public B result(ItemStack item) {
            output = Ingredient.exact(item);
            return self();
        }

        public B cookingTime(int value) {
            if (!kind.cooking() || value <= 0)
                throw new IllegalArgumentException(
                        "Cooking time must be positive on a cooking recipe");
            ticks = value;
            return self();
        }

        public B experience(float value) {
            if (!kind.cooking() || !Float.isFinite(value) || value < 0)
                throw new IllegalArgumentException("Invalid cooking experience");
            experience = value;
            return self();
        }

        public B pattern(NamespacedKey key) {
            if (kind != Kind.SMITHING_TRIM)
                throw new IllegalStateException("Only trims have patterns");
            pattern = Objects.requireNonNull(key);
            return self();
        }

        public B copyComponents(boolean value) {
            if (kind != Kind.SMITHING_TRANSFORM && kind != Kind.SMITHING_TRIM)
                throw new IllegalStateException("Expected smithing");
            copy = value;
            return self();
        }

        public final Spec build() {
            return new Spec(this);
        }
    }

    public static Builder<?> shaped() {
        return new Builder<>(Kind.SHAPED);
    }

    public static Builder<?> shapeless() {
        return new Builder<>(Kind.SHAPELESS);
    }

    public static Builder<?> furnace() {
        return new Builder<>(Kind.FURNACE);
    }

    public static Builder<?> blasting() {
        return new Builder<>(Kind.BLASTING);
    }

    public static Builder<?> smoking() {
        return new Builder<>(Kind.SMOKING);
    }

    public static Builder<?> campfire() {
        return new Builder<>(Kind.CAMPFIRE);
    }

    public static Builder<?> stonecutting() {
        return new Builder<>(Kind.STONECUTTING);
    }

    public static Builder<?> smithingTransform() {
        return new Builder<>(Kind.SMITHING_TRANSFORM);
    }

    public static Builder<?> smithingTrim() {
        return new Builder<>(Kind.SMITHING_TRIM);
    }

    public static Builder<?> transmute() {
        return new Builder<>(Kind.TRANSMUTE);
    }

    public static Builder<?> brewing() {
        return new Builder<>(Kind.BREWING);
    }
}
