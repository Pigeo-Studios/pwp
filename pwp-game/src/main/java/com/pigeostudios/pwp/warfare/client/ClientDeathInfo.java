package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.match.DeathInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * «Чем убит» на клиенте (этап 10 беты): последнее, что прислал сервер ({@code DeathInfoService.Packet}). Строку видят
 * экран нока ({@code DownedScreen}), экран смерти ({@link WarfareDeathScreen}) и меню деплоя мёртвого
 * ({@code DeployScreen}). Направление стрелка — относительно текущего взгляда ({@link DeathInfo#relative}).
 * Сбрасывается, когда игрок снова жив и не в ноке.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDeathInfo {
    private static final String K = "gui.pwpwarfare.death.info.";

    private record Info(DeathInfo.Cause cause, Component weapon, String killer, int meters, int bearing) {}

    private static Info last;
    private static long setAt;

    /** Пакет приходит раньше, чем клиент узнаёт о смерти/ноке: столько не сбрасываем живому. */
    private static final long GRACE_MS = 3000;

    private ClientDeathInfo() {}

    public static void set(int cause, Component weapon, String killer, int meters, int bearing) {
        last = new Info(
                DeathInfo.Cause.of(cause),
                weapon == null ? Component.empty() : weapon,
                killer == null ? "" : killer,
                meters,
                bearing);
        setAt = net.minecraft.Util.getMillis();
        reported = false;
    }

    /** На этого убийцу-союзника уже пожаловались (одна жалоба на одну смерть). */
    private static boolean reported;

    /**
     * Убит или ранен союзником (ник виден только при тимкилле — {@link DeathInfo#revealName}) и жалобы ещё не было:
     * показать «Пожаловаться».
     */
    public static boolean canReportTeamkill() {
        Info i = last;
        return i != null && !i.killer().isEmpty() && !reported;
    }

    /**
     * Жалоба на союзника, который убил: существующий пакет жалобы ({@code ReportData.Send}, причина «teamkill»); сервер
     * сам проверяет ник, кулдаун и пишет итог плашкой.
     */
    public static void reportTeamkill() {
        Info i = last;
        if (i == null || i.killer().isEmpty() || reported) return;
        reported = true;
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                new com.pwp.coreclient.network.data.ReportData.Send(i.killer(), "teamkill", ""));
    }

    public static void clear() {
        last = null;
    }

    /** Каждый тик клиента: игрок жив и не в ноке (поднят или возродился) — строка больше не нужна. */
    public static void tick(boolean aliveAndUp) {
        if (last != null && aliveAndUp && net.minecraft.Util.getMillis() - setAt > GRACE_MS) last = null;
    }

    public static boolean has() {
        return last != null;
    }

    /** Строка «Оружие: АК-74 · 85 м · СВ, справа» или null — данных нет. */
    public static Component line() {
        Info i = last;
        if (i == null) return null;
        String c = i.cause().name().toLowerCase(java.util.Locale.ROOT);
        boolean hasWeapon = !i.weapon().getString().isEmpty();
        MutableComponent out = hasWeapon
                ? Component.translatable(K + "cause." + c + ".named", i.weapon())
                : Component.translatable(K + "cause." + c);
        if (!i.killer().isEmpty()) {
            out = Component.translatable(K + "teamkill", i.killer())
                    .append(" · ")
                    .append(out);
        }
        if (i.meters() >= 0 && i.bearing() >= 0) {
            var p = Minecraft.getInstance().player;
            float yaw = p != null ? p.getYRot() : 180F;
            int rel = DeathInfo.arrow8(DeathInfo.relative(i.bearing(), yaw));
            out.append(" · ")
                    .append(Component.translatable(
                            K + "where",
                            i.meters(),
                            Component.translatable(K + "compass." + DeathInfo.compass8(i.bearing())),
                            Component.translatable(K + "rel." + rel)));
        }
        return out;
    }
}
