package ru.lavafrai.uncomplicatedfpv.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

/**
 * Рюкзак РЭБ мода Warborn Renewed в слоте Curios «back». Классы Curios трогаются только после проверки, что оба мода
 * загружены, — без них этот класс не грузится.
 */
public final class WarbornCompat {
    private static Boolean loaded;

    private WarbornCompat() {}

    public static boolean isLoaded() {
        Boolean l = loaded;
        if (l == null) {
            l = ModList.get().isLoaded("warbornrenewed") && ModList.get().isLoaded("curios");
            loaded = l;
        }
        return l;
    }

    public static boolean hasActiveRebBackpack(@NotNull Player player) {
        return isLoaded() && Curios.hasActiveRebBackpack(player);
    }

    private static boolean isActiveRebBackpack(ItemStack stack) {
        ResourceLocation id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id == null
                || !id.getNamespace().equals("warbornrenewed")
                || !id.getPath().startsWith("reb-backpack-")) {
            return false;
        }
        CompoundTag tag = stack.getTag();
        return tag == null || !tag.contains("reb_enabled") || tag.getBoolean("reb_enabled");
    }

    /** Отдельный класс: ссылки на Curios не грузятся, пока мод не найден. */
    private static final class Curios {
        static boolean hasActiveRebBackpack(Player player) {
            return CuriosApi.getCuriosInventory(player)
                    .map(handler -> handler.getStacksHandler("back")
                            .map(slots -> {
                                IDynamicStackHandler stacks = slots.getStacks();
                                for (int i = 0; i < stacks.getSlots(); i++) {
                                    ItemStack stack = stacks.getStackInSlot(i);
                                    if (!stack.isEmpty() && isActiveRebBackpack(stack)) return true;
                                }
                                return false;
                            })
                            .orElse(false))
                    .orElse(false);
        }
    }
}
