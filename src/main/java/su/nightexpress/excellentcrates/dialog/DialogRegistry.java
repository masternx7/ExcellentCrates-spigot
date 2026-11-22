package su.nightexpress.excellentcrates.dialog;

import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import su.nightexpress.excellentcrates.CratesPlugin;
import su.nightexpress.nightcore.bridge.dialog.DialogKeys;
import su.nightexpress.nightcore.bridge.dialog.response.DialogClickResult;
import su.nightexpress.nightcore.bridge.dialog.response.DialogResponseHandler;
import su.nightexpress.nightcore.bridge.dialog.wrap.WrappedDialog;
import su.nightexpress.nightcore.bridge.dialog.wrap.action.WrappedDialogCustomAction;
import su.nightexpress.nightcore.bridge.dialog.wrap.button.WrappedActionButton;
import su.nightexpress.nightcore.bridge.dialog.wrap.type.WrappedMultiActionType;
import su.nightexpress.nightcore.bridge.dialog.wrap.type.WrappedNoticeType;
import su.nightexpress.nightcore.bridge.registry.NightRegistry;
import su.nightexpress.nightcore.ui.dialog.DialogUser;
import su.nightexpress.nightcore.util.bridge.Software;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

public class DialogRegistry {

    private final CratesPlugin                           plugin;
    private final NightRegistry<DialogKey<?>, Dialog<?>> backendRegistry;
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    public DialogRegistry(@NotNull CratesPlugin plugin) {
        this.plugin = plugin;
        this.backendRegistry = new NightRegistry<>();
    }

    public void clear() {
        this.sessions.values().forEach(session -> {
            DialogUser user = session.user();
            this.plugin.onEntityThread(user.getPlayer(), user::close);
        });
        this.sessions.clear();
        this.backendRegistry.clear();
    }

    public void remove(@NotNull Player player) {
        this.sessions.remove(player.getUniqueId());
    }

    public void handleClick(@NotNull DialogClickResult click) {
        if (!DialogKeys.isRightNamespace(click.getIdentifier())) return;
        String id = click.getIdentifier().getKey();
        if (!id.startsWith("excellentcrates/")) return;

        Player player = click.getPlayer();
        this.plugin.onEntityThread(player, () -> {
            Session session = this.sessions.get(player.getUniqueId());
            if (session == null || !id.startsWith(session.prefix())) return;
            if (!this.sessions.remove(player.getUniqueId(), session)) return;

            DialogUser user = session.user();
            DialogResponseHandler handler = user.getDialog().responseHandlers().get(id.substring(session.prefix().length()));
            if (handler != null) handler.handle(user, click.getIdentifier(), click.getNbtHolder());
        });
    }

    public <T> void register(@NotNull DialogKey<T> key, @NotNull Supplier<Dialog<T>> supplier) {
        this.register(key, supplier.get());
    }

    public <T> void register(@NotNull DialogKey<T> key, @NotNull Dialog<T> dialog) {
        this.backendRegistry.register(key, dialog);
        this.plugin.injectLang(dialog);
    }

    @SuppressWarnings("unchecked")
    public <T> boolean show(@NotNull Player player, @NotNull DialogKey<T> key, @NotNull T data, @Nullable Runnable callback) {
        Dialog<T> dialog = (Dialog<T>) this.backendRegistry.byKey(key);

        if (dialog == null) {
            this.plugin.warn("Dialog '%s' not found or disabled.".formatted(key.id()));
            return false;
        }

        this.plugin.onEntityThread(player, () -> dialog.show(player, data, callback));
        return true;
    }

    public void show(@NotNull Player player, @NotNull WrappedDialog dialog, @Nullable Runnable callback) {
        this.plugin.onEntityThread(player, () -> {
            if (this.plugin.getCrateDialogs() != this) return;
            String prefix = "excellentcrates/" + UUID.randomUUID() + "/";
            var type = switch (dialog.type()) {
                case WrappedMultiActionType multi -> new WrappedMultiActionType(
                    multi.actions().stream().map(button -> identify(button, prefix)).toList(),
                    identify(multi.exitAction(), prefix), multi.columns());
                case WrappedNoticeType notice -> new WrappedNoticeType(identify(notice.action(), prefix));
                default -> dialog.type();
            };

            DialogUser user = new DialogUser(player, dialog, callback);
            this.sessions.put(player.getUniqueId(), new Session(prefix, user));
            Software.get().showDialog(player, new WrappedDialog(dialog.base(), type, dialog.responseHandlers()));
        });
    }

    private static WrappedActionButton identify(@Nullable WrappedActionButton button, @NotNull String prefix) {
        if (button == null || !(button.action() instanceof WrappedDialogCustomAction action)) return button;
        return new WrappedActionButton(button.label(), button.tooltip(), button.width(),
            new WrappedDialogCustomAction(prefix + action.id(), action.nbt()));
    }

    private record Session(String prefix, DialogUser user) {}
}
