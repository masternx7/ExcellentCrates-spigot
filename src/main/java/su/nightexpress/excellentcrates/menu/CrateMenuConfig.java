package su.nightexpress.excellentcrates.menu;

import org.jetbrains.annotations.NotNull;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.Placeholders;
import su.nightexpress.nightcore.config.FileConfig;
import su.nightexpress.nightcore.ui.menu.data.ConfigBased;
import su.nightexpress.nightcore.ui.menu.data.MenuLoader;
import su.nightexpress.nightcore.ui.menu.click.ClickKey;
import su.nightexpress.nightcore.ui.menu.item.ItemHandler;
import su.nightexpress.nightcore.ui.menu.item.MenuItem;
import su.nightexpress.nightcore.util.Enums;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public interface CrateMenuConfig extends ConfigBased {

    default void load(@NotNull CratesPlugin plugin, @NotNull FileConfig config) {
        if (!CratesPlugin.isRegionThreaded()) {
            this.load(config);
            return;
        }

        MenuLoader loader = new MenuLoader(this, config) {
            @Override
            @NotNull
            protected MenuItem readItem(@NotNull String path) {
                MenuItem item = super.readItem(path);
                String commandPath = path + ".Click_Commands";
                ItemHandler handler = item.getHandler();
                String type = config.getString(path + ".Type", Placeholders.DEFAULT);
                if (handler == null || handler.getName().equalsIgnoreCase(type) || !config.contains(commandPath)) return item;

                Map<ClickKey, List<String>> commands = new EnumMap<>(ClickKey.class);
                for (String key : config.getSection(commandPath)) {
                    ClickKey click = Enums.get(key, ClickKey.class);
                    if (click != null) commands.put(click, config.getStringList(commandPath + "." + key));
                }

                ItemHandler commandHandler = ItemHandler.forClick((viewer, event) -> {
                    List<String> selected = commands.get(ClickKey.from(event));
                    if (selected != null) plugin.dispatchCrateCommands(viewer.getPlayer(), selected);
                });
                return new MenuItem(item.getItem(), item.getPriority(), item.getSlots(), commandHandler);
            }
        };
        loader.loadSettings();
        this.loadConfiguration(config, loader);
        loader.loadItems();
        loader.loadComments();
        config.saveChanges();
    }
}
