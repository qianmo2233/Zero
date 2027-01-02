package dev.akinova.zero.bukkit.item.internal.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LayersTest {
    /**
     * An independent model tracks the visible owner of each part, even when the last owner exits.
     */
    @Test
    void arbitraryOrdersAgreeWithThreeIndependentOwners() {
        Random random = new Random(81509);
        var layers = Layers.empty();
        var model = new ArrayList<Layers.Layer>();
        var live = value(0);
        var original = live;
        for (int i = 1; i <= 1500; i++) {
            live = value(i);
            Snapshot root = original;
            boolean chest = false;
            boolean xp = false;
            for (int j = model.size() - 1; j >= 0; j--) {
                var l = model.get(j);
                var v = l.value();
                var updated =
                        new Snapshot(
                                j == model.size() - 1 ? live.items() : v.items(),
                                j == model.size() - 1 ? live.held() : v.held(),
                                !chest && v.ender() != null ? live.ender() : v.ender(),
                                !xp && v.xp() != null ? live.xp() : v.xp());
                model.set(j, new Layers.Layer(l.id(), l.key(), updated));
                chest |= v.ender() != null;
                xp |= v.xp() != null;
            }
            original =
                    new Snapshot(
                            model.isEmpty() ? live.items() : root.items(),
                            model.isEmpty() ? live.held() : root.held(),
                            chest ? root.ender() : live.ender(),
                            xp ? root.xp() : live.xp());
            var old = layers.sample(live.subset(chest, xp));
            if (model.isEmpty() || random.nextBoolean()) {
                boolean addChest = random.nextBoolean(), addXp = random.nextBoolean();
                var layer =
                        new Layers.Layer(
                                new UUID(0, i),
                                "layer-" + i,
                                value(2000 + i).subset(addChest, addXp));
                model.add(layer);
                layers = old.push(layer, live.subset(chest || addChest, xp || addXp));
                live = live.overlay(layer.value());
            } else {
                var gone = model.remove(random.nextInt(model.size()));
                layers = old.remove(gone.id());
                var restored = layers.visible(old.root());
                live =
                        new Snapshot(
                                restored.items(),
                                restored.held(),
                                chest ? restored.ender() : live.ender(),
                                xp ? restored.xp() : live.xp());
            }
            var expected = original;
            for (var frame : model) expected = expected.overlay(frame.value());
            assertThat(live).as("step %s", i).isEqualTo(expected);
            assertThat(layers.layers()).containsExactlyElementsOf(model);
        }
    }

    private static Snapshot value(int i) {
        return new Snapshot("bag" + i, i % 9, "ender" + i, new Snapshot.Xp(i, 0, i));
    }
}
