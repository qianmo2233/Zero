package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Pdc;
import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/**
 * Optional rule provider for plugin authors. Pass {@code Ultraft.extension()} to the Zero builder
 * before enable. Station listeners are attached only for advanced recipes, and disposed by Zero.
 * Use factories on the caller thread, register on the global thread.
 *
 * @since 0.11.0
 */
public final class Ultraft implements Recipes.Extension {
    private final Map<NamespacedKey, Boolean> modelDefaults = new HashMap<>();
    private final EnumMap<Material, Boolean> defaults = new EnumMap<>(Material.class);
    private BiFunction<Location, Pdc.View, NamespacedKey> model = (where, data) -> null;
    private BiFunction<Location, Pdc.View, String> identifier = (where, data) -> null;
    private volatile MachineStore store;

    private Ultraft() {}

    /** Original stateless entry point. Automation is opt-in on every device. */
    public static Recipes.Extension extension() {
        return new Recipes.Extension() {
            public boolean supports(Recipes.Rules rules) {
                return rules instanceof Policy;
            }

            public AutoCloseable install(Plugin owner, Map<NamespacedKey, Recipes.Active> recipes) {
                return new Ultraft().install(owner, recipes);
            }
        };
    }

    /**
     * Create one configurable extension per plugin. Keep this instance for runtime bindings.
     * Configure before passing it to the Zero builder. Block operations require the owning region
     * and become available when the first Ultraft recipe is registered.
     *
     * @since 0.12.0
     */
    public static Ultraft machines() {
        return new Ultraft();
    }

    private void configuring() {
        if (store != null) throw new IllegalStateException("Extension already installed");
    }

    /**
     * Set a default for this native device type. Player-specific recipes still require explicit
     * automation.
     *
     * @since 0.12.0
     */
    public Ultraft automationDefault(Material type, boolean allowed) {
        configuring();
        if (!Machine.supports(type))
            throw new IllegalArgumentException("Not an automation device: " + type);
        defaults.put(type, allowed);
        return this;
    }

    /**
     * Override the native device default for one model. This does not create any bindings.
     *
     * @since 0.12.0
     */
    public Ultraft automationDefault(NamespacedKey modelKey, boolean allowed) {
        configuring();
        modelDefaults.put(Objects.requireNonNull(modelKey), allowed);
        return this;
    }

    /**
     * Resolve a plugin model on the device region. Return null for a plain device.
     *
     * @since 0.12.0
     */
    public Ultraft modelResolver(BiFunction<Location, Pdc.View, NamespacedKey> resolver) {
        configuring();
        model = Objects.requireNonNull(resolver);
        return this;
    }

    /**
     * Resolve a stable, unique business id, or return null to use the persisted UUID.
     *
     * @since 0.12.0
     */
    public Ultraft idResolver(BiFunction<Location, Pdc.View, String> resolver) {
        configuring();
        identifier = Objects.requireNonNull(resolver);
        return this;
    }

    @Override
    public boolean supports(Recipes.Rules rules) {
        return rules instanceof Policy;
    }

    @Override
    public AutoCloseable install(Plugin owner, Map<NamespacedKey, Recipes.Active> recipes) {
        configuring();
        MachineStore machines = new MachineStore(owner, defaults, modelDefaults, model, identifier);
        Stations stations = new Stations(owner, recipes, machines);
        store = machines;
        return () -> {
            if (store == machines) store = null;
            stations.close();
        };
    }

    private MachineStore installed() {
        var current = store;
        if (current == null)
            throw new IllegalStateException("Register an Ultraft recipe before accessing devices");
        return current;
    }

    /**
     * Resolve or initialize the instance ID on the block's owning region.
     *
     * @since 0.12.0
     */
    public String machineId(Location location) {
        return installed().read(location.getBlock()).id();
    }

    /**
     * Immutable snapshot of runtime associations, including temporarily unregistered keys.
     *
     * @since 0.12.0
     */
    public Set<NamespacedKey> bindings(Location location) {
        return installed().read(location.getBlock()).bindings();
    }

    /**
     * * Persist an instance association without granting automation. Returns false if already
     * bound.
     *
     * @since 0.12.0
     */
    public boolean bind(Location location, NamespacedKey recipe) {
        return installed().change(location.getBlock(), null, recipe, true);
    }

    /**
     * As bind, but reject a delayed operation if the device has been replaced.
     *
     * @since 0.12.0
     */
    public boolean bind(Location location, String expectedId, NamespacedKey recipe) {
        return installed().change(location.getBlock(), Machine.checkId(expectedId), recipe, true);
    }

    /**
     * * Forget a runtime association, including for an inactive key. Declaration rules remain
     * intact.
     *
     * @since 0.12.0
     */
    public boolean unbind(Location location, NamespacedKey recipe) {
        return installed().change(location.getBlock(), null, recipe, false);
    }

    /**
     * Remove a runtime association only from the indicated instance.
     *
     * @since 0.12.0
     */
    public boolean unbind(Location location, String expectedId, NamespacedKey recipe) {
        return installed().change(location.getBlock(), Machine.checkId(expectedId), recipe, false);
    }

    /** Read-only matching with a recipe-book example. */
    public static Recipes.Ingredient matching(ItemStack example, Predicate<ItemStack> predicate) {
        return Recipes.Ingredient.matching(example, predicate);
    }

    public static UltraftBuilder shaped() {
        return new UltraftBuilder(Recipes.Kind.SHAPED);
    }

    public static UltraftBuilder shapeless() {
        return new UltraftBuilder(Recipes.Kind.SHAPELESS);
    }

    public static UltraftBuilder furnace() {
        return new UltraftBuilder(Recipes.Kind.FURNACE);
    }

    public static UltraftBuilder blasting() {
        return new UltraftBuilder(Recipes.Kind.BLASTING);
    }

    public static UltraftBuilder smoking() {
        return new UltraftBuilder(Recipes.Kind.SMOKING);
    }

    public static UltraftBuilder campfire() {
        return new UltraftBuilder(Recipes.Kind.CAMPFIRE);
    }

    public static UltraftBuilder stonecutting() {
        return new UltraftBuilder(Recipes.Kind.STONECUTTING);
    }

    public static UltraftBuilder smithingTransform() {
        return new UltraftBuilder(Recipes.Kind.SMITHING_TRANSFORM);
    }

    public static UltraftBuilder smithingTrim() {
        return new UltraftBuilder(Recipes.Kind.SMITHING_TRIM);
    }

    public static UltraftBuilder transmute() {
        return new UltraftBuilder(Recipes.Kind.TRANSMUTE);
    }

    public static UltraftBuilder brewing() {
        return new UltraftBuilder(Recipes.Kind.BREWING);
    }
}
