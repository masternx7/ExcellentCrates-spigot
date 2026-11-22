package su.nightexpress.excellentcrates.crate.impl;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.CratesAPI;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.util.pos.WorldPos;

public class CrateSource {

    private final Crate     crate;
    private final ItemStack item;
    private final WorldPos  blockPos;
    private final Location  hitboxLocation;

    public CrateSource(@NotNull Crate crate) {
        this(crate, null, (WorldPos) null);
    }

    public CrateSource(@NotNull Crate crate, @Nullable ItemStack item, @Nullable Block block) {
        this(crate, item, block == null ? null : WorldPos.from(block));
    }

    public CrateSource(@NotNull Crate crate, @Nullable ItemStack item, @Nullable WorldPos blockPos) {
        this(crate, item, blockPos, null);
    }

    private CrateSource(@NotNull Crate crate, @Nullable ItemStack item, @Nullable WorldPos blockPos, @Nullable Location hitboxLocation) {
        this.crate = crate;
        this.item = item;
        this.blockPos = blockPos;
        this.hitboxLocation = hitboxLocation == null ? null : hitboxLocation.clone();
    }

    @NotNull
    public static CrateSource forHitbox(@NotNull Crate crate, @NotNull Location location) {
        return new CrateSource(crate, null, null, location);
    }

    public boolean hasItem() {
        return this.item != null;
    }

    public boolean hasBlock() {
        return this.blockPos != null;
    }

    public boolean hasWorldSource() {
        return this.hasBlock() || this.hitboxLocation != null;
    }

    @Nullable
    public Location getHitboxLocation() {
        return this.hitboxLocation == null ? null : this.hitboxLocation.clone();
    }

    @NotNull
    public Crate getCrate() {
        return this.crate;
    }

    @Nullable
    public ItemStack getItem() {
        return this.item;
    }

    @Nullable
    public WorldPos getBlockPos() {
        return this.blockPos;
    }

    @Nullable
    public Block getBlock() {
        Location location = this.blockPos == null ? null : this.blockPos.toLocation();
        if (location == null) return null;
        if (CratesPlugin.isRegionThreaded() && !CratesAPI.getPlugin().getTaskScheduler().isRegionThread(location)) return null;
        return location.getBlock();
    }

    @Override
    public String toString() {
        return "CrateSource{" +
            "crate=" + crate +
            ", item=" + item +
            ", block=" + blockPos +
            '}';
    }
}
