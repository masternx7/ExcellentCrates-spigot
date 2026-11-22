package su.nightexpress.excellentcrates.crate.listener;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.jetbrains.annotations.NotNull;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.nightcore.manager.AbstractListener;

public final class EntityAttackListener extends AbstractListener<CratesPlugin> {

    private final CrateListener listener;

    public EntityAttackListener(@NotNull CratesPlugin plugin, @NotNull CrateListener listener) {
        super(plugin);
        this.listener = listener;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAttack(@NotNull PrePlayerAttackEntityEvent event) {
        // Non-attackable entities (display/interaction/furniture hitboxes) are marked as cancelled with willAttack = false.
        // We still want to handle crate previews for them.
        if (event.isCancelled() && event.willAttack()) return;

        Entity entity = event.getAttacked();
        if (entity instanceof Player) return;

        this.listener.onEntityAttack(event.getPlayer(), entity, event);
    }
}
