package com.pigeostudios.pwp.warfare.client;

import java.lang.reflect.Field;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Окно согласия Frontline Combat Pack (FCP 2.0.0) у игроков PWP не показывается: автор FCP разрешил использование на
 * сервере PWP и скрытие окна (решение владельца 29.11.2026, см. ROADMAP «Решения»). Используем встроенный
 * выключатель самого FCP — ключ {@code n = "false"} в {@code config/fcp-common.toml} ({@code FCPConfig.noticeEnabled}),
 * без миксина. Ставится до обработчика FCP (приоритет HIGHEST на первом открытии экрана). FCP опционален —
 * его нет, ничего не делаем.
 */
@OnlyIn(Dist.CLIENT)
public final class FcpNoticeOff {
    private static final Logger LOG = LoggerFactory.getLogger(FcpNoticeOff.class);
    private static boolean done;

    private FcpNoticeOff() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, FcpNoticeOff::onScreenOpening);
    }

    private static void onScreenOpening(ScreenEvent.Opening e) {
        if (!done) apply();
    }

    private static void apply() {
        Class<?> cfg;
        try {
            cfg = Class.forName("frontline.combat.fcp.FCPConfig");
        } catch (ClassNotFoundException e) {
            done = true; // FCP не установлен
            return;
        }
        try {
            Field specF = cfg.getDeclaredField("SPEC");
            Field noticeF = cfg.getDeclaredField("NOTICE");
            specF.setAccessible(true);
            noticeF.setAccessible(true);
            ForgeConfigSpec spec = (ForgeConfigSpec) specF.get(null);
            if (spec == null || !spec.isLoaded()) return; // конфиг ещё не загружен — попробуем на следующем экране
            @SuppressWarnings("unchecked")
            ForgeConfigSpec.ConfigValue<Object> notice = (ForgeConfigSpec.ConfigValue<Object>) noticeF.get(null);
            if (!"false".equalsIgnoreCase(String.valueOf(notice.get()).trim())) {
                notice.set("false");
                notice.save();
                LOG.info("FCP: окно согласия отключено (разрешение автора)");
            }
            done = true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            done = true;
            LOG.warn("FCP: не удалось отключить окно согласия — версия FCP изменилась?", e);
        }
    }
}
