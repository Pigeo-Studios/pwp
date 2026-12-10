package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.movement.AimSway;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;

/**
 * Единая раскачка прицела ({@link AimSway}): выносливость ({@link StaminaClient}), подавление
 * ({@link SuppressionClient}) и ранение. Амплитуды берутся раз в тик, смещение взгляда — каждый кадр с дробью тика и
 * применяется разницей с прошлым кадром (без накопления). Раньше каждый источник сдвигал поворот раз в тик — в прицеле
 * это выглядело рывками 20 Гц.
 */
@OnlyIn(Dist.CLIENT)
public final class AimSwayClient {
    private static long ticks;
    private static float prevStamina, stamina, prevSupp, supp, prevWound, wound;
    private static float appliedYaw, appliedPitch;

    private AimSwayClient() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(AimSwayClient::onTick);
        MinecraftForge.EVENT_BUS.addListener(AimSwayClient::onRender);
    }

    private static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            clear();
            return;
        }
        if (mc.isPaused()) return;
        ticks++;
        prevStamina = stamina;
        prevSupp = supp;
        prevWound = wound;
        boolean free = mc.screen == null && p.isAlive() && !p.isSpectator() && !p.isCreative();
        // «фокус» (задержка дыхания) режет раскачку от усталости и ранения; подавление — нет
        float focus = FocusClient.swayFactor();
        stamina = free ? StaminaClient.swayAmp() * focus : 0F;
        supp = free ? SuppressionClient.swayAmp() : 0F;
        wound = free ? AimSway.woundAmp(p.getHealth()) * focus : 0F;
    }

    private static void onRender(TickEvent.RenderTickEvent e) {
        if (e.phase != TickEvent.Phase.START) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.isPaused()) return;
        float pt = e.renderTickTime;
        float[] o = AimSway.offset(
                ticks + pt,
                Mth.lerp(pt, prevStamina, stamina),
                Mth.lerp(pt, prevSupp, supp),
                Mth.lerp(pt, prevWound, wound));
        if (o[0] == appliedYaw && o[1] == appliedPitch) return;
        p.setYRot(p.getYRot() + (o[0] - appliedYaw));
        p.setXRot(Mth.clamp(p.getXRot() + (o[1] - appliedPitch), -90F, 90F));
        appliedYaw = o[0];
        appliedPitch = o[1];
    }

    private static void clear() {
        prevStamina = stamina = prevSupp = supp = prevWound = wound = 0F;
        appliedYaw = appliedPitch = 0F;
    }
}
