package dev.akinova.zero.bukkit.runtime.selection.internal;

import dev.akinova.zero.api.runtime.execution.ExecutionService;
import dev.akinova.zero.api.runtime.selection.NumericProperty;
import dev.akinova.zero.api.runtime.selection.PlayerHandle;
import dev.akinova.zero.api.runtime.selection.ReadOnlyProperty;
import dev.akinova.zero.kernel.runtime.spi.TaskHandle;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.entity.Player;

/**
 * Live player handle backed by a UUID.
 *
 * <p>Implementation package. It is public so the selection service can construct it; it is not part
 * of the public contract.
 */
public final class PlayerHandleImpl implements PlayerHandle {

    private final UUID uuid;
    private final Server server;
    private final BukkitSelectionService selection;
    private final ExecutionService executions;

    /**
     * Creates a handle for one player UUID.
     *
     * @param uuid player UUID
     * @param server the server to resolve the player from
     * @param selection the owning selection service; supplies the access and closed-state check
     * @param executions the execution service used by {@link #execute(Runnable)}
     */
    public PlayerHandleImpl(
            UUID uuid,
            Server server,
            BukkitSelectionService selection,
            ExecutionService executions) {
        this.uuid = Objects.requireNonNull(uuid, "uuid");
        this.server = server;
        this.selection = Objects.requireNonNull(selection, "selection");
        this.executions = Objects.requireNonNull(executions, "executions");
    }

    @Override
    public UUID uuid() {
        return uuid;
    }

    @Override
    public boolean isPresent() {
        return optionalPlayer().isPresent();
    }

    @Override
    public Optional<Player> toOptional() {
        return optionalPlayer();
    }

    @Override
    public void ifPresent(Consumer<? super Player> action) {
        Objects.requireNonNull(action, "action");
        optionalPlayer().ifPresent(action);
    }

    @Override
    public TaskHandle execute(Runnable action) {
        Objects.requireNonNull(action, "action");
        return executions.entity(requirePlayer()).execute(action);
    }

    @Override
    public ReadOnlyProperty<String> name() {
        return new ReadOnlyProperty<>() {
            @Override
            public boolean isPresent() {
                return optionalPlayer().isPresent();
            }

            @Override
            public String get() {
                return requirePlayer().getName();
            }

            @Override
            public Optional<String> toOptional() {
                return optionalPlayer().map(Player::getName);
            }
        };
    }

    @Override
    public NumericProperty health() {
        return new NumericProperty() {
            @Override
            public boolean isPresent() {
                return optionalPlayer().isPresent();
            }

            @Override
            public double get() {
                return requirePlayer().getHealth();
            }

            @Override
            public void set(double value) {
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("health must be finite: " + value);
                }
                requirePlayer().setHealth(value);
            }

            @Override
            public OptionalDouble toOptional() {
                Optional<Player> player = optionalPlayer();
                return player.isPresent()
                        ? OptionalDouble.of(player.get().getHealth())
                        : OptionalDouble.empty();
            }
        };
    }

    @Override
    public ReadOnlyProperty<Location> location() {
        return new ReadOnlyProperty<>() {
            @Override
            public boolean isPresent() {
                return optionalPlayer().isPresent();
            }

            @Override
            public Location get() {
                return requirePlayer().getLocation().clone();
            }

            @Override
            public Optional<Location> toOptional() {
                return optionalPlayer().map(player -> player.getLocation().clone());
            }
        };
    }

    @Override
    public boolean teleport(Location destination) {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(destination.getWorld(), "destination.world");
        return requirePlayer().teleport(destination);
    }

    private Optional<Player> optionalPlayer() {
        Player player = server.getPlayer(uuid);
        selection.requireHandleAccess(player);
        return Optional.ofNullable(player);
    }

    private Player requirePlayer() {
        return optionalPlayer()
                .orElseThrow(() -> new NoSuchElementException("Player is not online: " + uuid));
    }

    @Override
    public String toString() {
        return "PlayerHandle[" + uuid + "]";
    }
}
