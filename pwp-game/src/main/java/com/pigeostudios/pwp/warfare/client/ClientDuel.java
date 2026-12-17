package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.DuelPackets;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIToast;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Приглашение на дуэль на клиенте: сервер прислал {@link DuelPackets.Offer} — тост «Ник зовёт на дуэль — [PageUp] /
 * [PageDown]», карточка запроса в лобби ({@code DuelHud}) и строка в экране «Дуэли» до конца срока. Ответ — пакет
 * {@link DuelPackets.Answer}; срок и права проверяет сервер. Приглашение одно — последнее пришедшее.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDuel {
    /** Пришедшее приглашение: от кого, комната, киты сторон (твоя — B), до скольких побед, до какого времени (мс). */
    public record Pending(String from, String room, String design, String kitA, String kitB, int wins, long untilMs) {
        public int secondsLeft() {
            long t = untilMs - Util.getMillis();
            return t <= 0 ? 0 : (int) ((t + 999) / 1000);
        }

        /** Имя комнаты; пусто — «Комната ника». */
        public Component roomName() {
            return room.isEmpty()
                    ? Component.translatable("gui.pwpwarfare.duel.room_default", from)
                    : Component.literal(room);
        }
    }

    private static Pending pending;

    private ClientDuel() {}

    public static void offer(DuelPackets.Offer o) {
        if (o.seconds() <= 0) {
            if (pending != null && pending.from().equals(o.from())) pending = null;
            return;
        }
        pending = new Pending(
                o.from(), o.room(), o.design(), o.kitA(), o.kitB(), o.wins(), Util.getMillis() + o.seconds() * 1000L);
        UIToast.show(
                "duel_invite",
                Component.translatable(
                        "gui.pwpwarfare.duel.toast",
                        o.from(),
                        KeyNames.of(ModKeyBindings.ART_CONFIRM_KEY),
                        KeyNames.of(ModKeyBindings.ART_DENY_KEY)),
                UIToast.Kind.INFO,
                8000L);
    }

    /** Живое приглашение или null (истекло — снимается). */
    public static Pending pending() {
        Pending p = pending;
        if (p != null && p.secondsLeft() <= 0) pending = null;
        return pending;
    }

    /** Ответить и убрать карточку (сервер проверит срок и права). */
    public static void answer(boolean accept) {
        Pending p = pending();
        pending = null;
        if (p == null) return;
        PacketHandler.INSTANCE.sendToServer(new DuelPackets.Answer(p.from(), accept));
    }

    public static void clear() {
        pending = null;
    }
}
