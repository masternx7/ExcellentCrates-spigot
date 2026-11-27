package su.nightexpress.excellentcrates.util;

import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import su.nightexpress.nightcore.bridge.item.AdaptedItem;
import su.nightexpress.nightcore.config.FileConfig;
import su.nightexpress.nightcore.integration.item.ItemBridge;
import su.nightexpress.nightcore.integration.item.ItemProviderKeys;
import su.nightexpress.nightcore.integration.item.bukkit.BukkitItem;
import su.nightexpress.nightcore.integration.item.codec.AdaptedItemCodec;
import su.nightexpress.nightcore.integration.item.dummy.DummyItem;
import su.nightexpress.nightcore.util.ItemTag;
import su.nightexpress.nightcore.util.Version;

import java.util.Optional;

public class ItemHelper {

    @NotNull
    public static AdaptedItem readOrPlaceholder(@NotNull FileConfig config, @NotNull String path) {
        return read(config, path).orElse(vanilla(CrateUtils.getQuestionStack()));
    }

    @NotNull
    public static Optional<AdaptedItem> read(@NotNull FileConfig config, @NotNull String path) {
        if (!config.contains(path)) return Optional.empty();

        String oldType = config.getString(path + ".Type");
        if ("vanilla".equalsIgnoreCase(oldType)) {
            String itemTag = config.getString(path + ".ItemTag");
            if (itemTag != null) {
                config.remove(path + ".ItemTag");
                write(config, path, new BukkitItem(new ItemTag(itemTag, Version.MC_1_21.getDataVersion())));
            }
            else if (config.contains(path + ".Tag")) {
                ItemTag tag = ItemTag.read(config, path + ".Tag");
                config.remove(path + ".Tag");
                write(config, path, new BukkitItem(tag));
            }
        }
        else if ("custom".equalsIgnoreCase(oldType)) {
            config.set(path + ".Provider", config.getString(path + ".Handler", "null"));
            config.set(path + ".Data.ID", config.getString(path + ".ItemId", "null"));
            config.set(path + ".Data.Amount", config.getInt(path + ".Amount"));
            config.remove(path + ".Handler");
            config.remove(path + ".ItemId");
            config.remove(path + ".Amount");
        }

        if (oldType != null) config.remove(path + ".Type");
        AdaptedItem item = AdaptedItemCodec.read(config, path);
        return item == DummyItem.INSTANCE ? Optional.empty() : Optional.of(item);
    }

    public static void write(@NotNull FileConfig config, @NotNull String path, @NotNull AdaptedItem item) {
        AdaptedItemCodec.write(config, path, item);
    }

    @NotNull
    public static ItemStack toItemStack(@NotNull AdaptedItem item) {
        return item.itemStack().orElseGet(CrateUtils::getQuestionStack);
    }

    public static boolean isVanilla(@NotNull AdaptedItem item) {
        return ItemProviderKeys.BUKKIT.equals(item.getProviderId());
    }

    public static boolean isCustom(@NotNull ItemStack itemStack) {
        try {
            return !ItemBridge.get().isBukkitOnly(itemStack);
        }
        catch (LinkageError exception) {
            // A broken third-party item provider must not break crate editing.
            return false;
        }
    }

    @NotNull
    public static AdaptedItem vanilla(@NotNull ItemStack itemStack) {
        return new BukkitItem(ItemTag.of(itemStack));
    }

    @NotNull
    public static AdaptedItem adapt(@NotNull ItemStack itemStack) {
        try {
            return ItemBridge.get().adapt(itemStack).orElseGet(() -> vanilla(itemStack));
        }
        catch (LinkageError exception) {
            // A broken third-party item provider must not break crate editing.
            return vanilla(itemStack);
        }
    }

    @NotNull
    public static AdaptedItem adapt(@NotNull ItemStack itemStack, boolean allowCustoms) {
        return allowCustoms ? adapt(itemStack) : vanilla(itemStack);
    }
}
