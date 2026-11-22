package su.nightexpress.excellentcrates.hologram.entity;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.util.pos.WorldPos;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class FakeDisplay {

    private final Map<WorldPos, FakeEntityGroup> blockGroups;
    private final Map<UUID, FakeEntityGroup>     entityGroups;

    public FakeDisplay() {
        this.blockGroups = new ConcurrentHashMap<>();
        this.entityGroups = new ConcurrentHashMap<>();
    }

    @NotNull
    public FakeEntityGroup getGroupOrCreate(@NotNull WorldPos blockPos) {
        return this.blockGroups.computeIfAbsent(blockPos, k -> new FakeEntityGroup(blockPos));
    }

    @Nullable
    public FakeEntityGroup getGroup(@NotNull WorldPos blockPos) {
        return this.blockGroups.get(blockPos);
    }

    @NotNull
    public FakeEntityGroup getEntityGroupOrCreate(@NotNull UUID entityId, @NotNull WorldPos pos) {
        return this.entityGroups.computeIfAbsent(entityId, k -> new FakeEntityGroup(pos));
    }

    @Nullable
    public FakeEntityGroup getEntityGroup(@NotNull UUID entityId) {
        return this.entityGroups.get(entityId);
    }

    @NotNull
    public Set<FakeEntityGroup> getGroups() {
        Set<FakeEntityGroup> groups = new HashSet<>(this.blockGroups.values());
        groups.addAll(this.entityGroups.values());
        return groups;
    }
}
