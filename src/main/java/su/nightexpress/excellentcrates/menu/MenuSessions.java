package su.nightexpress.excellentcrates.menu;

import com.github.Anon8281.universalScheduler.scheduling.tasks.MyScheduledTask;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.nightcore.core.CoreConfig;
import su.nightexpress.nightcore.ui.menu.Menu;
import su.nightexpress.nightcore.ui.menu.MenuViewer;
import su.nightexpress.nightcore.ui.menu.click.ClickResult;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public final class MenuSessions implements Listener {

    private final CratesPlugin plugin;
    private final Map<UUID, MenuViewer> viewers = new ConcurrentHashMap<>();
    private MyScheduledTask refreshTask;
    private volatile boolean acceptingViews;
    private int pendingOpens;

    public MenuSessions(@NotNull CratesPlugin plugin) {
        this.plugin = plugin;
    }

    public synchronized void start() {
        this.plugin.getServer().getPluginManager().registerEvents(this, this.plugin);
        this.refreshTask = this.plugin.getTaskScheduler().runTaskTimer(() ->
            this.viewers.values().stream().map(MenuViewer::getMenu).distinct().forEach(Menu::tick), 1L, 1L);
        this.acceptingViews = true;
    }

    public synchronized void stopAcceptingViews() {
        this.acceptingViews = false;
        if (this.refreshTask != null) {
            this.refreshTask.cancel();
            this.refreshTask = null;
        }
    }

    synchronized boolean beginOpen() {
        if (!this.acceptingViews) return false;
        this.pendingOpens++;
        return true;
    }

    synchronized void endOpen() {
        this.pendingOpens--;
    }

    public synchronized boolean hasPendingOpens() {
        return this.pendingOpens > 0;
    }

    public boolean hasViewers() {
        return !this.viewers.isEmpty();
    }

    public void closeViewers() {
        this.viewers.values().forEach(viewer -> viewer.getMenu().close(viewer.getPlayer()));
    }

    @Nullable
    public MenuViewer getViewer(@NotNull Player player) {
        return this.viewers.get(player.getUniqueId());
    }

    @NotNull
    public Set<MenuViewer> getViewers(@NotNull Menu menu) {
        return this.viewers.values().stream().filter(viewer -> viewer.isMenu(menu)).collect(Collectors.toSet());
    }

    public void assign(@NotNull MenuViewer viewer) {
        this.viewers.put(viewer.getPlayer().getUniqueId(), viewer);
    }

    public void remove(@NotNull MenuViewer viewer) {
        this.viewers.remove(viewer.getPlayer().getUniqueId(), viewer);
    }

    static boolean sameInventory(@Nullable InventoryView expected, @NotNull InventoryView actual) {
        return expected != null && (expected == actual || expected.getTopInventory().equals(actual.getTopInventory()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(@NotNull InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        MenuViewer viewer = this.getViewer(player);
        if (viewer == null || !sameInventory(viewer.getView(), event.getView())) return;
        if (!this.acceptingViews || !viewer.canClickAgain(CoreConfig.MENU_CLICK_COOLDOWN.get())) {
            event.setCancelled(true);
            return;
        }

        int slot = event.getRawSlot();
        ClickResult result = new ClickResult(slot, event.getCurrentItem(), slot >= 0 && slot < event.getInventory().getSize());
        viewer.getMenu().onClick(viewer, result, event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(@NotNull InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        MenuViewer viewer = this.getViewer(player);
        if (viewer == null || !sameInventory(viewer.getView(), event.getView())) return;
        if (!this.acceptingViews) event.setCancelled(true);
        else viewer.getMenu().onDrag(viewer, event);
    }

    @EventHandler
    public void onClose(@NotNull InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        MenuViewer viewer = this.getViewer(player);
        if (viewer != null && sameInventory(viewer.getView(), event.getView())) viewer.getMenu().onClose(viewer, event);
    }

    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        MenuViewer viewer = this.getViewer(event.getPlayer());
        if (viewer != null) viewer.getMenu().close(event.getPlayer());
        var dialogs = this.plugin.getCrateDialogs();
        if (dialogs != null) dialogs.remove(event.getPlayer());
    }
}
