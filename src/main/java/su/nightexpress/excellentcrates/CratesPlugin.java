package su.nightexpress.excellentcrates;

import com.github.Anon8281.universalScheduler.UniversalScheduler;
import com.github.Anon8281.universalScheduler.scheduling.schedulers.TaskScheduler;
import com.github.Anon8281.universalScheduler.scheduling.tasks.MyScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.api.addon.CratesAddon;
import su.nightexpress.excellentcrates.command.BaseCommands;
import su.nightexpress.excellentcrates.config.Config;
import su.nightexpress.excellentcrates.config.Keys;
import su.nightexpress.excellentcrates.config.Lang;
import su.nightexpress.excellentcrates.config.Perms;
import su.nightexpress.excellentcrates.crate.CrateManager;
import su.nightexpress.excellentcrates.crate.cost.type.impl.EcoCostType;
import su.nightexpress.excellentcrates.data.DataHandler;
import su.nightexpress.excellentcrates.data.DataManager;
import su.nightexpress.excellentcrates.dialog.DialogRegistry;
import su.nightexpress.excellentcrates.editor.EditorManager;
import su.nightexpress.excellentcrates.hologram.HologramManager;
import su.nightexpress.excellentcrates.hooks.impl.PlaceholderHook;
import su.nightexpress.excellentcrates.key.KeyManager;
import su.nightexpress.excellentcrates.menu.MenuSessions;
import su.nightexpress.excellentcrates.opening.OpeningManager;
import su.nightexpress.excellentcrates.opening.ProviderRegistry;
import su.nightexpress.excellentcrates.registry.CratesRegistries;
import su.nightexpress.excellentcrates.user.UserManager;
import su.nightexpress.nightcore.NightPlugin;
import su.nightexpress.nightcore.commands.command.NightCommand;
import su.nightexpress.nightcore.config.PluginDetails;
import su.nightexpress.nightcore.core.config.CoreLang;
import su.nightexpress.nightcore.integration.item.ItemBridge;
import su.nightexpress.nightcore.integration.item.ItemBridgeProvider;
import su.nightexpress.nightcore.util.Plugins;
import su.nightexpress.nightcore.util.Players;
import su.nightexpress.nightcore.util.bridge.Software;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

public class CratesPlugin extends NightPlugin {

    private TaskScheduler taskScheduler;
    private volatile Object lifecycle = new Object();
    private boolean reloading;
    private MenuSessions menuSessions;

    @Override
    public void onEnable() {
        this.taskScheduler = UniversalScheduler.getScheduler(this);
        super.onEnable();
    }

    @Override
    public void onDisable() {
        try {
            super.onDisable();
        }
        finally {
            if (this.taskScheduler != null) this.taskScheduler.cancelTasks();
        }
    }

    @NotNull
    public TaskScheduler getTaskScheduler() {
        return this.taskScheduler;
    }

    public static boolean isRegionThreaded() {
        return UniversalScheduler.isFolia || UniversalScheduler.isCanvas;
    }

    public void onEntityThread(@NotNull Entity entity, @NotNull Runnable action) {
        if (this.taskScheduler.isEntityThread(entity)) action.run();
        else if (this.isEnabled()) this.taskScheduler.runTask(entity, this.currentLifecycle(action));
    }

    public void onRegionThread(@NotNull Location location, @NotNull Runnable action) {
        if (this.taskScheduler.isRegionThread(location)) action.run();
        else if (this.isEnabled()) this.taskScheduler.runTask(location, this.currentLifecycle(action));
    }

    public void nextTick(@NotNull Entity entity, @NotNull Runnable action) {
        if (this.isEnabled()) this.taskScheduler.runTaskLater(entity, this.currentLifecycle(action), 1L);
    }

    @NotNull
    public MenuSessions getMenuSessions() {
        return this.menuSessions;
    }

    @NotNull
    private Runnable currentLifecycle(@NotNull Runnable action) {
        Object current = this.lifecycle;
        return () -> {
            if (this.lifecycle == current) action.run();
        };
    }

    @Override
    public void doReload(@NotNull CommandSender sender) {
        if (!isRegionThreaded()) {
            super.doReload(sender);
            return;
        }
        this.requestRegionReload(sender);
    }

    @Override
    public void reload() {
        this.disableNightCoreExcellentCratesProvider();

        if (!isRegionThreaded()) {
            super.reload();
            return;
        }
        this.requestRegionReload(null);
    }

