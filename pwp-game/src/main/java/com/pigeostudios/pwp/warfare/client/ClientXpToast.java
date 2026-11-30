package com.pigeostudios.pwp.warfare.client;

import com.pwp.coreclient.ui.UIToast;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «+N XP · причина» (этап 4 ROADMAP) — плашка единой системы {@link UIToast} (вид {@link UIToast.Kind#XP}). Сервер
 * шлёт {@code RewardPackets.XpGain}; пока плашка той же причины ещё видна, XP складываются в неё («+100 XP ·
 * Убийство» после двух подряд), а не дают вторую. Частое мелкое (лечение) сервер и так шлёт пачкой раз в 5 с.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientXpToast {
    private static final String PREFIX = "pwpwarfare.xp.reason.";

    private record Shown(int xp, long until) {}

    private static final Map<String, Shown> SHOWN = new HashMap<>();

    private ClientXpToast() {}

    public static void show(int xp, String reasonKey) {
        if (xp <= 0 || reasonKey == null || !reasonKey.startsWith(PREFIX)) return; // битый ввод — молча
        long ms = Math.round(WarfareUiSettings.NOTIFY_SECONDS.get() * 1000F);
        long now = Util.getMillis();
        Shown prev = SHOWN.get(reasonKey);
        int sum = prev != null && now <= prev.until ? prev.xp + xp : xp;
        SHOWN.put(reasonKey, new Shown(sum, now + ms));
        UIToast.show(
                "xp:" + reasonKey,
                Component.translatable("pwpwarfare.xp.gain", sum, Component.translatable(reasonKey)),
                UIToast.Kind.XP,
                ms);
    }
}
