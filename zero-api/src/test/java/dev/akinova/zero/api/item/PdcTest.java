package dev.akinova.zero.api.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

class PdcTest {

    private ServerMock server;
    private Plugin plugin;
    private Plugin other;
    private Pdc.Key<String> name;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        plugin = MockBukkit.createMockPlugin("PdcDemo");
        other = MockBukkit.createMockPlugin("PdcOther");
        name = Pdc.Key.of(plugin, "name", PersistentDataType.STRING);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void keysUseThePluginNamespaceAndHaveValueEquality() {
        Pdc.Key<String> same = Pdc.Key.of(plugin, "Name", PersistentDataType.STRING);
        Pdc.Key<String> foreign = Pdc.Key.of(other, "name", PersistentDataType.STRING);
        Pdc.Key<Integer> differentType = Pdc.Key.of(plugin, "name", PersistentDataType.INTEGER);

        assertThat(name.key().getNamespace()).isEqualTo(plugin.namespace());
        assertThat(name.key().getKey()).isEqualTo("name");
        assertThat(name.type()).isSameAs(PersistentDataType.STRING);
        assertThat(name).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(name).isNotEqualTo(foreign).isNotEqualTo(differentType);
        assertThat(name).hasToString("Pdc.Key[" + plugin.namespace() + ":name]");
    }

    @Test
    void invalidKeyInputsAreRejected() {
        assertThatThrownBy(() -> Pdc.Key.of(null, "name", PersistentDataType.STRING))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.Key.of(plugin, null, PersistentDataType.STRING))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.Key.of(plugin, "name", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.Key.of(plugin, "bad name", PersistentDataType.STRING))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void itemDataWritesThroughMetadataAndViewsSeeCurrentValues() {
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(stack);
        Pdc.View view = Pdc.View.of(stack);

        assertThat(data.isEmpty()).isTrue();
        data.set(name, "Ada");
        assertThat(view.get(name)).contains("Ada");
        assertThat(data.has(name)).isTrue();
        assertThat(data.keys()).containsExactly(name.key());
        assertThat(stack.getItemMeta().getPersistentDataContainer().getKeys()).contains(name.key());

        data.remove(name);
        assertThat(data.isEmpty()).isTrue();
        assertThat(view.get(name)).isEmpty();
    }

    @Test
    void missingMetadataReadsEmptyAndRejectsWrites() {
        ItemStack air = new ItemStack(Material.AIR);
        Pdc data = Pdc.of(air);
        Pdc.View view = Pdc.View.of(air);

        assertThat(data.isEmpty()).isTrue();
        assertThat(data.keys()).isEmpty();
        assertThat(data.get(name)).isEmpty();
        assertThat(view.isEmpty()).isTrue();
        assertThatThrownBy(() -> data.set(name, "Ada"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");
        assertThatThrownBy(() -> data.remove(name))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("metadata");
    }

    @Test
    void typeMismatchAndForeignKeysReadAsAbsent() {
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(stack);
        Pdc.Key<Integer> count = Pdc.Key.of(plugin, "name", PersistentDataType.INTEGER);
        Pdc.Key<String> foreign = Pdc.Key.of(other, "name", PersistentDataType.STRING);
        data.set(name, "Ada");

        assertThat(data.get(count)).isEmpty();
        assertThat(data.has(count)).isFalse();
        assertThat(data.get(foreign)).isEmpty();
        assertThat(data.has(foreign)).isFalse();
        assertThat(Pdc.View.of(stack).get(name)).contains("Ada");
    }

    @Test
    void keysAreAnImmutableSnapshot() {
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(stack);
        data.set(name, "Ada");
        Set<NamespacedKey> keys = data.keys();

        assertThatThrownBy(() -> keys.add(new NamespacedKey(plugin, "other")))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(keys).containsExactly(name.key());
    }

    @Test
    void entityPlayerChunkAndWorldDataIsWritableAndReadable() {
        WorldMock world = server.addSimpleWorld("world");
        PlayerMock player = server.addPlayer("Ada");
        Chunk chunk = world.getChunkAt(0, 0);

        Pdc entity = Pdc.of((org.bukkit.entity.Entity) player);
        entity.set(name, "player");
        assertThat(Pdc.View.of((org.bukkit.entity.Entity) player).get(name)).contains("player");

        Pdc worldData = Pdc.of((World) world);
        worldData.set(name, "world");
        assertThat(worldData.get(name)).contains("world");

        Pdc chunkData = Pdc.of(chunk);
        chunkData.set(name, "chunk");
        assertThat(chunkData.get(name)).contains("chunk");
        assertThat(worldData.get(name)).contains("world");
        assertThat(entity.get(name)).contains("player");

        chunkData.remove(name);
        assertThat(chunkData.isEmpty()).isTrue();
    }

    @Test
    void tileStateWritesCommitThroughUpdate() {
        WorldMock world = server.addSimpleWorld("world");
        Block block = world.getBlockAt(4, 64, 4);
        block.setType(Material.CHEST);
        BlockState state = block.getState();
        assertThat(state).isInstanceOf(TileState.class);
        TileState tile = (TileState) state;

        Pdc data = Pdc.of(tile);
        data.set(name, "chest");
        assertThat(data.get(name)).contains("chest");

        TileState refreshed = (TileState) block.getState();
        assertThat(Pdc.View.of(refreshed).get(name)).contains("chest");
    }

    @Test
    void nullHoldersAndArgumentsAreRejected() {
        assertThatThrownBy(() -> Pdc.of((ItemStack) null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Pdc.View.of((org.bukkit.entity.Entity) null))
                .isInstanceOf(NullPointerException.class);
        ItemStack stack = new ItemStack(Material.STONE);
        Pdc data = Pdc.of(stack);
        assertThatThrownBy(() -> data.set(null, "x")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> data.set(name, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> data.remove(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> data.get(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> data.has(null)).isInstanceOf(NullPointerException.class);
    }
}
