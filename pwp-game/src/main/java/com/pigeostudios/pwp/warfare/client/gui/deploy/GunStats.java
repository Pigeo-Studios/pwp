package com.pigeostudios.pwp.warfare.client.gui.deploy;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Четыре строки цифр ствола под панелью снаряжения, как у Squad (SQUAD_KIT_MENU.md §2.5): ёмкость магазина, калибр,
 * темп стрельбы, режимы огня. Данные — из индекса стволов TaCZ (тот же, по которому стреляет мод); TaCZ нет или ствол
 * не TaCZ — строки «нет данных». Обращение к TaCZ — во вложенном классе (TaCZ необязателен на клиенте).
 */
@OnlyIn(Dist.CLIENT)
public final class GunStats {
    private GunStats() {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GunStats.class);

    /** Готовые строки для показа (ключи lang {@code pwp_ui_game.deploy.stat.*}). */
    public static List<Component> lines(ItemStack gun) {
        String mag = null, rpm = null;
        Component caliber = null, modes = null;
        var tag = gun == null ? null : gun.getTag();
        ResourceLocation id =
                tag != null && tag.contains("GunId") ? ResourceLocation.tryParse(tag.getString("GunId")) : null;
        if (id != null && TaczHelper.isTaczLoaded()) {
            try {
                Tacz.Data d = Tacz.read(id);
                if (d != null) {
                    mag = String.valueOf(d.mag());
                    rpm = d.rpm() > 0 ? String.valueOf(d.rpm()) : null;
                    caliber = d.caliber();
                    modes = d.modes();
                }
            } catch (RuntimeException | LinkageError e) {
                com.pwp.api.util.LogOnce.warn(LOG, "GunStats.read", "GunStats: индекс TaCZ недоступен", e);
            }
        }
        Component na = Component.translatable("pwp_ui_game.deploy.stat.na");
        List<Component> out = new ArrayList<>(4);
        out.add(Component.translatable("pwp_ui_game.deploy.stat.mag", mag != null ? Component.literal(mag) : na));
        out.add(Component.translatable("pwp_ui_game.deploy.stat.caliber", caliber != null ? caliber : na));
        out.add(
                rpm != null
                        ? Component.translatable("pwp_ui_game.deploy.stat.rpm", rpm)
                        : Component.translatable("pwp_ui_game.deploy.stat.rpm_na", na));
        out.add(Component.translatable("pwp_ui_game.deploy.stat.mode", modes != null ? modes : na));
        return out;
    }

    /** Ёмкость магазина ствола TaCZ (для числа в углу плитки) или -1. */
    public static int magazine(ItemStack gun) {
        var tag = gun == null ? null : gun.getTag();
        ResourceLocation id =
                tag != null && tag.contains("GunId") ? ResourceLocation.tryParse(tag.getString("GunId")) : null;
        if (id == null || !TaczHelper.isTaczLoaded()) return -1;
        try {
            Tacz.Data d = Tacz.read(id);
            return d != null ? d.mag() : -1;
        } catch (RuntimeException | LinkageError e) {
            com.pwp.api.util.LogOnce.warn(LOG, "GunStats.mag", "GunStats: индекс TaCZ недоступен", e);
            return -1;
        }
    }

    /** Всё, что касается классов TaCZ. */
    private static final class Tacz {
        record Data(int mag, int rpm, Component caliber, Component modes) {}

        static Data read(ResourceLocation id) {
            var idx = com.tacz.guns.api.TimelessAPI.getCommonGunIndex(id);
            if (idx.isEmpty()) return null;
            var gi = idx.get();
            var data = gi.getGunData();
            Component caliber = null;
            ResourceLocation ammo = data.getAmmoId();
            if (ammo != null) {
                var ai = com.tacz.guns.api.TimelessAPI.getClientAmmoIndex(ammo);
                caliber = ai.isPresent() && ai.get().getName() != null
                        ? Component.translatable(ai.get().getName())
                        : Component.literal(ammo.getPath());
            }
            Component modes = null;
            for (var fm : data.getFireModeSet()) {
                String key =
                        switch (fm) {
                            case AUTO -> "pwp_ui_game.deploy.fire.auto";
                            case SEMI -> "pwp_ui_game.deploy.fire.semi";
                            case BURST -> "pwp_ui_game.deploy.fire.burst";
                            default -> null;
                        };
                if (key == null) continue;
                modes = modes == null
                        ? Component.translatable(key)
                        : modes.copy().append(", ").append(Component.translatable(key));
            }
            return new Data(data.getAmmoAmount(), data.getRoundsPerMinute(), caliber, modes);
        }
    }
}
