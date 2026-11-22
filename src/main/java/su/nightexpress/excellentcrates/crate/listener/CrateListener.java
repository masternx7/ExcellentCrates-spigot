package su.nightexpress.excellentcrates.crate.listener;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.CraftItemEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.AnvilInventory;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.Placeholders;
import su.nightexpress.excellentcrates.config.Config;
import su.nightexpress.excellentcrates.config.Lang;
import su.nightexpress.excellentcrates.crate.CrateManager;
import su.nightexpress.excellentcrates.crate.impl.Crate;
import su.nightexpress.excellentcrates.crate.impl.CrateSource;
import su.nightexpress.excellentcrates.util.InteractType;
import su.nightexpress.nightcore.manager.AbstractListener;
import su.nightexpress.nightcore.util.time.TimeFormatType;
import su.nightexpress.nightcore.util.time.TimeFormats;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public class CrateListener extends AbstractListener<CratesPlugin> {

    private final CrateManager manager;
    private final boolean hasPreAttackEvent;
    private final Set<UUID> adventureFix;
    private final Map<UUID, UUID> entityInteractions = new ConcurrentHashMap<>();

    public CrateListener(@NotNull CratesPlugin plugin, @NotNull CrateManager manager, boolean hasPreAttackEvent) {
        super(plugin);
        this.manager = manager;
        this.hasPreAttackEvent = hasPreAttackEvent;
        this.adventureFix = ConcurrentHashMap.newKeySet();
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();

        this.manager.removePreviewCooldown(player);
        this.adventureFix.remove(player.getUniqueId());
        this.entityInteractions.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onCrateUse(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        Action action = event.getAction();
        Block block = event.getClickedBlock();
        Crate crate = null;

        if (item != null && !item.getType().isAir()) {
            if (block != null) {
                if (this.manager.handleLinkToolInteraction(player, block, item, event)) return;
            }

            crate = this.manager.getCrateByItem(item);
        }
        if (crate == null) {
            item = null;
            if (block == null) return;

            crate = this.manager.getCrateByBlock(block);
        }
        if (crate == null) {
            return;
        }

        event.setUseItemInHand(Event.Result.DENY);

        // Do not deny left click interactions for adventure gamemode to prevent interaction spam when key is held.
        if (player.getGameMode() != GameMode.ADVENTURE || action == Action.RIGHT_CLICK_BLOCK) {
            event.setUseInteractedBlock(Event.Result.DENY);
        }

        if (event.getHand() != EquipmentSlot.HAND) return;

        boolean isLeftClick = action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK;
        boolean isRightClick = action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK;

        if (!isLeftClick && !isRightClick) return;

        // Uh, adventure gamemode triggers LEFT_CLICK interaction on interactable blocks together with RIGHT_CLICK interaction.
        if (player.getGameMode() == GameMode.ADVENTURE && block != null && block.getType().isInteractable()) {
            if (action == Action.RIGHT_CLICK_BLOCK) {
                this.adventureFix.add(player.getUniqueId());
            }
            else if (action == Action.LEFT_CLICK_BLOCK && this.adventureFix.remove(player.getUniqueId())) {
                return;
            }
        }

        this.interactWithCrate(player, new CrateSource(crate, item, block), isLeftClick);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (clicked instanceof Player) return;

        Entity resolved = this.manager.resolveLinkedEntity(clicked);
        Entity entity = resolved == null ? clicked : resolved;

        Player player = event.getPlayer();
        UUID entityId = entity.getUniqueId();
        Crate crate = this.manager.getCrateByEntity(entityId);
        if (event.getHand() != EquipmentSlot.HAND) {
            if (crate != null) event.setCancelled(true);
            return;
        }

        String linkId = this.manager.getLinkToolCrateId(player.getInventory().getItemInMainHand());
        if (linkId == null && crate == null) return;
        event.setCancelled(true);

        // Some clients send both entity interaction events for one right-click.
        UUID playerId = player.getUniqueId();
        if (entityId.equals(this.entityInteractions.put(playerId, entityId))) return;
        this.plugin.nextTick(player, () -> this.entityInteractions.remove(playerId, entityId));

        if (linkId != null) {
            this.plugin.onEntityThread(entity, () -> {
                Location location = entity.getLocation();
                this.plugin.onEntityThread(player, () -> this.manager.linkEntity(player, linkId, entityId, location));
            });
        }
        else {
            this.interactWithEntity(player, entity, crate, false);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteractAt(PlayerInteractAtEntityEvent event) {
        this.onEntityInteract(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!this.hasPreAttackEvent && event.getDamager() instanceof Player player) {
            this.onEntityAttack(player, event.getEntity(), event);
        }
    }

    void onEntityAttack(@NotNull Player player, @NotNull Entity entity, @NotNull Cancellable event) {
        Entity resolved = this.manager.resolveLinkedEntity(entity);
        Entity target = resolved == null ? entity : resolved;

        Crate crate = this.manager.getCrateByEntity(target.getUniqueId());
        if (crate == null) return;
        event.setCancelled(true);
        if (this.manager.getLinkToolCrateId(player.getInventory().getItemInMainHand()) == null) {
            this.interactWithEntity(player, target, crate, true);
        }
    }

    private void interactWithEntity(@NotNull Player player, @NotNull Entity entity, @NotNull Crate crate, boolean leftClick) {
        UUID entityId = entity.getUniqueId();
        this.plugin.onEntityThread(entity, () -> {
            Location location = this.getHitboxLocation(entity);
            this.plugin.onEntityThread(player, () -> {
                if (this.manager.getCrateByEntity(entityId) == crate) {
                    this.interactWithCrate(player, CrateSource.forHitbox(crate, location), leftClick);
                }
            });
        });
    }

    @NotNull
    private Location getHitboxLocation(@NotNull Entity entity) {
        BoundingBox bounds = entity.getBoundingBox();
        if (bounds.getHeight() > 0D) {
            return new Location(entity.getWorld(), bounds.getCenterX(), bounds.getMaxY(), bounds.getCenterZ());
        }
        // Display entities (such as CraftEngine furniture bases) have no server-side bounding box.
        return entity.getLocation().add(0D, 1D, 0D);
    }

    private void interactWithCrate(@NotNull Player player, @NotNull CrateSource source, boolean leftClick) {
        Crate crate = source.getCrate();
        InteractType clickAction = leftClick ? InteractType.CRATE_PREVIEW : InteractType.CRATE_OPEN;
        if (Config.CRATE_REVERSE_CLICK_ACTIONS.get()) clickAction = clickAction.reversed();

        if (clickAction == InteractType.CRATE_PREVIEW && crate.isPreviewEnabled()) {
            if (this.manager.hasPreviewCooldown(player)) {
                Lang.CRATE_PREVIEW_ERROR_COOLDOWN.message().send(player, replacer -> replacer
                    .replace(Placeholders.GENERIC_TIME, TimeFormats.formatDuration(this.manager.getPreviewCooldown(player), TimeFormatType.LITERAL))
                );
                return;
            }
            this.manager.setPreviewCooldown(player);
        }

        this.manager.interactCrate(player, source, clickAction);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCratePlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (this.manager.isCrate(item)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCrateAnvilStop(PrepareAnvilEvent event) {
        AnvilInventory inventory = event.getInventory();
        ItemStack first = inventory.getItem(0);
        ItemStack second = inventory.getItem(1);

        if ((first != null && this.manager.isCrate(first)) || (second != null && this.manager.isCrate(second))) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCrateCraftStop(CraftItemEvent event) {
        CraftingInventory inventory = event.getInventory();
        if (Stream.of(inventory.getMatrix()).anyMatch(item -> item != null && this.manager.isCrate(item))) {
            event.setCancelled(true);
        }
    }
}
