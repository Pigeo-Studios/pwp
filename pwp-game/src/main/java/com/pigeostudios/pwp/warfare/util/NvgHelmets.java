package com.pigeostudios.pwp.warfare.util;

import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * ПНВ-шлемы WRB-Armor ({@code warbornrenewed}): очки опускаются своей клавишей мода ({@code nvg_toggle}), состояние —
 * NBT шлема {@code nvg_down} (и {@code helmet_top_open} — забрало поднято, шейдер не рисуется). ПНВ мода — только
 * клиентский пост-шейдер, без правил: их накладывает {@code LayerSkyService} (сервер опускает/поднимает очки по слою).
 * Без зависимости от мода: id шлемов и ключи NBT — из его jar 0.4.1; обновил WRB — сверь список.
 *
 * <p>Картинку в шлеме рисует ПНВ PWP по профилю прибора ({@code NvgDevice}), шейдер мода выключает
 * {@code WrbVisionShaderMixin}; клавишу мода — {@code WrbNvgKeyMixin} (запрос на сервер вместо своих очков).
 */
public final class NvgHelmets {
    /** Шлемы с ПНВ-шейдером ({@code WarbornArmorSets}, поле {@code nvgShader}). */
    public static final Set<String> IDS = Set.of(
            "warbornrenewed:gpngv-nato-wood",
            "warbornrenewed:gpngv-nato-desert",
            "warbornrenewed:ratnik-10t-wood",
            "warbornrenewed:ratnik-10t-desert",
            "warbornrenewed:6b47-fc-b2200-sso",
            "warbornrenewed:opscore-fc-b2200-voevoda");

    /**
     * Миксин на шейдер WRB сработал (его проверку «ПНВ активен» мод зовёт каждый кадр). Пока false — WRB обновили и
     * миксин не встал: в опущенных очках рисует шейдер мода, наш прибор молчит, чтобы не было двух картинок.
     */
    public static volatile boolean wrbShaderSuppressed;

    private static final String DOWN = "nvg_down";
    private static final String TOP_OPEN = "helmet_top_open";

    private NvgHelmets() {}

    /** Шлем с ПНВ на голове или {@link ItemStack#EMPTY}. */
    public static ItemStack worn(Player p) {
        ItemStack head = p.getItemBySlot(EquipmentSlot.HEAD);
        if (head.isEmpty()) return ItemStack.EMPTY;
        var key = ForgeRegistries.ITEMS.getKey(head.getItem());
        return key != null && IDS.contains(key.toString()) ? head : ItemStack.EMPTY;
    }

    /** id ПНВ-шлема на голове ({@code warbornrenewed:gpngv-nato-wood}) или null. */
    public static String wornId(Player p) {
        ItemStack h = worn(p);
        if (h.isEmpty()) return null;
        var key = ForgeRegistries.ITEMS.getKey(h.getItem());
        return key == null ? null : key.toString();
    }

    /** Очки опущены и видны (забрало не поднято). */
    public static boolean down(ItemStack helmet) {
        CompoundTag t = helmet.getTag();
        return t != null && t.getBoolean(DOWN) && !t.getBoolean(TOP_OPEN);
    }

    /** Опустить/поднять очки (на сервере — уходит клиенту обычной синхронизацией слота брони). */
    public static void setDown(ItemStack helmet, boolean down) {
        if (helmet.isEmpty()) return;
        helmet.getOrCreateTag().putBoolean(DOWN, down);
        if (down) helmet.getOrCreateTag().putBoolean(TOP_OPEN, false);
    }
}
