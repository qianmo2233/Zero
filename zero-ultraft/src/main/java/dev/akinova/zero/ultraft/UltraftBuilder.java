package dev.akinova.zero.ultraft;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import java.util.function.*;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Caller-confined builder. Each consumption method modifies the preceding ingredient. Callbacks run
 * synchronously on the station's owning thread and can be evaluated for previews, validation and
 * each individual craft. Use deterministic calculations without side effects.
 *
 * @since 0.11.0
 */
public final class UltraftBuilder extends Recipes.Builder<UltraftBuilder> {
    private final Map<Character, Cost> costs = new LinkedHashMap<>();
    private Predicate<CraftContext> condition = ctx -> true;
    private Predicate<Player> player;
    private Function<CraftContext, ItemStack> output = CraftContext::result;
    private BiFunction<Player, CraftContext, ItemStack> playerOutput;
    private MachineRules machine;
    private final Set<Material> types = EnumSet.noneOf(Material.class);
    private final Set<NamespacedKey> models = new HashSet<>();
    private final Set<String> instances = new HashSet<>();
    private boolean restricted;

    /**
     * Allow this native machine family, including plugin-defined models. Does not enable
     * automation.
     *
     * @since 0.12.0
     */
    public UltraftBuilder bindType(Material type) {
        if (restricted || !Machine.supports(type))
            throw new IllegalArgumentException("Invalid machine type for this binding");
        types.add(type);
        return this;
    }

    /**
     * Add an alternative plugin model selector without changing manual crafting.
     *
     * @since 0.12.0
     */
    public UltraftBuilder bindModel(NamespacedKey model) {
        if (restricted) throw new IllegalStateException("Instance-only recipe");
        models.add(Objects.requireNonNull(model));
        return this;
    }

    /**
     * Add a stable plugin identifier or the text of a device UUID.
     *
     * @since 0.12.0
     */
    public UltraftBuilder bindInstance(String id) {
        instances.add(Machine.checkId(id));
        return this;
    }

    /**
     * Add a known device UUID.
     *
     * @since 0.12.0
     */
    public UltraftBuilder bindInstance(UUID id) {
        return bindInstance(id.toString());
    }

    /**
     * Never match as a generic recipe, even before the first or after the last runtime binding.
     *
     * @since 0.12.0
     */
    public UltraftBuilder boundInstancesOnly() {
        if (!types.isEmpty() || !models.isEmpty())
            throw new IllegalStateException("Already bound to a type or model");
        restricted = true;
        return this;
    }

    /**
     * Explicitly deny automatic use even if the device type allows it.
     *
     * @since 0.12.0
     */
    public UltraftBuilder denyAutomation() {
        return automation(m -> m.require(ctx -> false));
    }

    UltraftBuilder(Recipes.Kind kind) {
        super(kind);
    }

    private UltraftBuilder cost(Cost cost) {
        if (costs.putIfAbsent(lastInput(), cost) != null)
            throw new IllegalStateException("Only one consumption strategy per ingredient");
        return this;
    }

    public UltraftBuilder consume(int count) {
        return cost(Cost.take(count));
    }

    public UltraftBuilder keep() {
        return cost(Cost.keep());
    }

    public UltraftBuilder damage(int points) {
        return cost(Cost.damage(points));
    }

    public UltraftBuilder returnItem(Material type) {
        return returnItem(new ItemStack(type));
    }

    public UltraftBuilder returnItem(ItemStack stack) {
        return cost(Cost.returning(stack));
    }

    /** Return the remaining stack in this slot, or null for an empty slot. */
    public UltraftBuilder consumeWith(Function<CraftContext, ItemStack> operation) {
        return cost(Cost.custom(operation));
    }

    public UltraftBuilder require(Predicate<CraftContext> test) {
        condition = condition.and(test);
        return this;
    }

    public UltraftBuilder requirePlayer(Predicate<Player> test) {
        player = player == null ? Objects.requireNonNull(test) : player.and(test);
        return this;
    }

    /** Transform the native result. Also provide the normal result for the recipe book. */
    public UltraftBuilder dynamicResult(Function<CraftContext, ItemStack> fn) {
        output = Objects.requireNonNull(fn);
        return this;
    }

    public UltraftBuilder playerResult(BiFunction<Player, CraftContext, ItemStack> fn) {
        playerOutput = Objects.requireNonNull(fn);
        return this;
    }

    /** Enable the machine branch, retaining common checks and skipping player-only callbacks. */
    public UltraftBuilder automation(Consumer<MachineRules> configure) {
        var branch = new MachineRules();
        configure.accept(branch);
        machine = branch;
        return this;
    }

    @Override
    protected Recipes.Rules rules() {
        return new Policy(
                Map.copyOf(costs),
                condition,
                player,
                output,
                playerOutput,
                machine == null ? null : machine.condition,
                machine == null ? null : machine.output,
                machine == null ? null : machine.fixed,
                new Targets(
                        Set.copyOf(types), Set.copyOf(models), Set.copyOf(instances), restricted),
                UUID.randomUUID());
    }
}