    private void requestRegionReload(@Nullable CommandSender sender) {
        this.taskScheduler.runTask(() -> {
            if (this.reloading) return;
            this.reloading = true;
            this.menuSessions.stopAcceptingViews();
            this.openingManager.stopAcceptingOpenings();
            this.openingManager.getOpenings().forEach(opening -> this.openingManager.stopOpening(opening.getPlayer()));
            this.closeMenusForReload(sender);
        });
    }

    private void closeMenusForReload(@Nullable CommandSender sender) {
        if (this.menuSessions.hasPendingOpens()) {
            this.taskScheduler.runTaskLater(() -> this.closeMenusForReload(sender), 1L);
            return;
        }
        this.menuSessions.closeViewers();
        this.finishReload(sender);
    }

    private void finishReload(@Nullable CommandSender sender) {
        if (this.menuSessions.hasViewers() || !this.openingManager.getOpenings().isEmpty()) {
            this.taskScheduler.runTaskLater(() -> this.finishReload(sender), 1L);
            return;
        }

        try {
            this.disableNightCoreExcellentCratesProvider();
            super.reload();
            if (sender != null) {
                Runnable reply = () -> CoreLang.PLUGIN_RELOADED.withPrefix(this).send(sender);
                if (sender instanceof Player player) this.onEntityThread(player, reply);
                else reply.run();
            }
        }
        finally {
            this.reloading = false;
        }
    }

