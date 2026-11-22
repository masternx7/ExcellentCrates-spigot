package su.nightexpress.excellentcrates.hologram.entity;

import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import su.nightexpress.excellentcrates.util.pos.WorldPos;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class FakeEntityGroup {

    private final WorldPos         blockPos;
    private volatile List<FakeEntity> entities;
    private final Set<UUID>        humanViewers;

    private final AtomicInteger hiddenBy = new AtomicInteger();

    public FakeEntityGroup(@NotNull WorldPos blockPos) {
        this.blockPos = blockPos;
        this.entities = List.of();
        this.humanViewers = ConcurrentHashMap.newKeySet();
    }

    public void addViewer(@NotNull Player player) {
        this.humanViewers.add(player.getUniqueId());
    }

    public boolean removeViewer(@NotNull Player player) {
        return this.humanViewers.remove(player.getUniqueId());
    }

    public boolean isViewer(@NotNull Player player) {
        return this.humanViewers.contains(player.getUniqueId());
    }

    public void clearViewers() {
        this.humanViewers.clear();
    }

    public void setEntities(@NotNull List<FakeEntity> entities) {
        this.entities = List.copyOf(entities);
    }

    @NotNull
    public List<FakeEntity> getEntities() {
        return this.entities;
    }

    @NotNull
    public Set<Integer> getEntityIDs() {
        return this.entities.stream().map(FakeEntity::getId).collect(Collectors.toSet());
    }

    @NotNull
    public WorldPos getBlockPosition() {
        return this.blockPos;
    }

    public boolean isDisabled() {
        return this.hiddenBy.get() > 0;
    }

    public void hide() {
        this.hiddenBy.incrementAndGet();
    }

    public void show() {
        this.hiddenBy.updateAndGet(count -> Math.max(0, count - 1));
    }
}
