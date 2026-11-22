package su.nightexpress.excellentcrates.menu;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.MenuType;
import org.jetbrains.annotations.NotNull;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.nightcore.locale.entry.IconLocale;
import su.nightexpress.nightcore.ui.menu.MenuViewer;
import su.nightexpress.nightcore.ui.menu.data.LinkHandler;
import su.nightexpress.nightcore.ui.menu.item.ItemHandler;
import su.nightexpress.nightcore.ui.menu.item.MenuItem;
import su.nightexpress.nightcore.util.bukkit.NightItem;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public abstract class LinkedCrateMenu<T> extends CrateMenu {

    private final Map<UUID, T> links = new ConcurrentHashMap<>();

    protected LinkedCrateMenu(@NotNull CratesPlugin plugin, @NotNull MenuType type, @NotNull String title) {
        super(plugin, type, title);
    }

    public boolean open(@NotNull Player player, @NotNull T link) {
        return this.open(player, link, viewer -> {});
    }

    public boolean open(@NotNull Player player, @NotNull T link, @NotNull Consumer<MenuViewer> prepare) {
        this.plugin.nextTick(player, () -> {
            if (!this.canOpenLink(link)) return;
            this.openForViewer(player, viewer -> {
                this.links.put(player.getUniqueId(), link);
                prepare.accept(viewer);
            });
        });
        return true;
    }

    protected boolean canOpenLink(@NotNull T link) {
        return true;
    }

    public T getLink(@NotNull MenuViewer viewer) {
        return this.getLink(viewer.getPlayer());
    }

    public T getLink(@NotNull Player player) {
        return this.links.get(player.getUniqueId());
    }

    @Override
    protected void onClose(@NotNull MenuViewer viewer) {
        this.links.remove(viewer.getPlayer().getUniqueId());
        super.onClose(viewer);
    }

    protected void addItem(@NotNull Material material, @NotNull IconLocale locale, int slot, @NotNull LinkHandler<T> handler) {
        this.addItem(NightItem.fromType(material).localized(locale).hideAllComponents().toMenuItem()
            .setPriority(MenuItem.HIGH_PRIORITY)
            .setSlots(slot)
            .setHandler(ItemHandler.forClick((viewer, event) -> handler.handle(viewer, event, this.getLink(viewer))))
        );
    }
}
