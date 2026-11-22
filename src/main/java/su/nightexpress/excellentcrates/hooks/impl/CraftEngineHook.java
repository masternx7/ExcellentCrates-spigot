package su.nightexpress.excellentcrates.hooks.impl;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.excellentcrates.crate.CrateManager;
import su.nightexpress.excellentcrates.hooks.HookId;

import java.lang.reflect.Method;

/**
 * Soft hook for CraftEngine furniture.
 * <p>
 * CraftEngine handles furniture interactions on the network level and fires its own events before the vanilla
 * interaction is processed. Cancelling these events prevents a linked furniture from running its own behavior or
 * from being destroyed by a left click. The actual crate interaction is still handled by the regular entity
 * listeners, because CraftEngine rewrites hitbox clicks to the furniture meta entity.
 */
public final class CraftEngineHook implements Listener {

    private static final String PLUGIN_NAME    = HookId.CRAFT_ENGINE;
    private static final String API_CLASS      = "net.momirealms.craftengine.bukkit.api.CraftEngineFurniture";
    private static final String INTERACT_EVENT = "net.momirealms.craftengine.bukkit.api.event.FurnitureInteractEvent";
    private static final String HIT_EVENT      = "net.momirealms.craftengine.bukkit.api.event.FurnitureHitEvent";
    private static final String BREAK_EVENT    = "net.momirealms.craftengine.bukkit.api.event.FurnitureBreakEvent";

    private final CrateManager manager;
    private final Method       furnitureEntityMethod;
    private final Method       furnitureByMetaEntityMethod;
    private final Method       furnitureByColliderMethod;
    private final Method       furnitureBySeatMethod;

    private CraftEngineHook(@NotNull CrateManager manager,
                            @NotNull Method furnitureEntityMethod,
                            @NotNull Method furnitureByMetaEntityMethod,
                            @NotNull Method furnitureByColliderMethod,
                            @NotNull Method furnitureBySeatMethod) {
        this.manager = manager;
        this.furnitureEntityMethod = furnitureEntityMethod;
        this.furnitureByMetaEntityMethod = furnitureByMetaEntityMethod;
        this.furnitureByColliderMethod = furnitureByColliderMethod;
        this.furnitureBySeatMethod = furnitureBySeatMethod;
    }

    @Nullable
    public static CraftEngineHook setup(@NotNull CratesPlugin plugin, @NotNull CrateManager manager) {
        Plugin craftEngine = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
        if (craftEngine == null) return null;

        try {
            ClassLoader loader = craftEngine.getClass().getClassLoader();
            Class<? extends Event> interactClass = loadEvent(loader, INTERACT_EVENT);
            Class<? extends Event> hitClass = loadEvent(loader, HIT_EVENT);
            if (interactClass == null || hitClass == null) return null;

            Class<? extends Event> breakClass = loadEvent(loader, BREAK_EVENT);
            Class<?> apiClass = Class.forName(API_CLASS, false, loader);

            Method interactFurnitureMethod = interactClass.getMethod("furniture");
            Method hitFurnitureMethod = hitClass.getMethod("furniture");
            Method furnitureEntityMethod = interactFurnitureMethod.getReturnType().getMethod("getBukkitEntity");

            Method furnitureByMetaEntityMethod = apiClass.getMethod("getLoadedFurnitureByMetaEntity", Entity.class);
            Method furnitureByColliderMethod = apiClass.getMethod("getLoadedFurnitureByCollider", Entity.class);
            Method furnitureBySeatMethod = apiClass.getMethod("getLoadedFurnitureBySeat", Entity.class);

            CraftEngineHook hook = new CraftEngineHook(manager,
                furnitureEntityMethod,
                furnitureByMetaEntityMethod,
                furnitureByColliderMethod,
                furnitureBySeatMethod
            );

            Bukkit.getPluginManager().registerEvent(interactClass, hook, EventPriority.HIGH,
                (listener, event) -> hook.handle(event, interactFurnitureMethod), plugin);
            Bukkit.getPluginManager().registerEvent(hitClass, hook, EventPriority.HIGH,
                (listener, event) -> hook.handle(event, hitFurnitureMethod), plugin);

            if (breakClass != null) {
                Method breakFurnitureMethod = breakClass.getMethod("furniture");
                Bukkit.getPluginManager().registerEvent(breakClass, hook, EventPriority.HIGH,
                    (listener, event) -> hook.handle(event, breakFurnitureMethod), plugin);
            }

            plugin.info("Enabled CraftEngine furniture support.");
            return hook;
        }
        catch (Exception | LinkageError exception) {
            plugin.warn("Unable to hook into CraftEngine: " + exception.getMessage());
            return null;
        }
    }

    @Nullable
    private static Class<? extends Event> loadEvent(@NotNull ClassLoader loader, @NotNull String name) {
        try {
            return Class.forName(name, false, loader).asSubclass(Event.class);
        }
        catch (ClassNotFoundException | ClassCastException exception) {
            return null;
        }
    }

    /**
     * Resolves the actual furniture base entity from a CraftEngine meta entity, collider or seat.
     */
    @Nullable
    public Entity resolveFurniture(@NotNull Entity entity) {
        try {
            Object furniture = this.furnitureByMetaEntityMethod.invoke(null, entity);
            if (furniture == null) furniture = this.furnitureByColliderMethod.invoke(null, entity);
            if (furniture == null) furniture = this.furnitureBySeatMethod.invoke(null, entity);
            if (furniture == null) return null;

            return (Entity) this.furnitureEntityMethod.invoke(furniture);
        }
        catch (ReflectiveOperationException | RuntimeException exception) {
            return null;
        }
    }

    private void handle(@NotNull Event event, @NotNull Method furnitureMethod) {
        if (!(event instanceof PlayerEvent playerEvent) || !(event instanceof Cancellable cancellable)) return;

        Entity furnitureEntity = this.getEventFurnitureEntity(event, furnitureMethod);
        if (furnitureEntity == null) return;

        Player player = playerEvent.getPlayer();
        String linkId = this.manager.getLinkToolCrateId(player.getInventory().getItemInMainHand());
        if (linkId == null && this.manager.getCrateByEntity(furnitureEntity.getUniqueId()) == null) return;

        // Don't let CraftEngine run furniture actions or break the furniture when it is used as a crate.
        cancellable.setCancelled(true);
    }

    @Nullable
    private Entity getEventFurnitureEntity(@NotNull Event event, @NotNull Method furnitureMethod) {
        try {
            Object furniture = furnitureMethod.invoke(event);
            if (furniture == null) return null;
            return (Entity) this.furnitureEntityMethod.invoke(furniture);
        }
        catch (ReflectiveOperationException | RuntimeException exception) {
            return null;
        }
    }

    public void close() {
        HandlerList.unregisterAll(this);
    }
}
