package dev.akinova.zero.ultraft;

import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Material.*;

import dev.akinova.zero.api.item.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;

class UltraftTest {
    ServerMock server;

    @Test
    void secondaryCrafterSkipsDisabledSlotsAndBalancesOutputs() {
        ItemStack[] slots = new ItemStack[] {null, stack(DIAMOND), null, stack(FLINT)};
        assertThat(Stock.distribute(slots, new ItemStack(DIAMOND, 3), i -> i == 0)).isZero();
        assertThat(slots[0]).isNull();
        assertThat(slots[1].getAmount()).isEqualTo(2);
        assertThat(slots[2].getAmount()).isEqualTo(2);
        assertThat(slots[3].getType()).isEqualTo(FLINT);
        assertThat(Stock.distribute(slots, stack(EMERALD), i -> i == 0)).isOne();
    }

    @Test
    void repeatedShapelessPredicatesAreBounded() {
        var builder = Ultraft.shapeless();
        AtomicInteger calls = new AtomicInteger();
        for (int i = 0; i < 9; i++) {
            boolean valid = i != 8;
            builder.ingredient(
                    Ultraft.matching(
                            stack(EMERALD),
                            s -> {
                                calls.incrementAndGet();
                                return valid;
                            }));
        }
        ItemStack[] grid = new ItemStack[9];
        Arrays.fill(grid, stack(EMERALD));
        var r = active(builder.result(IRON_SWORD).build());
        assertThat(Inputs.match(r, grid)).isNull();
        assertThat(calls.get()).isLessThanOrEqualTo(81);
    }

    @BeforeEach
    void setup() {
        server = MockBukkit.mock();
        actor = server.addPlayer();
    }

    @AfterEach
    void close() {
        MockBukkit.unmock();
    }

    static ItemStack stack(Material m) {
        return new ItemStack(m);
    }

    static Recipes.Active active(Recipes.Spec spec) {
        return new Recipes.Active(
                spec,
                Items::render,
                ItemMarker.defaultMarker(),
                spec.result()
                        .map(r -> r.render(Items::render))
                        .orElseGet(() -> stack(IRON_HELMET)));
    }

    static Brewing.Batch brewingPlan(
            List<Recipes.Active> all,
            org.bukkit.World world,
            ItemStack[] items,
            List<ItemStack> results) {
        var device =
                new Machine(
                        BREWING_STAND,
                        null,
                        "stand",
                        new org.bukkit.Location(world, 0, 0, 0),
                        Set.of(),
                        true);
        var map = new LinkedHashMap<org.bukkit.NamespacedKey, Recipes.Active>();
        for (var a : all) map.put(org.bukkit.NamespacedKey.minecraft("brew" + map.size()), a);
        return Brewing.plan(Brewing.select(map, device, items, results), items, results);
    }

    private Delivery make(Recipes.Active recipe, ItemStack[] grid, int slots) {
        return delivery(recipe, grid, slots, actor);
    }

    private org.bukkit.entity.Player actor;

    private Delivery delivery(
            Recipes.Active recipe, ItemStack[] grid, int slots, org.bukkit.entity.Player player) {
        return Delivery.plan(
                recipe,
                null,
                player,
                grid,
                recipe.result(),
                recipe.result(),
                new ItemStack[slots],
                null,
                Delivery.SHIFT,
                64);
    }

    @Test
    void checksCapacityAndNeverConsumesTheFailedIteration() {
        var recipe =
                active(
                        Ultraft.shaped()
                                .shape(" G ", " S ")
                                .ingredient('G', EMERALD)
                                .consume(16)
                                .ingredient('S', STICK)
                                .consume(1)
                                .result(IRON_SWORD)
                                .build());
        ItemStack[] items = {new ItemStack(EMERALD, 48), null, new ItemStack(STICK, 5), null};
        for (int count = 0; count <= 4; count++) {
            Delivery result = make(recipe, items, count);
            int crafted = Math.min(3, count);
            assertThat(result.count()).isEqualTo(crafted);
            assertThat(result.grid()[0] == null ? 0 : result.grid()[0].getAmount())
                    .isEqualTo(48 - crafted * 16);
            assertThat(result.grid()[2].getAmount()).isEqualTo(5 - crafted);
        }
        assertThat(items[0].getAmount()).isEqualTo(48);
        for (int amount : new int[] {15, 16, 17}) {
            items[0].setAmount(amount);
            assertThat(make(recipe, items, 2).count()).isEqualTo(amount / 16);
        }
    }

