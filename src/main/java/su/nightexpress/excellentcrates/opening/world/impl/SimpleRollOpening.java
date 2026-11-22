package su.nightexpress.excellentcrates.opening.world.impl;

import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.api.crate.Reward;
import su.nightexpress.excellentcrates.crate.cost.Cost;
import su.nightexpress.excellentcrates.crate.impl.CrateSource;
import su.nightexpress.excellentcrates.opening.OpeningUtils;
import su.nightexpress.excellentcrates.opening.world.WorldOpening;
import su.nightexpress.excellentcrates.util.pos.WorldPos;
import su.nightexpress.nightcore.util.EntityUtil;
import su.nightexpress.nightcore.util.LocationUtil;
import su.nightexpress.nightcore.util.sound.VanillaSound;

import java.util.concurrent.atomic.AtomicReference;

public class SimpleRollOpening extends WorldOpening {

    private final int    spinsRequired;
    private final long   spinInterval;
    private final Reward reward;

    private long spinCount;
    private long finishDelay;

    private final AtomicReference<Item> rewardDisplay = new AtomicReference<>();
    private Location displayLocation;

    public SimpleRollOpening(@NotNull CratesPlugin plugin,
                             @NotNull Player player,
                             @NotNull CrateSource source,
                             @Nullable Cost cost,
                             int spinsRequired,
                             long spinInterval,
                             long finishDelay) {
        super(plugin, player, source, cost);
        this.spinsRequired = spinsRequired;
        this.spinInterval = spinInterval;
        this.finishDelay = finishDelay;

        this.reward = source.getCrate().rollReward(player);
    }

    private void onFirstTick() {
        WorldPos blockPos = this.source.getBlockPos();
        if (blockPos != null) {
            this.displayLocation = blockPos.toLocation();
            if (this.displayLocation != null) this.hideHologram(blockPos);
            return;
        }

        Location hitbox = this.source.getHitboxLocation();
        if (hitbox != null) {
            this.displayLocation = hitbox.add(0, Math.max(0, this.crate.getHologramYOffset()), 0);
            return;
        }

        Location eye = this.player.getEyeLocation();
        this.displayLocation = LocationUtil.setCenter3D(eye.add(eye.getDirection().multiply(3)));
    }

    @Override
    public long getInterval() {
        return 1L;
    }

    @Override
    public void instaRoll() {
        this.setRefundable(false);
        this.spinCount = this.spinsRequired - 1;
        this.finishDelay = 0L;

        this.spin();

        // Display roll visuals only when instal roll was called in the middle of the opening process to "finish" the visual part.
        if (this.tickCount > 0) {
            this.displayReward();
        }

        this.stop();
    }

    @Override
    protected void onStart() {

    }

    @Override
    protected void onTick() {
        if (this.isSpinsCompleted()) {
            if (this.finishDelay > 0) {
                this.finishDelay--;
            }
            return;
        }

        if (this.tickCount == 0) {
            this.onFirstTick();
            this.setRefundable(false);
        }

        if (this.tickCount % this.spinInterval == 0) {
            this.spin();
            this.displayReward();
        }
    }

    @Override
    protected void onComplete() {

    }

    @Override
    protected void onStop() {
        this.addReward(this.reward);

        Location location = this.displayLocation;
        this.removeDisplay();

        WorldPos blockPos = this.source.getBlockPos();
        if (blockPos != null && location != null) this.showHologram(blockPos);

        super.onStop();
    }

    @Override
    public boolean isCompleted() {
        return this.isSpinsCompleted() && this.finishDelay <= 0;
    }

    private void spin() {
        this.spinCount++;
    }

    private boolean isSpinsCompleted() {
        return this.spinCount >= this.spinsRequired;
    }

    private void displayReward() {
        Location anchor = this.displayLocation;
        if (anchor == null) return;

        boolean lastSpin = this.isSpinsCompleted();
        Reward reward = lastSpin ? this.reward : this.crate.rollReward(this.player);
        ItemStack preview = reward.getPreviewItem();
        String name = reward.getName();
        this.plugin.onRegionThread(anchor, () -> {
            if (!this.isRunning()) return;
            World world = anchor.getWorld();
            if (world == null || !world.isChunkLoaded(anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4)) return;

            Location location = anchor.clone();
            if (this.source.hasBlock()) {
                Block block = location.getBlock();
                double offset = Math.max(0, this.crate.getHologramYOffset());
                double height = block.getBoundingBox().getHeight() + offset;
                LocationUtil.setCenter2D(location);
                location.add(0, height, 0);
            }

            Item display = this.rewardDisplay.get();
            if (display == null) {
                display = world.spawn(location, Item.class, item -> {
                    item.setVelocity(new Vector());
                    item.setPersistent(false);
                    item.setCustomNameVisible(true);
                    item.setGravity(false);
                    item.setPickupDelay(Integer.MAX_VALUE);
                    item.setUnlimitedLifetime(true);
                    item.setInvulnerable(true);
                });
                this.rewardDisplay.set(display);
            }
            if (!this.isRunning()) {
                this.removeDisplay();
                return;
            }

            Item activeDisplay = display;
            this.plugin.onEntityThread(activeDisplay, () -> {
                if (!this.isRunning() || this.rewardDisplay.get() != activeDisplay) return;
                activeDisplay.setItemStack(preview);
                EntityUtil.setCustomName(activeDisplay, name);
            });

            VanillaSound.of(Sound.UI_BUTTON_CLICK, 0.5f).play(location);
            VanillaSound.of(Sound.BLOCK_NOTE_BLOCK_BELL, 0.5f).play(location);

            if (lastSpin) {
                VanillaSound.of(Sound.ENTITY_GENERIC_EXPLODE, 0.7f).play(location);
                OpeningUtils.createFirework(location);
            }
        });
    }

    private void removeDisplay() {
        Item display = this.rewardDisplay.getAndSet(null);
        if (display == null) return;

        var scheduler = this.plugin.getTaskScheduler();
        if (scheduler.isEntityThread(display)) display.remove();
        else if (this.plugin.isEnabled()) scheduler.runTask(display, display::remove);
    }
}
