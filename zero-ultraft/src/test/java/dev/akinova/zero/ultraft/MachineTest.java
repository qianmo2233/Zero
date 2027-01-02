package dev.akinova.zero.ultraft;

import static dev.akinova.zero.ultraft.UltraftTest.*;
import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Material.*;

import dev.akinova.zero.api.item.Recipes;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.inventory.ItemStackMock;

class MachineTest {
    ServerMock server;
    Plugin plugin;
    Block block;
    NamespacedKey key, model;
    final Map<NamespacedKey, Recipes.Active> live = new LinkedHashMap<>();
    ItemStack[] grid;

    @BeforeEach
    void setup() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin();
        key = new NamespacedKey(plugin, "base");
        model = new NamespacedKey(plugin, "press");
        block = server.addSimpleWorld("test").getBlockAt(0, 64, 0);
        block.getChunk().load();
        block.setType(CRAFTER);
        grid = new ItemStack[9];
        grid[0] = stack(FLINT);
    }

    @AfterEach
    void stop() {
        MockBukkit.unmock();
    }

    Machine machine(boolean enabled, NamespacedKey... bindings) {
        return new Machine(CRAFTER, model, "unit", block.getLocation(), Set.of(bindings), enabled);
    }

    UltraftBuilder recipe(Material product) {
        return Ultraft.shapeless().ingredient(FLINT).consume(1).result(product);
    }

    Selection select(Machine device) {
        return Selection.choose(live, device, key, grid, null);
    }

    @Test
    void declaredAndRuntimeSelectorsAreIndependentOfAuthorization() {
        live.put(key, active(recipe(DIAMOND).bindModel(model).build()));
        assertThat(select(machine(false)).compute(grid, stack(DIAMOND))).isNull();
        assertThat(select(machine(true)).compute(grid, stack(DIAMOND)).output())
                .isEqualTo(stack(DIAMOND));
        live.put(key, active(recipe(DIAMOND).boundInstancesOnly().build()));
        assertThat(select(machine(true))).isSameAs(Selection.OTHER_DEVICE);
        assertThat(select(machine(true, key)).allowed(grid)).isTrue();
        assertThat(select(machine(false, key)).allowed(grid)).isFalse();
        var viewer = server.addPlayer();
        assertThat(Craft.compute(live.get(key), viewer.getWorld(), viewer, grid, stack(DIAMOND)))
                .isNotNull();
        live.put(key, active(recipe(COAL).denyAutomation().build()));
        assertThat(select(machine(true)).allowed(grid)).isFalse();
    }

    @Test
    void defaultsNeverRunOrImplicitlyBypassPlayerRules() {
        AtomicInteger playerCalls = new AtomicInteger();
        for (var b :
                List.of(
                        recipe(DIAMOND)
                                .requirePlayer(
                                        p -> {
                                            playerCalls.incrementAndGet();
                                            return true;
                                        }),
                        recipe(DIAMOND)
                                .playerResult(
                                        (p, c) -> {
                                            playerCalls.incrementAndGet();
                                            return stack(GOLD_INGOT);
                                        }))) {
            live.put(key, active(b.build()));
            assertThat(select(machine(true)).compute(grid, stack(DIAMOND))).isNull();
            live.put(key, active(b.automation(m -> m.result(EMERALD)).build()));
            assertThat(select(machine(false)).compute(grid, stack(DIAMOND)).output())
                    .isEqualTo(stack(EMERALD));
        }
        assertThat(playerCalls).hasValue(0);
    }

    @Test
    void machineContextReachesCostsAndCannotLeakMutations() {
        var device = machine(false);
        var recipe =
                Ultraft.shapeless()
                        .ingredient(FLINT)
                        .consumeWith(
                                c -> {
                                    assertThat(c.automated()).isTrue();
                                    assertThat(c.slot()).isZero();
                                    assertThat(c.machineType()).isEqualTo(CRAFTER);
                                    assertThat(c.machineModel()).contains(model);
                                    assertThat(c.machineLocation()).isEqualTo(block.getLocation());
                                    assertThat(c.recipeKey()).isEqualTo(key);
                                    assertThat(c.player()).isEmpty();
                                    return null;
                                })
                        .result(IRON_INGOT)
                        .automation(
                                m ->
                                        m.require(
                                                c -> {
                                                    c.machineLocation().add(5, 6, 7);
                                                    return c.machine().equals("unit");
                                                }));
        live.put(key, active(recipe.build()));
        assertThat(select(device).compute(grid, stack(IRON_INGOT)).remaining()[0]).isNull();
        assertThat(device.location()).isEqualTo(block.getLocation());
        assertThat(grid[0]).isEqualTo(stack(FLINT));
        live.put(key, active(recipe.require(c -> false).build()));
        assertThat(select(device).allowed(grid)).isFalse();
    }

    @Test
    void chooseMostSpecificBeforeTestingPermissionInAnyOrder() {
        var family = new NamespacedKey(plugin, "family");
        var version = new NamespacedKey(plugin, "model");
        var single = new NamespacedKey(plugin, "specific");
        var tie = new NamespacedKey(plugin, "duplicate");
        live.put(key, active(recipe(COAL).build()));
        assertThat(select(machine(true)).rank()).isZero();
        live.put(family, active(recipe(IRON_INGOT).bindType(CRAFTER).build()));
        assertThat(select(machine(true)).rank()).isOne();
        live.put(version, active(recipe(EMERALD).bindModel(model).build()));
        assertThat(select(machine(true)).rank()).isEqualTo(2);
        live.put(tie, active(recipe(COAL).bindModel(model).build()));
        assertThat(select(machine(true))).isSameAs(Selection.DENY);
        live.put(
                single,
                active(
                        recipe(GOLD_INGOT)
                                .bindInstance("unit")
                                .bindModel(model)
                                .denyAutomation()
                                .build()));
        for (var map : List.of(live, new LinkedHashMap<>(live).reversed())) {
            var result = Selection.choose(map, machine(true, single), key, grid, null);
            assertThat(result.rank()).isEqualTo(3);
            assertThat(result.key()).isEqualTo(single);
            assertThat(result.compute(grid, result.active().result())).isNull();
        }
        assertThat(select(machine(true, version))).isSameAs(Selection.DENY);
        assertThat(
                        Selection.choose(
                                        live,
                                        machine(true),
                                        NamespacedKey.minecraft("original"),
                                        grid,
                                        null)
                                .key())
                .isEqualTo(single);
        live.keySet().retainAll(Set.of(key));
        assertThat(
                        Selection.choose(
                                live,
                                machine(true),
                                NamespacedKey.minecraft("original"),
                                grid,
                                null))
                .isSameAs(Selection.PASS);
    }

    @Test
    void registryFollowsTileAcrossExtensionLifetimes() throws Exception {
        var api =
                Ultraft.machines().automationDefault(CRAFTER, true).modelResolver((l, d) -> model);
        var target = UUID.randomUUID();
        live.put(key, active(recipe(COAL).bindInstance(target).build()));
        assertThatIllegalStateException().isThrownBy(() -> api.machineId(block.getLocation()));
        String original;
        try (var attached = api.install(plugin, live)) {
            original = api.machineId(block.getLocation());
            assertThat(UUID.fromString(original).toString()).isEqualTo(original);
            assertThat(api.bind(block.getLocation(), original, key)).isTrue();
            assertThat(api.bind(block.getLocation(), key)).isFalse();
            assertThat(api.bindings(block.getLocation())).containsExactly(key);
            assertThatIllegalArgumentException()
                    .isThrownBy(
                            () ->
                                    api.bind(
                                            block.getLocation(),
                                            NamespacedKey.minecraft("anything")));
            assertThatIllegalStateException()
                    .isThrownBy(() -> api.automationDefault(CRAFTER, false));
            assertThatIllegalStateException()
                    .isThrownBy(() -> api.unbind(block.getLocation(), "another", key));
            assertThat(api.supports(live.get(key).rules())).isTrue();
        }
        try (var attached = api.install(plugin, live)) {
            assertThat(api.machineId(block.getLocation())).isEqualTo(original);
            assertThat(api.bindings(block.getLocation())).containsExactly(key);
            live.clear();
            assertThat(api.unbind(block.getLocation(), original, key)).isTrue();
            assertThat(api.unbind(block.getLocation(), key)).isFalse();
            assertThat(api.bindings(block.getLocation())).isEmpty();
            api.bind(block.getLocation(), key);
            block.setType(AIR);
            block.setType(CRAFTER);
            assertThat(api.machineId(block.getLocation())).isNotEqualTo(original);
            assertThat(api.bindings(block.getLocation())).isEmpty();
            assertThatIllegalStateException()
                    .isThrownBy(() -> api.bind(block.getLocation(), original, key));
        }
    }

    @Test
    void identityAndBindingChecks() throws Exception {
        var api = Ultraft.machines().idResolver((l, d) -> "factory-1");
        try (var attached = api.install(plugin, live)) {
            assertThat(api.machineId(block.getLocation())).isEqualTo("factory-1");
            block.setType(STONE);
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> api.machineId(block.getLocation()));
        }
        assertThatIllegalArgumentException().isThrownBy(() -> api.automationDefault(STONE, true));
        assertThatIllegalArgumentException().isThrownBy(() -> recipe(COAL).bindInstance(" "));
        assertThatIllegalArgumentException().isThrownBy(() -> recipe(COAL).bindType(STONE));
        assertThatIllegalStateException()
                .isThrownBy(() -> recipe(COAL).boundInstancesOnly().bindModel(model));
        assertThatIllegalStateException()
                .isThrownBy(() -> recipe(COAL).bindType(CRAFTER).boundInstancesOnly());
    }

    @Test
    void orderRejectsDefinitionInputIdentityAndPermissionChanges() {
        var work = new WorkOrder(plugin);
        var state = (TileState) block.getState();
        var allowed = new AtomicBoolean(true);
        var spec =
                recipe(DIAMOND)
                        .bindInstance("unit")
                        .automation(m -> m.require(c -> allowed.get()))
                        .build();
        live.put(key, active(spec));
        var selected = select(machine(false));
        var input = new ItemStack[] {stack(FLINT)};
        assertThat(work.start(state, 0, selected, input)).isTrue();
        assertThat(work.bound(state, 0)).isTrue();
        assertThat(work.finish(state, 0, selected, input)).isTrue();
        assertThat(work.present(state, 0)).isFalse();
        assertThat(work.finish(state, 0, selected, input)).isFalse();
        work.start(state, 0, selected, input);
        assertThat(work.finish(state, 0, selected, new ItemStack[] {stack(IRON_INGOT)})).isFalse();
        work.start(state, 0, selected, input);
        live.put(key, active(spec));
        assertThat(work.finish(state, 0, select(machine(false)), input)).isFalse();
        assertThat(work.start(state, 0, selected, input)).isTrue();
        assertThat(work.finish(state, 0, Selection.PASS, input)).isFalse();
        allowed.set(false);
        assertThat(work.start(state, 0, selected, input)).isFalse();
        allowed.set(true);
        assertThat(work.finish(state, 0, selected, input)).isFalse();
        assertThat(work.start(state, 0, Selection.PASS, input)).isFalse();
    }

    @Test
    void nativeEventsAndCanceledCrafterNeverConsumeInputs() {
        live.put(key, active(recipe(DIAMOND).build()));
        try (var stations = new Stations(plugin, live)) {
            var c = (Crafter) block.getState();
            c.getSnapshotInventory().setItem(0, stack(FLINT));
            c.update(false, false);
            var e =
                    new CrafterCraftEvent(
                            block,
                            new ShapelessRecipe(key, stack(DIAMOND)).addIngredient(FLINT),
                            stack(DIAMOND));
            var events = new EquipmentStations(stations);
            events.automatic(e);
            assertThat(e.isCancelled()).isTrue();
            var foreign =
                    new CrafterCraftEvent(
                            block,
                            new ShapelessRecipe(NamespacedKey.minecraft("foreign"), stack(COAL))
                                    .addIngredient(FLINT),
                            stack(COAL));
            events.automatic(foreign);
            assertThat(foreign.isCancelled()).isFalse();
            assertThat(((Crafter) block.getState()).getInventory().getItem(0))
                    .isEqualTo(stack(FLINT));
        }
    }

    @Test
    void furnaceChecksAtStartAndAtCommit() {
        block.setType(FURNACE);
        var allow = new AtomicBoolean(true);
        var def =
                Ultraft.furnace()
                        .ingredient(FLINT)
                        .consume(1)
                        .result(IRON_INGOT)
                        .cookingTime(27)
                        .bindType(FURNACE)
                        .automation(m -> m.require(c -> allow.get()))
                        .build();
        live.put(key, active(def));
        var nativeRecipe =
                new FurnaceRecipe(NamespacedKey.minecraft("foreign"), stack(COAL), FLINT, 0, 42);
        try (var stations = new Stations(plugin, live)) {
            var events = new EquipmentStations(stations);
            var start = new FurnaceStartSmeltEvent(block, stack(FLINT), nativeRecipe, 42);
            events.smelting(start);
            assertThat(start.getTotalCookTime()).isEqualTo(27);
            allow.set(false);
            var end = new FurnaceSmeltEvent(block, stack(FLINT), stack(COAL), nativeRecipe);
            events.cook(end);
            assertThat(end.isCancelled()).isTrue();
            allow.set(true);
            events.smelting(start);
            live.put(key, active(def));
            var stale = new FurnaceSmeltEvent(block, stack(FLINT), stack(COAL), nativeRecipe);
            events.cook(stale);
            assertThat(stale.isCancelled()).isTrue();
        }
    }

    @Test
    void neverGuessCampfireSlot() {
        block.setType(CAMPFIRE);
        var fire = (Campfire) block.getState();
        assertThat(Campfires.free(fire)).isZero();
        for (int i = 0; i < 2; i++) {
            fire.setItem(i, new ItemStackMock(FLINT));
            fire.setCookTimeTotal(i, 20);
            fire.setCookTime(i, 20);
        }
        assertThat(Campfires.finished(fire, stack(FLINT))).isNegative();
        fire.setCookTime(1, 18);
        assertThat(Campfires.finished(fire, stack(FLINT))).isZero();
    }

    @Test
    void realConfigurationChoosesModelThenMaterial() {
        var defaults =
                new MachineStore(
                        plugin,
                        Map.of(CRAFTER, true),
                        Map.of(model, false),
                        (loc, pdc) -> loc.getBlockX() == 0 ? model : null,
                        (loc, pdc) -> "unit-" + loc.getBlockX());
        var other = block.getRelative(BlockFace.EAST);
        other.setType(CRAFTER);
        live.put(key, active(recipe(EMERALD).build()));
        var modelMachine = defaults.read(block);
        assertThat(select(modelMachine).allowed(grid)).isFalse();
        assertThat(select(defaults.read(other)).allowed(grid)).isTrue();
        live.put(key, active(recipe(EMERALD).requirePlayer(p -> true).build()));
        assertThat(select(defaults.read(other)).allowed(grid)).isFalse();
        var api =
                Ultraft.machines().automationDefault(CRAFTER, false).automationDefault(model, true);
        assertThat(api.supports(live.get(key).rules())).isTrue();
    }

    @Test
    void changedBusinessIdentityDoesNotInheritAnInstanceAssociation() throws Exception {
        var current = new AtomicReference<>("press-7");
        var api = Ultraft.machines().idResolver((location, pdc) -> current.get());
        try (var installed = api.install(plugin, live)) {
            api.bind(block.getLocation(), key);
            current.set("press-8");
            assertThat(api.bindings(block.getLocation())).isEmpty();
            assertThatIllegalStateException()
                    .isThrownBy(() -> api.unbind(block.getLocation(), "press-7", key));
        }
    }

    @Test
    void shadowedNativeRecipeOnlyResumesForAnUnrelatedDevice() {
        var original =
                new ShapedRecipe(NamespacedKey.minecraft("compression"), stack(IRON_BLOCK))
                        .shape("FF", "FF")
                        .setIngredient('F', FLINT);
        server.addRecipe(original);
        var custom =
                new ShapedRecipe(key, stack(DIAMOND)).shape("XX", "XX").setIngredient('X', FLINT);
        var definition =
                Ultraft.shaped()
                        .shape("XX", "XX")
                        .ingredient('X', FLINT)
                        .consume(1)
                        .result(DIAMOND)
                        .boundInstancesOnly()
                        .denyAutomation();
        live.put(key, active(definition.build()));
        try (var stations = new Stations(plugin, live)) {
            var state = (Crafter) block.getState();
            for (int i : new int[] {0, 1, 3, 4})
                state.getSnapshotInventory().setItem(i, stack(FLINT));
            state.update(false, false);
            var listener = new EquipmentStations(stations);
            var foreign = new CrafterCraftEvent(block, custom, stack(DIAMOND));
            listener.automatic(foreign);
            assertThat(foreign.isCancelled()).isFalse();
            assertThat(foreign.getResult().getType()).isEqualTo(IRON_BLOCK);
            stations.machines.change(block, null, key, true);
            var denied = new CrafterCraftEvent(block, custom, stack(DIAMOND));
            listener.automatic(denied);
            assertThat(denied.isCancelled()).isTrue();
            assertThat(((Crafter) block.getState()).getInventory().contains(FLINT, 4)).isTrue();
        }
    }

    @Test
    void boundBrewCanOverrideForeignResultAndInvalidBatchesAreAtomic() {
        var device = new Machine(BREWING_STAND, model, "id", block.getLocation(), Set.of(), false);
        ItemStack[] items = {
            stack(POTION), stack(SPLASH_POTION), null, new ItemStack(FLINT, 4), null
        };
        var outputs = List.of(stack(APPLE), stack(COAL));
        live.put(
                key,
                active(
                        Ultraft.brewing()
                                .ingredient(POTION)
                                .ingredient(FLINT)
                                .consume(2)
                                .bindModel(model)
                                .result(EMERALD)
                                .automation(m -> {})
                                .build()));
        var batch = Brewing.plan(Brewing.select(live, device, items, outputs), items, outputs);
        assertThat(batch.items()[0]).isEqualTo(stack(EMERALD));
        assertThat(batch.items()[1]).isEqualTo(stack(COAL));
        assertThat(batch.items()[3].getAmount()).isEqualTo(2);
        live.put(
                model,
                active(
                        Ultraft.brewing()
                                .ingredient(SPLASH_POTION)
                                .ingredient(FLINT)
                                .consume(1)
                                .bindType(BREWING_STAND)
                                .result(DIAMOND)
                                .automation(m -> {})
                                .build()));
        assertThat(
                        Brewing.plan(Brewing.select(live, device, items, outputs), items, outputs)
                                .items())
                .isNull();
        assertThat(items[3].getAmount()).isEqualTo(4);
        assertThat(items[0].getType()).isEqualTo(POTION);
    }

    @Test
    void onlyManagedRecipesWriteMachineData() {
        live.put(key, active(recipe(EMERALD).bindModel(model).build()));
        try (var stations = new Stations(plugin, live)) {
            var tile = (Crafter) block.getState();
            assertThat(stations.select(tile, NamespacedKey.minecraft("vanilla"), grid))
                    .isSameAs(Selection.PASS);
            assertThat(((TileState) block.getState()).getPersistentDataContainer().getKeys())
                    .isEmpty();
        }
    }

    @Test
    void allCookingDevicesDenyByDefaultAndDoNotSharePolicies() {
        for (Material type : List.of(FURNACE, BLAST_FURNACE, SMOKER, CAMPFIRE, SOUL_CAMPFIRE)) {
            var chosen =
                    switch (type) {
                        case FURNACE -> Ultraft.furnace();
                        case BLAST_FURNACE -> Ultraft.blasting();
                        case SMOKER -> Ultraft.smoking();
                        default -> Ultraft.campfire();
                    };
            var input = new ItemStack[] {stack(FLINT)};
            live.put(key, active(chosen.ingredient(FLINT).consume(1).result(IRON_INGOT).build()));
            var device = new Machine(type, null, "oven", block.getLocation(), Set.of(), false);
            var candidate = Selection.choose(live, device, key, input, null);
            assertThat(candidate.allowed(input)).as("%s", type).isFalse();
            assertThat(candidate.compute(input, stack(IRON_INGOT))).isNull();
        }
    }

    @Test
    void missingCompletionKeyUsesTheRecordedRecipeAndChecksInputs() {
        block.setType(CAMPFIRE);
        var recipe = new CampfireRecipe(key, stack(COAL), FLINT, 0, 12);
        live.put(
                key,
                active(
                        Ultraft.campfire()
                                .ingredient(FLINT)
                                .consume(1)
                                .result(COAL)
                                .cookingTime(12)
                                .automation(m -> m.result(DIAMOND))
                                .build()));
        try (var stations = new Stations(plugin, live)) {
            var events = new EquipmentStations(stations);
            events.cooking(new CampfireStartEvent(block, stack(FLINT), recipe));
            var fire = (Campfire) block.getState();
            assertThat(stations.work.startedKey(fire, 0)).isEqualTo(key);
            fire.setItem(0, new ItemStackMock(FLINT));
            fire.setCookTimeTotal(0, 12);
            fire.setCookTime(0, 12);
            fire.update(false, false);
            var end = new BlockCookEvent(block, stack(FLINT), stack(COAL), null);
            events.cook(end);
            assertThat(end.getResult().getType()).isEqualTo(DIAMOND);
        }
    }
}
