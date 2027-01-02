package dev.akinova.zero.ultraft;

import static dev.akinova.zero.ultraft.UltraftTest.*;
import static org.assertj.core.api.Assertions.*;
import static org.bukkit.Material.*;

import dev.akinova.zero.api.item.*;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Campfire;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.*;
import org.mockbukkit.mockbukkit.*;
import org.mockbukkit.mockbukkit.inventory.*;

class StationEventTest {
    private ServerMock server;
    private Plugin plugin;
    private NamespacedKey key;
    private final Map<NamespacedKey, Recipes.Active> live = new HashMap<>();
    private Stations stations;
    private Block block;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin();
        key = new NamespacedKey(plugin, "test");
        block = server.addSimpleWorld("world").getBlockAt(0, 64, 0);
        block.getChunk().load();
        stations = new Stations(plugin, live);
    }

    @AfterEach
    void close() {
        if (stations != null) stations.close();
        MockBukkit.unmock();
    }

    @Test
    void extensionCanDetachAndLeaveForeignRecipesAlone() throws Exception {
        var ext = Ultraft.extension();
        var s = Ultraft.furnace().ingredient(IRON_ORE).result(IRON_INGOT).build();
        assertThat(ext.supports(s.rules().orElseThrow())).isTrue();
        try (var ignored = ext.install(plugin, live)) {
            assertThat(stations.find(null)).isNull();
            var event =
                    new FurnaceSmeltEvent(
                            block,
                            stack(IRON_ORE),
                            stack(IRON_INGOT),
                            new FurnaceRecipe(key, stack(IRON_INGOT), IRON_ORE, 1, 200));
            new EquipmentStations(stations).cook(event);
            assertThat(event.isCancelled()).isFalse();
        }
    }

    @Test
    void previewThenShiftDeliversOnceAndKeepsRemainingIngredients() {
        var player = server.addPlayer();
        var active =
                active(
                        Ultraft.shaped()
                                .shape("G")
                                .ingredient('G', EMERALD)
                                .consume(16)
                                .result(IRON_SWORD)
                                .playerResult((p, ctx) -> stack(DIAMOND_SWORD))
                                .build());
        live.put(key, active);
        var viewGrid =
                new Grid(
                        new ShapedRecipe(key, stack(IRON_SWORD))
                                .shape("G")
                                .setIngredient('G', EMERALD));
        var view =
                new SimpleInventoryViewMock(
                        player, viewGrid, player.getInventory(), InventoryType.WORKBENCH) {
                    @Override
                    public int convertSlot(int slot) {
                        return slot;
                    }

                    @Override
                    public Inventory getInventory(int slot) {
                        return getTopInventory();
                    }
                };
        viewGrid.setItem(1, new ItemStack(EMERALD, 33));
        viewGrid.setResult(stack(IRON_SWORD));
        var prepare = new PrepareItemCraftEvent(viewGrid, view, false);
        var events = new PlayerStations(stations);
        events.crafting(prepare);
        assertThat(viewGrid.getResult().getType()).isEqualTo(DIAMOND_SWORD);
        var click =
                new CraftItemEvent(
                        viewGrid.getRecipe(),
                        view,
                        InventoryType.SlotType.RESULT,
                        0,
                        ClickType.SHIFT_LEFT,
                        InventoryAction.MOVE_TO_OTHER_INVENTORY);
        events.click(click);
        assertThat(click.isCancelled()).isTrue();
        assertThat(viewGrid.getItem(1).getAmount()).isOne();
        assertThat(player.getInventory().all(DIAMOND_SWORD)).hasSize(2);
        events.crafting(prepare);
        assertThat(Stock.empty(viewGrid.getResult())).isTrue();
        events.close(new InventoryCloseEvent(view));
    }

    @Test
    void deniedCraftDoesNotExposeNativeProduct() {
        var player = server.addPlayer();
        var recipe =
                new ShapedRecipe(key, stack(IRON_SWORD)).shape("G").setIngredient('G', EMERALD);
        var grid = new Grid(recipe);
        grid.setItem(1, stack(EMERALD));
        grid.setResult(stack(IRON_SWORD));
        live.put(
                key,
                active(
                        Ultraft.shaped()
                                .shape("G")
                                .ingredient('G', EMERALD)
                                .consume(1)
                                .requirePlayer(p -> false)
                                .result(IRON_SWORD)
                                .build()));
        var view =
                new SimpleInventoryViewMock(
                        player, grid, player.getInventory(), InventoryType.WORKBENCH);
        new PlayerStations(stations).crafting(new PrepareItemCraftEvent(grid, view, false));
        assertThat(Stock.empty(grid.getResult())).isTrue();
        assertThat(grid.getItem(1).getAmount()).isOne();
    }

    @Test
    void brewingEventUsesOneSharedCost() {
        block.setType(BREWING_STAND);
        var stand = (BrewingStand) block.getState();
        var inv = stand.getSnapshotInventory();
        inv.setContents(
                new ItemStack[] {
                    stack(POTION),
                    stack(POTION),
                    null,
                    new ItemStack(EMERALD, 3),
                    stack(BLAZE_POWDER)
                });
        stand.update(false, false);
        var e =
                new BrewEvent(
                        block,
                        stand.getInventory(),
                        List.of(stack(GLASS_BOTTLE), stack(GLASS_BOTTLE)),
                        10);
        live.put(
                key,
                active(
                        Ultraft.brewing()
                                .automation(m -> {})
                                .ingredient(POTION)
                                .ingredient(EMERALD)
                                .consume(2)
                                .result(GLASS_BOTTLE)
                                .build()));
        var listener = new Brewing(stations);
        listener.start(new BrewingStartEvent(block, inv.getIngredient(), 400));
        listener.brew(e);
        inv = ((BrewingStand) block.getState()).getInventory();
        assertThat(e.isCancelled()).isTrue();
        assertThat(inv.getIngredient().getAmount()).isOne();
        assertThat(inv.getItem(0).getType()).isEqualTo(GLASS_BOTTLE);
    }

    @Test
    void campfireResolvesFromEventSourceAndRejectsForbiddenAutomation() {
        block.setType(CAMPFIRE);
        var recipe = new CampfireRecipe(key, stack(IRON_INGOT), IRON_ORE, 0, 60);
        var e = new BlockCookEvent(block, stack(IRON_ORE), stack(IRON_INGOT), recipe);
        var listener = new EquipmentStations(stations);
        var builder =
                Ultraft.campfire()
                        .ingredient(IRON_ORE)
                        .result(IRON_INGOT)
                        .dynamicResult(c -> stack(DIAMOND));
        var enabled = active(builder.automation(m -> {}).build());
        live.put(key, enabled);
        listener.cooking(new CampfireStartEvent(block, stack(IRON_ORE), recipe));
        var fire = (Campfire) block.getState();
        fire.setItem(0, new org.mockbukkit.mockbukkit.inventory.ItemStackMock(IRON_ORE));
        fire.setCookTimeTotal(0, 60);
        fire.setCookTime(0, 60);
        fire.update(false, false);
        listener.cook(e);
        assertThat(e.getResult().getType()).isEqualTo(DIAMOND);
        live.put(
                key,
                active(
                        Ultraft.campfire()
                                .ingredient(IRON_ORE)
                                .result(IRON_INGOT)
                                .requirePlayer(p -> true)
                                .build()));
        listener.cook(e);
        assertThat(e.getResult()).isEqualTo(e.getSource());
        block.setType(FURNACE);
        var smelt =
                new FurnaceSmeltEvent(
                        block,
                        stack(IRON_ORE),
                        stack(IRON_INGOT),
                        new FurnaceRecipe(key, stack(IRON_INGOT), IRON_ORE, 0, 200));
        live.put(
                key,
                active(
                        Ultraft.furnace()
                                .ingredient(IRON_ORE)
                                .consume(2)
                                .result(IRON_INGOT)
                                .build()));
        listener.cook(smelt);
        assertThat(smelt.isCancelled()).isTrue();
    }

    @Test
    void machineCommitDoesNotTouchDisabledSlots() {
        var touched = new ArrayList<Integer>();
        var inv =
                new InventoryMock(null, 9, InventoryType.CRAFTER) {
                    @Override
                    public void setItem(int slot, ItemStack stack) {
                        touched.add(slot);
                        super.setItem(slot, stack);
                    }
                };
        ItemStack[] before = new ItemStack[9];
        before[2] = stack(STICK);
        ItemStack[] after = Stock.copy(before);
        after[1] = stack(EMERALD);
        EquipmentStations.writeChanges(inv, before, after);
        assertThat(touched).containsExactly(1);
    }

    static class Grid extends InventoryMock implements CraftingInventory {
        final Recipe recipe;

        Grid(Recipe recipe) {
            super(null, 10, InventoryType.WORKBENCH);
            this.recipe = recipe;
        }

        public ItemStack getResult() {
            return getItem(0);
        }

        public void setResult(ItemStack item) {
            setItem(0, item);
        }

        public ItemStack[] getMatrix() {
            return Arrays.copyOfRange(getContents(), 1, 10);
        }

        public void setMatrix(ItemStack[] items) {
            for (int i = 0; i < items.length; i++) setItem(i + 1, items[i]);
        }

        public Recipe getRecipe() {
            return recipe;
        }
    }
}
