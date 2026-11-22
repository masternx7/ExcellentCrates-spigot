package su.nightexpress.excellentcrates.hologram;

import com.github.Anon8281.universalScheduler.scheduling.tasks.MyScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.config.Config;
import su.nightexpress.excellentcrates.crate.impl.Crate;
import su.nightexpress.excellentcrates.hologram.entity.FakeDisplay;
import su.nightexpress.excellentcrates.hologram.entity.FakeEntity;
import su.nightexpress.excellentcrates.hologram.entity.FakeEntityGroup;
import su.nightexpress.excellentcrates.hologram.handler.HologramPacketsHandler;
import su.nightexpress.excellentcrates.hologram.handler.HologramProtocolHandler;
import su.nightexpress.excellentcrates.hologram.listener.HologramListener;
import su.nightexpress.excellentcrates.hooks.HookId;
import su.nightexpress.excellentcrates.util.CrateUtils;
import su.nightexpress.excellentcrates.util.pos.WorldPos;
import su.nightexpress.nightcore.manager.AbstractManager;
import su.nightexpress.nightcore.util.LocationUtil;
import su.nightexpress.nightcore.util.Plugins;
import su.nightexpress.nightcore.util.placeholder.Replacer;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class HologramManager extends AbstractManager<CratesPlugin> {

    private final Map<String, FakeDisplay> displayMap;

    private volatile HologramHandler handler;
    private MyScheduledTask updateTask;

    public HologramManager(@NotNull CratesPlugin plugin) {
        super(plugin);
        this.displayMap = new ConcurrentHashMap<>();
    }

    @Override
    protected void onLoad() {
        if (this.detectHandler()) {
            this.addListener(new HologramListener(this.plugin, this));

            long interval = Config.CRATE_HOLOGRAM_UPDATE_INTERVAL.get() * 20L;
            if (interval > 0) {
                this.updateTask = this.plugin.getTaskScheduler().runTaskTimer(this::tickHolograms, interval, interval);
            }
        }
    }

    @Override
    protected void onShutdown() {
        if (this.updateTask != null) this.updateTask.cancel();
        HologramHandler activeHandler = this.handler;
        this.handler = null;
        if (activeHandler != null) {
            this.displayMap.values().forEach(display -> display.getGroups().forEach(group -> {
                Set<Integer> ids = group.getEntityIDs();
                if (!ids.isEmpty()) activeHandler.sendDestroyEntityPacket(ids);
            }));
        }
        this.displayMap.clear();
    }

    private boolean detectHandler() {
        if (Plugins.isInstalled(HookId.PACKET_EVENTS)) {
            this.handler = new HologramPacketsHandler();
        }
        else if (Plugins.isInstalled(HookId.PROTOCOL_LIB)) {
            this.handler = new HologramProtocolHandler();
        }
        else {
            this.plugin.warn("*".repeat(25));
            this.plugin.warn("You have no packet library plugins installed for the Holograms feature to work.");
            this.plugin.warn("Please install one of the following plugins to enable crate holograms: " + HookId.PACKET_EVENTS + " or " + HookId.PROTOCOL_LIB);
            this.plugin.warn("*".repeat(25));
        }

        return this.hasHandler();
    }

    private void tickHolograms() {
        this.plugin.getCrateManager().getCrates().forEach(crate -> {
            if (!crate.isHologramEnabled()) return;

            this.render(crate);
        });
    }

    public boolean hasHandler() {
        return this.handler != null;
    }

    public void disableBlockHologram(@NotNull Crate crate, @NotNull WorldPos blockPos) {
        this.toggleBlockHologram(crate, blockPos, false);
    }

    public void enableBlockHologram(@NotNull Crate crate, @NotNull WorldPos blockPos) {
        this.toggleBlockHologram(crate, blockPos, true);
    }

    private void toggleBlockHologram(@NotNull Crate crate, @NotNull WorldPos blockPos, boolean enabled) {
        if (!this.hasHandler() || !crate.isHologramEnabled()) return;

        FakeDisplay display = this.displayMap.computeIfAbsent(crate.getId(), key -> new FakeDisplay());
        FakeEntityGroup group = display.getGroupOrCreate(blockPos);
        if (enabled) group.show();
        else group.hide();

        if (group.isDisabled()) this.discard(group);
        else this.render(crate);
    }

    public void removeForViewer(@NotNull Player player) {
        this.displayMap.values().forEach(display -> this.removeForViewer(player, display));
    }

    public void removeForViewer(@NotNull Player player, @NotNull FakeDisplay display) {
        display.getGroups().forEach(group -> this.removeForViewer(player, group));
    }

    public void removeForViewer(@NotNull Player player, @NotNull FakeEntityGroup group) {
        HologramHandler activeHandler = this.handler;
        if (group.removeViewer(player) && activeHandler != null) {
            activeHandler.sendDestroyEntityPacket(player, group.getEntityIDs());
        }
    }

    public void discard(@NotNull Crate crate) {
        FakeDisplay display = this.displayMap.remove(crate.getId());
        if (display == null) return;

        this.discard(display);
    }

    public void discard(@NotNull FakeDisplay display) {
        display.getGroups().forEach(this::discard);
    }

    public void discard(@NotNull FakeEntityGroup group) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (group.isViewer(player)) this.plugin.onEntityThread(player, () -> this.removeForViewer(player, group));
        }
    }

    public void render(@NotNull Crate crate) {
        if (!this.hasHandler() || !crate.isHologramEnabled()) return;

        List<String> text = Replacer.create().replace(crate.replacePlaceholders()).apply(crate.getHologramText().reversed());
        if (text.isEmpty()) return;

        FakeDisplay display = this.displayMap.computeIfAbsent(crate.getId(), key -> new FakeDisplay());
        List<? extends Player> players = List.copyOf(Bukkit.getOnlinePlayers());
        double yOffset = crate.getHologramYOffset() + 0.2;
        double lineGap = Config.CRATE_HOLOGRAM_LINE_GAP.get();

        for (WorldPos blockPos : crate.getBlockPositions()) {
            Location location = blockPos.toLocation();
            FakeEntityGroup group = display.getGroupOrCreate(blockPos);
            if (location == null) {
                this.discard(group);
                continue;
            }

            this.plugin.onRegionThread(location, () -> {
                if (!this.isCurrent(crate, display, group)) return;
                if (!blockPos.isChunkLoaded()) {
                    this.discard(group);
                    return;
                }

                if (group.getEntities().isEmpty()) {
                    Block block = location.getBlock();
                    double height = block.getBoundingBox().getHeight() / 2D + yOffset;
                    List<FakeEntity> entities = new ArrayList<>();
                    for (int index = 0; index < text.size(); index++) {
                        Location line = LocationUtil.setCenter3D(location.clone()).add(0, height + lineGap * index, 0);
                        entities.add(FakeEntity.create(line));
                    }
                    group.setEntities(entities);
                }

                for (Player player : players) {
                    this.plugin.onEntityThread(player, () -> this.renderForViewer(crate, display, group, location, text, player));
                }
            });
        }

        for (UUID entityId : crate.getEntityIds()) {
            this.renderEntityHologram(crate, display, entityId, text, players, yOffset, lineGap);
        }
    }

    private void renderEntityHologram(@NotNull Crate crate, @NotNull FakeDisplay display, @NotNull UUID entityId,
                                      @NotNull List<String> text, @NotNull List<? extends Player> players,
                                      double yOffset, double lineGap) {
        Entity entity = Bukkit.getEntity(entityId);
        if (entity == null) {
            FakeEntityGroup group = display.getEntityGroup(entityId);
            if (group != null) this.discard(group);
            return;
        }

        this.plugin.onEntityThread(entity, () -> {
            if (!entity.isValid()) {
                FakeEntityGroup group = display.getEntityGroup(entityId);
                if (group != null) this.discard(group);
                return;
            }

            Location location = entity.getLocation();
            FakeEntityGroup group = display.getEntityGroupOrCreate(entityId, WorldPos.from(location));
            if (!this.isCurrent(crate, display, group)) return;

            if (group.getEntities().isEmpty()) {
                BoundingBox bounds = entity.getBoundingBox();
                double height = bounds.getHeight();
                if (height <= 0D) height = 1D; // Display entities have no server-side bounding box.

                List<FakeEntity> entities = new ArrayList<>();
                for (int index = 0; index < text.size(); index++) {
                    Location line = location.clone().add(0, height + yOffset + lineGap * index, 0);
                    entities.add(FakeEntity.create(line));
                }
                group.setEntities(entities);
            }

            for (Player player : players) {
                this.plugin.onEntityThread(player, () -> this.renderForViewer(crate, display, group, location, text, player));
            }
        });
    }

    private boolean isCurrent(@NotNull Crate crate, @NotNull FakeDisplay display, @NotNull FakeEntityGroup group) {
        return this.displayMap.get(crate.getId()) == display && crate.isHologramEnabled() && !group.isDisabled();
    }

    private void renderForViewer(@NotNull Crate crate, @NotNull FakeDisplay display, @NotNull FakeEntityGroup group,
                                 @NotNull Location location, @NotNull List<String> text, @NotNull Player player) {
        HologramHandler activeHandler = this.handler;
        if (activeHandler == null || !this.isCurrent(crate, display, group)) return;
        if (!CrateUtils.isInEffectRange(player, location)) {
            this.removeForViewer(player, group);
            return;
        }

        List<String> hologramText = Replacer.create().replacePlaceholderAPI(player).apply(text);
        boolean needSpawn = !group.isViewer(player);
        List<FakeEntity> holograms = group.getEntities();
        for (int index = 0; index < holograms.size(); index++) {
            String line = index >= hologramText.size() ? "" : hologramText.get(index);
            activeHandler.sendHologramPackets(player, holograms.get(index), needSpawn, line);
        }

        group.addViewer(player);
        if (!this.isCurrent(crate, display, group)) this.removeForViewer(player, group);
    }
}