    public void dispatchCrateCommands(@NotNull Player player, @NotNull List<String> commands) {
        if (commands.isEmpty()) return;
        if (!isRegionThreaded()) {
            Players.dispatchCommands(player, commands);
            return;
        }

        this.onEntityThread(player, () -> {
            var replacePlayer = Placeholders.forPlayerWithPAPI(player);
            for (String command : commands) {
                boolean asPlayer = command.startsWith(Players.PLAYER_COMMAND_PREFIX);
                String raw = asPlayer ? command.substring(Players.PLAYER_COMMAND_PREFIX.length()) : command;
                String resolved = replacePlayer.apply(raw).trim();
                if (resolved.isEmpty()) continue;

                if (asPlayer) this.nextTick(player, () -> Bukkit.dispatchCommand(player, resolved));
                else if (this.isEnabled()) {
                    this.taskScheduler.runTask(this.currentLifecycle(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), resolved)));
                }
            }
        });
    }

    @Nullable
    public MyScheduledTask repeatAsync(@NotNull Runnable action, int seconds) {
        long ticks = seconds * 20L;
        return ticks > 0 ? this.taskScheduler.runTaskTimerAsynchronously(action, ticks, ticks) : null;
    }

    private final List<CratesAddon> addons = new ArrayList<>();

    private DialogRegistry dialogRegistry;

    private DataHandler dataHandler;
    private DataManager dataManager;
    private UserManager userManager;

    private HologramManager hologramManager;
    private OpeningManager  openingManager;
    private KeyManager      keyManager;
    private CrateManager    crateManager;
    private EditorManager   editorManager;

    private CrateLogger crateLogger;

    @Override
    @NotNull
    protected PluginDetails getDefaultDetails() {
        return PluginDetails.create("Crates", new String[]{"crates", "ecrates", "excellentcrates", "crate", "case", "cases"})
            .setConfigClass(Config.class)
            .setPermissionsClass(Perms.class);
    }

    @Override
    protected boolean disableCommandManager() {
        return true;
    }

    @Override
    protected void onStartup() {
        CratesAPI.load(this);
        Keys.load(this);
        this.menuSessions = new MenuSessions(this);
        this.disableNightCoreExcellentCratesProvider();
    }

    private void disableNightCoreExcellentCratesProvider() {
        // NightCore 2.16+ ships a v7 ExcellentCrates item provider. Its API classes do not exist in this v6 build,
        // so ItemBridge would throw NoClassDefFoundError as soon as it tries to inspect an item.
        try {
            if (!ItemBridge.isAvailable()) return;

            ItemBridgeProvider bridge = ItemBridge.get();
            if (bridge.getRegisteredProvider("excellent_crates") == null) return;

            bridge.unregisterProvider("excellent_crates");
            this.info("Disabled NightCore's ExcellentCrates v7 item integration (v6 API is in use).");
        }
        catch (Throwable throwable) {
            this.warn("Could not disable NightCore's ExcellentCrates item integration: " + throwable.getMessage());
        }
    }

    @Override
    protected void addRegistries() {
        this.registerLang(Lang.class);
    }

    @Override
    public void enable() {
        this.crateLogger = new CrateLogger(this);
        this.dialogRegistry = new DialogRegistry(this);
        this.getServer().getPluginManager().registerEvents(
            Software.get().createDialogListener(this.dialogRegistry::handleClick), this);

        ProviderRegistry.load();
        CratesRegistries.load(this);
        CratesRegistries.registerCostType(new EcoCostType(this, this.dialogRegistry));
        this.proceedAddons(CratesAddon::onInit);

        this.dataHandler = new DataHandler(this);
        this.dataHandler.setup();
        this.dataHandler.updateRewardLimits();

        this.dataManager = new DataManager(this);
        this.dataManager.setup();

        this.userManager = new UserManager(this, this.dataHandler);
        this.userManager.setup();

        if (Config.HOLOGRAMS_ENABLED.get()) {
            this.hologramManager = new HologramManager(this);
            this.hologramManager.setup();
        }

        this.openingManager = new OpeningManager(this);
        this.openingManager.setup();

        this.keyManager = new KeyManager(this, this.dialogRegistry);
        this.keyManager.setup();

        this.crateManager = new CrateManager(this, this.dialogRegistry);
        this.crateManager.setup();

        this.editorManager = new EditorManager(this, this.dialogRegistry);
        this.editorManager.setup();

        if (Plugins.hasPlaceholderAPI()) {
            PlaceholderHook.setup(this);
        }



        this.menuSessions.start();
        this.loadCommands();
        this.proceedAddons(CratesAddon::onLoad);
    }

    @Override
    public void disable() {
        if (this.menuSessions != null) this.menuSessions.stopAcceptingViews();
        this.lifecycle = new Object();
        if (this.editorManager != null) this.editorManager.shutdown();
        if (this.openingManager != null) this.openingManager.shutdown();
        if (this.keyManager != null) this.keyManager.shutdown();
        if (this.crateManager != null) this.crateManager.shutdown();
        //if (this.menuManager != null) this.menuManager.shutdown();
        if (this.hologramManager != null) this.hologramManager.shutdown();
        if (this.userManager != null) this.userManager.shutdown();
        if (this.dataManager != null) this.dataManager.shutdown();
        if (this.dataHandler != null) this.dataHandler.shutdown();
        if (this.dialogRegistry != null) this.dialogRegistry.clear();

        if (Plugins.hasPlaceholderAPI()) {
            PlaceholderHook.shutdown();
        }

        CratesRegistries.clear();
        ProviderRegistry.clear();
    }

    @NotNull
    public DialogRegistry getCrateDialogs() {
        return this.dialogRegistry;
    }

    @Override
    protected void onShutdown() {
        super.onShutdown();
        Keys.clear();
        CratesAPI.clear();
    }

    private void loadCommands() {
        this.rootCommand = NightCommand.forPlugin(this, builder -> new BaseCommands(this).load(builder));
    }

    public void registerAddon(@NotNull CratesAddon addon) {
        this.addons.add(addon);
    }

    private void proceedAddons(@NotNull Consumer<CratesAddon> consumer) {
        this.addons.forEach(consumer);
    }

    @NotNull
    public List<CratesAddon> getAddons() {
        return this.addons;
    }

    public boolean hasHolograms() {
        return this.hologramManager != null && this.hologramManager.hasHandler();
    }

    @NotNull
    public Optional<HologramManager> getHologramManager() {
        return Optional.ofNullable(this.hologramManager);
    }

    @NotNull
    public CrateLogger getCrateLogger() {
        return this.crateLogger;
    }

    @NotNull
    public DataHandler getDataHandler() {
        return this.dataHandler;
    }

    @NotNull
    public DataManager getDataManager() {
        return this.dataManager;
    }

    @NotNull
    public UserManager getUserManager() {
        return this.userManager;
    }

    @NotNull
    public OpeningManager getOpeningManager() {
        return this.openingManager;
    }

    @NotNull
    public EditorManager getEditorManager() {
        return this.editorManager;
    }

    @NotNull
    public KeyManager getKeyManager() {
        return this.keyManager;
    }

    @NotNull
    public CrateManager getCrateManager() {
        return this.crateManager;
    }
}
