package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.squad.SquadInviteService;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIToast;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Приглашение в отряд на клиенте (этап 10 беты): сервер прислал {@code SquadInviteService.Offer} — тост «Ник зовёт в
 * отряд Alpha — [K]» и плашка «Вступить / Отклонить» в меню K ({@code DeployScreen}) до конца срока. Ответ — пакет
 * {@code SquadInviteService.Answer}; права и срок проверяет сервер.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientSquadInvite {
    /** Пришедшее приглашение: отряд, кто позвал, до какого времени клиента (мс). */
    public record Pending(int squadId, String squadName, String inviter, long untilMs) {
        public int secondsLeft() {
            long t = untilMs - Util.getMillis();
            return t <= 0 ? 0 : (int) ((t + 999) / 1000);
        }
    }

    private static Pending pending;

    private ClientSquadInvite() {}

    public static void offer(int squadId, String squadName, String inviter, int seconds) {
        if (seconds <= 0) {
            pending = null;
            return;
        }
        pending = new Pending(squadId, squadName, inviter, Util.getMillis() + seconds * 1000L);
        // принять/отклонить — общими клавишами запросов (PageUp/PageDown, ClientRequests) или плашкой в меню K
        UIToast.show(
                "squad_invite",
                Component.translatable(
                        "pwp_ui_game.request.invite_toast",
                        inviter,
                        squadName,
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

    /** Ответить и убрать плашку (сервер проверит срок и права). */
    public static void answer(boolean accept) {
        Pending p = pending();
        pending = null;
        if (p == null) return;
        PacketHandler.INSTANCE.sendToServer(new SquadInviteService.Answer(p.squadId(), accept));
    }

    public static void clear() {
        pending = null;
    }
}
