package su.nightexpress.excellentcrates.menu;

import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.nightcore.event.MenuOpenEvent;
import su.nightexpress.nightcore.ui.menu.MenuViewer;
import su.nightexpress.nightcore.ui.menu.click.ClickResult;
import su.nightexpress.nightcore.ui.menu.item.ItemHandler;
import su.nightexpress.nightcore.ui.menu.item.MenuItem;
import su.nightexpress.nightcore.ui.menu.type.AbstractMenu;
import su.nightexpress.nightcore.util.Placeholders;
import su.nightexpress.nightcore.util.bridge.Software;
import su.nightexpress.nightcore.util.bukkit.NightItem;
import su.nightexpress.nightcore.util.text.night.NightMessage;

import java.util.Set;
import java.util.function.Consumer;

public abstract class CrateMenu extends AbstractMenu<CratesPlugin> {

    private final ThreadLocal<Player> clickingPlayer = new ThreadLocal<>();
    private volatile boolean disposed;

    protected CrateMenu(@NotNull CratesPlugin plugin, @NotNull MenuType type, @NotNull String title) {
        super(plugin, type, title);
    }

    public boolean open(@NotNull Player player) {
        return this.open(player, viewer -> {});
    }

    @Override
    protected boolean open(@NotNull Player player, @NotNull Consumer<MenuViewer> prepare) {
        if (this.disposed) return false;
        this.plugin.nextTick(player, () -> this.openForViewer(player, prepare));
        return true;
    }

    protected final void openForViewer(@NotNull Player player, @NotNull Consumer<MenuViewer> prepare) {
        MenuSessions sessions = this.plugin.getMenuSessions();
        if (this.disposed || !sessions.beginOpen()) return;
        try {
            this.renderForViewer(player, prepare);
        }
        finally {
            sessions.endOpen();
        }
    }

    private void renderForViewer(@NotNull Player player, @NotNull Consumer<MenuViewer> prepare) {
        if (!this.canOpen(player)) {
            this.close(player);
            return;
        }
        MenuOpenEvent event = new MenuOpenEvent(player, this);
        this.plugin.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            this.close(player);
            return;
        }

        MenuViewer viewer = this.getViewer(player);
        if (viewer == null) viewer = new MenuViewer(this, player);
        viewer.removeItems();
        prepare.accept(viewer);

        InventoryView view = viewer.getView();
        if (view == null || viewer.isRebuildMenu()) {
            String title = this.getTitle(viewer);
            // Titles must always support PlaceholderAPI, even when it's disabled for menu items.
            title = Placeholders.forPlayerWithPAPI(player).apply(title);
            InventoryView previous = view;
            view = Software.get().createView(this.getMenuType(), NightMessage.parse(title), player);
            viewer.assignInventory(view);
            this.populate(viewer, view);
            player.openInventory(view);
            InventoryView opened = player.getOpenInventory();
            if (!MenuSessions.sameInventory(view, opened)) {
                if (MenuSessions.sameInventory(previous, opened)) viewer.assignInventory(opened);
                else this.onClose(viewer);
                return;
            }
            viewer.assignInventory(opened);
            viewer.setRebuildMenu(false);
            view = opened;
        }
        else {
            view.getTopInventory().clear();
            this.populate(viewer, view);
        }

        this.plugin.getMenuSessions().assign(viewer);
        this.onReady(viewer, view.getTopInventory());
    }

    private void populate(@NotNull MenuViewer viewer, @NotNull InventoryView view) {
        Player player = viewer.getPlayer();
        this.onPrepare(viewer, view);
        Inventory inventory = view.getTopInventory();
        for (MenuItem menuItem : this.getItems(viewer)) {
            NightItem item = menuItem.getItem().copy();
            if (this.isApplyPlaceholderAPI()) item.replacement(replacer -> replacer.replacePlaceholderAPI(player));
            ItemHandler handler = menuItem.getHandler();
            if (handler != null && handler.getOptions() != null) handler.getOptions().modifyDisplay(viewer, item);
            this.onItemPrepare(viewer, menuItem, item);
            ItemStack stack = item.getItemStack();
            for (int slot : menuItem.getSlots()) {
                if (slot >= 0 && slot < inventory.getSize()) inventory.setItem(slot, stack);
            }
        }
    }

    @Override
    public void flush(@NotNull Player player, @NotNull Consumer<MenuViewer> prepare) {
        MenuViewer current = this.getViewer(player);
        if (current == null) return;
        this.plugin.nextTick(player, () -> {
            if (this.getViewer(player) == current) this.openForViewer(player, prepare);
        });
    }

    @Override
    public void onClick(@NotNull MenuViewer viewer, @NotNull ClickResult result, @NotNull InventoryClickEvent event) {
        this.clickingPlayer.set(viewer.getPlayer());
        try {
            super.onClick(viewer, result, event);
        }
        finally {
            this.clickingPlayer.remove();
        }
    }

    @Override
    public void runNextTick(@NotNull Runnable action) {
        Player player = this.clickingPlayer.get();
        if (player != null) this.plugin.nextTick(player, action);
        else this.plugin.getTaskScheduler().runTask(action);
    }

    @Override
    @NotNull
    public Set<MenuViewer> getViewers() {
        return this.plugin.getMenuSessions().getViewers(this);
    }

    @Override
    @Nullable
    public MenuViewer getViewer(@NotNull Player player) {
        MenuViewer viewer = this.plugin.getMenuSessions().getViewer(player);
        return viewer != null && viewer.isMenu(this) ? viewer : null;
    }

    @Override
    public void clear() {
        this.disposed = true;
        this.close();
    }

    @Override
    public void close() {
        this.getViewers().forEach(viewer -> this.close(viewer.getPlayer()));
    }

    @Override
    public void close(@NotNull Player player) {
        this.plugin.onEntityThread(player, () -> {
            MenuViewer viewer = this.getViewer(player);
            if (viewer == null) return;
            if (MenuSessions.sameInventory(viewer.getView(), player.getOpenInventory())) player.closeInventory();
            if (this.getViewer(player) == viewer) this.onClose(viewer);
        });
    }

    @Override
    protected void onClose(@NotNull MenuViewer viewer) {
        viewer.removeItems();
        this.plugin.getMenuSessions().remove(viewer);
    }
}