    @Test
    void mirroredAndAmbiguousMatchesUseDistinctRealSlots() {
        var r =
                active(
                        Ultraft.shaped()
                                .shape("AB")
                                .ingredient('A', EMERALD)
                                .keep()
                                .ingredient('B', COAL)
                                .consume(1)
                                .result(DIAMOND)
                                .build());
        ItemStack[] items = new ItemStack[9];
        items[7] = stack(COAL);
        items[8] = stack(EMERALD);
        assertThat(Inputs.match(r, items)).endsWith('B', 'A');
        items[0] = stack(EMERALD);
        assertThat(Inputs.match(r, items)).isNull();
        var s =
                active(
                        Ultraft.shapeless()
                                .ingredient(EMERALD)
                                .consume(1)
                                .ingredient(
                                        Ultraft.matching(stack(EMERALD), it -> it.getAmount() == 3))
                                .keep()
                                .result(IRON_SWORD)
                                .build());
        var d =
                make(
                        s,
                        new ItemStack[] {new ItemStack(EMERALD, 3), stack(EMERALD), null, null},
                        10);
        assertThat(d.count()).isOne();
        assertThat(d.grid()[0].getAmount()).isEqualTo(3);
        assertThat(d.grid()[1]).isNull();
    }

    @Test
    void playerOnlyMachineOverrideAndPreviewChanges() {
        var b =
                Ultraft.furnace()
                        .ingredient(IRON_ORE)
                        .require(
                                ctx ->
                                        ctx.input(0).isPresent()
                                                && ctx.size() == 1
                                                && ctx.slot() == -1)
                        .requirePlayer(p -> true)
                        .requirePlayer(p -> p.isOnline())
                        .playerResult((p, ctx) -> stack(DIAMOND))
                        .result(IRON_INGOT);
        var recipe = active(b.build());
        ItemStack[] in = {stack(IRON_ORE)};
        assertThat(delivery(recipe, in, 1, null).count()).isZero();
        var player = server.addPlayer();
        var craft = Craft.compute(recipe, player.getWorld(), player, in, recipe.result());
        assertThat(craft.output().getType()).isEqualTo(DIAMOND);
        assertThat(
                        Delivery.plan(
                                        recipe,
                                        null,
                                        player,
                                        in,
                                        recipe.result(),
                                        recipe.result(),
                                        new ItemStack[3],
                                        null,
                                        Delivery.SHIFT,
                                        64)
                                .count())
                .isZero();
        var machine =
                active(
                        b.automation(
                                        m ->
                                                m.require(ctx -> ctx.player().isEmpty())
                                                        .result(GOLD_INGOT))
                                .build());
        assertThat(Craft.compute(machine, null, null, in, recipe.result()).output().getType())
                .isEqualTo(GOLD_INGOT);
        assertThat(delivery(recipe, in, 1, null).count()).isZero();
        var denied =
                active(
                        b.automation(
                                        m ->
                                                m.require(ctx -> false)
                                                        .result(Items.builder(DIAMOND).build()))
                                .build());
        assertThat(delivery(denied, in, 1, null).count()).isZero();
        assertThat(
                        Craft.compute(
                                        active(
                                                b.automation(m -> m.result(ctx -> stack(COAL)))
                                                        .build()),
                                        null,
                                        null,
                                        in,
                                        recipe.result())
                                .output()
                                .getType())
                .isEqualTo(COAL);
        assertThat(
                        Craft.compute(
                                        active(b.automation(m -> m.result(stack(EMERALD))).build()),
                                        null,
                                        null,
                                        in,
                                        recipe.result())
                                .output()
                                .getType())
                .isEqualTo(EMERALD);
        assertThat(
                        Craft.compute(
                                active(b.require(ctx -> false).build()),
                                null,
                                player,
                                in,
                                recipe.result()))
                .isNull();
    }

