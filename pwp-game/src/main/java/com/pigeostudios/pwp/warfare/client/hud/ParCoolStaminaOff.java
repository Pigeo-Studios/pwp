package com.pigeostudios.pwp.warfare.client.hud;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * ParCool у PWP — только анимации бега и перелазы; выносливость одна — наша ({@link StaminaClient}). Своя выносливость
 * ParCool выключена: каждый тик её держим полной через публичный API {@code com.alrex.parcool.api.Stamina} (рефлексия,
 * ParCool необязателен), иначе на её нуле ParCool каждый тик гасит бег, ванилла тут же включает его снова — игрок
 * бежит, а руки дёргаются. Полоска ParCool ({@code parcool:hud.stamina.host}) не рисуется, что бы ни стояло в
 * {@code parcool-client.toml} игрока.
 */
@OnlyIn(Dist.CLIENT)
public final class ParCoolStaminaOff {
    private static final Logger LOG = LoggerFactory.getLogger(ParCoolStaminaOff.class);
    private static final ResourceLocation HUD = new ResourceLocation("parcool", "hud.stamina.host");

    private static Method get;
    private static Method max;
    private static Method value;
    private static Method exhausted;
    private static Method recover;
    private static boolean broken;

    private ParCoolStaminaOff() {}

    public static void init() {
        if (!ModList.get().isLoaded("parcool")) return;
        try {
            Class<?> api = Class.forName("com.alrex.parcool.api.Stamina");
            get = api.getMethod("get", net.minecraft.world.entity.player.Player.class);
            max = api.getMethod("getMaxValue");
            value = api.getMethod("getValue");
            exhausted = api.getMethod("isExhausted");
            recover = api.getMethod("recover", int.class);
            MinecraftForge.EVENT_BUS.addListener(ParCoolStaminaOff::onTick);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("ParCool: API выносливости не найден — версия ParCool изменилась?", e);
        }
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ParCoolStaminaOff::onHud);
    }

    /** До тика игрока: ParCool тратит и проверяет истощение уже на полной выносливости. */
    private static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.START || broken) return;
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        try {
            Object s = get.invoke(null, p);
            if (s == null) return;
            int full = (Integer) max.invoke(s);
            // recover до максимума снимает и флаг истощения (ParCoolStamina.recover)
            if ((Integer) value.invoke(s) < full || (Boolean) exhausted.invoke(s)) recover.invoke(s, full);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            broken = true;
            LOG.warn("ParCool: не удалось держать выносливость полной — выключено до перезапуска", ex);
        }
    }

    private static void onHud(RenderGuiOverlayEvent.Pre e) {
        if (HUD.equals(e.getOverlay().id())) e.setCanceled(true);
    }
}
