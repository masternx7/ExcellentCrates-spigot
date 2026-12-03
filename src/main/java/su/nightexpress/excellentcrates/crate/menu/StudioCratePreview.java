package su.nightexpress.excellentcrates.crate.menu;

import ai.resourcepack.dialogs.api.ClickContext;
import ai.resourcepack.dialogs.api.DialogContainer;
import ai.resourcepack.dialogs.api.DialogEngine;
import ai.resourcepack.dialogs.api.DialogEngineAPI;
import ai.resourcepack.dialogs.api.event.DialogCloseEvent;
import ai.resourcepack.dialogs.api.event.DialogOpenEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.api.crate.Reward;
import su.nightexpress.excellentcrates.config.Config;
import su.nightexpress.excellentcrates.crate.CrateManager;
import su.nightexpress.excellentcrates.crate.impl.Crate;
import su.nightexpress.excellentcrates.crate.impl.CrateSource;
import su.nightexpress.nightcore.util.text.night.NightMessage;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class StudioCratePreview implements Listener {

    private static final String ID = "menu2:crate";
    private static final String PAGE = "main";
    private static final String TICKET = "_ec_preview_ticket";
    private static final int CARDS = 21;

    private final CratesPlugin plugin;
    private final CrateManager manager;
    private final DialogEngineAPI dialogs;
    private final Map<UUID, Preview> previews = new ConcurrentHashMap<>();

    public StudioCratePreview(CratesPlugin plugin, CrateManager manager) {
        this.plugin = plugin;
        this.manager = manager;
        this.dialogs = DialogEngine.api();
    }

    public void register() {
        for (int index = 0; index < CARDS; index++) {
            int slot = index;
            boolean registered = dialogs.registerContainer(plugin, "ec_reward_" + index, new DialogContainer() {
                @Override
                public Inventory inventory(Player player) {
                    Preview preview = previews.get(player.getUniqueId());
                    return preview == null ? null : preview.icons[slot];
                }

                @Override
                public boolean mayTake(Player player, int slot, ItemStack stack) {
                    return false;
                }

                @Override
                public boolean mayPlace(Player player, int slot, ItemStack stack) {
                    return false;
                }
            });
            if (!registered) throw new IllegalStateException("Could not register crate preview reward " + index);
        }
        dialogs.registerAction(plugin, "excellentcrates:preview", this::click);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    public boolean show(Player player, CrateSource source, PreviewMenu menu) {
        if (!player.isOnline() || !DialogEngine.isEnabled() || !dialogs.hasPage(ID, PAGE)
            || !dialogs.canOpen(player, ID) || menu.getRewardSlotCount() == 0) {
            return false;
        }

        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            player.closeInventory();
        }
        UUID playerId = player.getUniqueId();
        Preview next = new Preview(source, menu);
        Preview previous = previews.put(playerId, next);
        if (dialogs.openPage(player, ID, PAGE, Map.of(TICKET, next.ticket))) {
            return true;
        }
        if (previous == null) previews.remove(playerId, next);
        else previews.replace(playerId, next, previous);
        return false;
    }

    @EventHandler(ignoreCancelled = true)
    public void onOpen(DialogOpenEvent event) {
        if (!ID.equals(event.getDialogId())) return;
        Player player = event.getPlayer();
        Map<String, String> values = event.values();
        Preview preview = previews.get(player.getUniqueId());
        if (preview == null || !preview.ticket.equals(values.get(TICKET))) {
            event.setCancelled(true);
            return;
        }

        Crate crate = preview.source.getCrate();
        List<Reward> rewards = preview.menu.getPreviewRewards(player, crate);
        int pageSize = Math.min(CARDS, preview.menu.getRewardSlotCount());
        int pages = Math.max(1, Math.ceilDiv(rewards.size(), pageSize));
        preview.page = Math.clamp(preview.page, 0, pages - 1);
        int first = preview.page * pageSize;

        String title = NightMessage.stripTags(preview.menu.getPreviewTitle(crate));
        title = ChatColor.stripColor(ChatColor.translateAlternateColorCodes('&', title)).strip();
        if (title.length() > 40 && title.codePointCount(0, title.length()) > 40) {
            title = title.substring(0, title.offsetByCodePoints(0, 37)) + "...";
        }
        values.put("ec_title", dialogs.escape(title));
        values.put("ec_count", String.valueOf(rewards.size()));
        values.put("ec_page", (preview.page + 1) + " / " + pages);
        values.put("ec_previous", Boolean.toString(preview.page > 0));
        values.put("ec_next", Boolean.toString(preview.page + 1 < pages));
        values.put("ec_has_rewards", Boolean.toString(!rewards.isEmpty()));
        values.put("ec_has_milestones", Boolean.toString(Config.isMilestonesEnabled() && crate.hasMilestones()));

        for (int slot = 0; slot < CARDS; slot++) {
            int index = first + slot;
            boolean present = slot < pageSize && index < rewards.size();
            values.put("ec_reward_present_" + slot, Boolean.toString(present));
            if (!present) {
                preview.icons[slot] = null;
                continue;
            }
            if (preview.icons[slot] == null) preview.icons[slot] = Bukkit.createInventory(null, 9);
            ItemStack item = preview.menu.createRewardItem(player, crate, rewards.get(index)).getItemStack();
            preview.icons[slot].setItem(0, item);
        }
    }

    private void click(ClickContext context, String action) {
        if (!ID.equals(context.dialogId())) return;
        Player player = context.viewer();
        Preview preview = previews.get(player.getUniqueId());
        if (preview == null || !preview.ticket.equals(context.get(TICKET))) return;

        switch (action) {
            case "previous" -> {
                if (preview.page > 0) preview.page--;
                context.refresh();
            }
            case "next" -> {
                preview.page++;
                context.refresh();
            }
            case "milestones" -> {
                if (!Config.isMilestonesEnabled() || !preview.source.getCrate().hasMilestones()) return;
                context.close();
                plugin.nextTick(player, () -> manager.openMilestones(player, preview.source));
            }
        }
    }

    @EventHandler
    public void onClose(DialogCloseEvent event) {
        if (!ID.equals(event.getDialogId())) return;
        UUID playerId = event.getPlayer().getUniqueId();
        Preview preview = previews.get(playerId);
        if (preview != null && preview.ticket.equals(event.getValues().get(TICKET))) {
            previews.remove(playerId, preview);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        previews.remove(event.getPlayer().getUniqueId());
    }

    public void shutdown() {
        HandlerList.unregisterAll(this);
        previews.forEach((playerId, preview) -> {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null) {
                plugin.nextTick(player, () -> {
                    if (DialogEngine.isEnabled() && preview.ticket.equals(dialogs.values(player).get(TICKET))) {
                        dialogs.close(player);
                    }
                });
            }
        });
        previews.clear();
        if (DialogEngine.isEnabled()) dialogs.unregister(plugin);
    }

    private static final class Preview {
        final String ticket = UUID.randomUUID().toString();
        final CrateSource source;
        final PreviewMenu menu;
        final Inventory[] icons = new Inventory[CARDS];
        int page;

        Preview(CrateSource source, PreviewMenu menu) {
            this.source = source;
            this.menu = menu;
        }
    }
}