    @Test
    void catalystsToolsAndReturnOverflow() {
        var tool = stack(IRON_AXE);
        var r =
                active(
                        Ultraft.shapeless()
                                .ingredient(IRON_AXE)
                                .damage(1)
                                .ingredient(EMERALD)
                                .keep()
                                .ingredient(APPLE)
                                .returnItem(GLASS_BOTTLE)
                                .result(IRON_SWORD)
                                .build());
        ItemStack[] input = {tool, stack(EMERALD), new ItemStack(APPLE, 2), null};
        assertThat(make(r, input, 1).count()).isZero();
        var delivery = make(r, input, 2);
        assertThat(delivery.count()).isOne();
        assertThat(((Damageable) delivery.grid()[0].getItemMeta()).getDamage()).isOne();
        assertThat(delivery.storage()[1].getType()).isEqualTo(GLASS_BOTTLE);
        assertThat(((Damageable) tool.getItemMeta()).getDamage()).isZero();
        tool.editMeta(Damageable.class, d -> d.setDamage(IRON_AXE.getMaxDurability() - 1));
        input[2] = stack(APPLE);
        var last = make(r, input, 1);
        assertThat(last.grid()[0]).isNull();
        assertThat(last.grid()[2].getType()).isEqualTo(GLASS_BOTTLE);
    }

    @Test
    void customCostsCannotLoopOrChangeRealInputOnFailure() {
        ItemStack[] grid = {stack(EMERALD)};
        var keep =
                active(Ultraft.stonecutting().ingredient(EMERALD).keep().result(DIAMOND).build());
        assertThat(make(keep, grid, 30).count()).isOne();
        var failure =
                active(
                        Ultraft.stonecutting()
                                .ingredient(EMERALD)
                                .consumeWith(
                                        ctx -> {
                                            ctx.item().setAmount(55);
                                            throw new IllegalStateException();
                                        })
                                .result(DIAMOND)
                                .build());
        assertThatIllegalStateException().isThrownBy(() -> make(failure, grid, 1));
        assertThat(grid[0].getAmount()).isOne();
        var r =
                active(
                        Ultraft.stonecutting()
                                .ingredient(EMERALD)
                                .consumeWith(ctx -> null)
                                .dynamicResult(ctx -> ctx.result())
                                .result(DIAMOND)
                                .build());
        for (int target : new int[] {Delivery.CURSOR, 0}) {
            var d =
                    Delivery.plan(
                            r,
                            null,
                            server.addPlayer(),
                            grid,
                            r.result(),
                            r.result(),
                            new ItemStack[1],
                            null,
                            target,
                            64);
            assertThat(d.count()).isOne();
            assertThat(d.grid()[0]).isNull();
            assertThat(target == 0 ? d.storage()[0] : d.cursor()).isEqualTo(stack(DIAMOND));
        }
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Ultraft.shapeless().ingredient(EMERALD).consume(0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> Ultraft.shapeless().ingredient(EMERALD).damage(0));
        assertThatIllegalStateException().isThrownBy(() -> Ultraft.shapeless().keep());
        assertThatIllegalStateException()
                .isThrownBy(() -> Ultraft.shapeless().ingredient(EMERALD).keep().keep());
    }

    @Test
    void mixedBrewingChargesTheTopSlotOnce() {
        AtomicInteger times = new AtomicInteger();
        var r =
                active(
                        Ultraft.brewing()
                                .ingredient(POTION)
                                .ingredient(EMERALD)
                                .consumeWith(
                                        ctx -> {
                                            times.incrementAndGet();
                                            return ctx.item().asQuantity(1);
                                        })
                                .result(GLASS_BOTTLE)
                                .dynamicResult(ctx -> stack(DIAMOND))
                                .build());
        var contents =
                new ItemStack[] {
                    stack(POTION),
                    stack(POTION),
                    stack(SPLASH_POTION),
                    new ItemStack(EMERALD, 2),
                    stack(BLAZE_POWDER)
                };
        var results = List.of(stack(GLASS_BOTTLE), stack(GLASS_BOTTLE), stack(LINGERING_POTION));
        var batch = brewingPlan(List.of(r), null, contents, results);
        assertThat(times.get()).isOne();
        assertThat(batch.items())
                .extracting(ItemStack::getType)
                .containsExactly(DIAMOND, DIAMOND, LINGERING_POTION, EMERALD, BLAZE_POWDER);
        assertThat(batch.items()[3].getAmount()).isOne();
        assertThat(contents[3].getAmount()).isEqualTo(2);
        assertThat(brewingPlan(List.of(r, r), null, contents, results).items()).isNull();
        assertThat(brewingPlan(List.of(), null, contents, results)).isNull();
        var blocked =
                active(
                        Ultraft.brewing()
                                .ingredient(POTION)
                                .ingredient(EMERALD)
                                .consume(3)
                                .result(GLASS_BOTTLE)
                                .build());
        assertThat(brewingPlan(List.of(blocked), null, contents, results).items()).isNull();
    }
}
