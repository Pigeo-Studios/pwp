package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.hud.SideHud;
import com.pigeostudios.pwp.warfare.hud.RequestQueue;
import com.pigeostudios.pwp.warfare.network.PacketCMDVote;
import com.pigeostudios.pwp.warfare.network.PacketConfirmArtStrike;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketVoteAction;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Общие клавиши «принять / отклонить» для всех запросов (PageUp / PageDown по умолчанию — {@code ART_CONFIRM_KEY} /
 * {@code ART_DENY_KEY}; решение владельца №5, как в Squad). Отвечают верхнему запросу очереди {@link RequestQueue}:
 * арта командиру, приглашение в отряд, приглашение на дуэль (лобби), голосование за командира, «готовы» за старт.
 * Права и сроки проверяет сервер.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientRequests {
    private ClientRequests() {}

    private static final SideHud.Model MODEL = new SideHud.Model();

    /**
     * Флаги очереди: арта, приглашение, дуэль, голосование за командира (не кандидат и ещё не голосовал), «готовы» (ещё не
     * голосовал) — проголосованное уходит из очереди, чтобы клавиша досталась следующему запросу.
     */
    private static boolean[] flags(Minecraft mc) {
        SideHud.fromClient(MODEL, mc);
        java.util.UUID me = mc.player.getUUID();
        boolean blue = mc.player.getTeam() != null
                && "BLUE".equalsIgnoreCase(mc.player.getTeam().getName());
        boolean cmdVoted = (blue ? ClientData.blueCmdVotes : ClientData.redCmdVotes).containsKey(me);
        boolean startVoted = ClientData.votes.containsKey(me);
        return new boolean[] {
            MODEL.art,
            ClientSquadInvite.pending() != null,
            ClientDuel.pending() != null,
            MODEL.cmd && !MODEL.cmdSelf && !cmdVoted,
            MODEL.vote && !startVoted
        };
    }

    /** Верхний запрос сейчас (null — нет); те же данные, что у плашек HUD. */
    public static RequestQueue.Kind top(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;
        boolean[] f = flags(mc);
        return RequestQueue.top(f[0], f[1], f[2], f[3], f[4]);
    }

    /** Сколько запросов ждут за верхним. */
    public static int waiting(Minecraft mc) {
        if (mc.player == null || mc.level == null) return 0;
        boolean[] f = flags(mc);
        return RequestQueue.waiting(f[0], f[1], f[2], f[3], f[4]);
    }

    /**
     * Ответить верхнему запросу. Запросов нет — как раньше: ответ на запрос арты (сервер сам проверит, есть ли он и
     * командир ли игрок — клиентская проверка командира может отставать от сервера).
     */
    public static void answer(Minecraft mc, boolean yes) {
        RequestQueue.Kind k = top(mc);
        if (k == null) k = RequestQueue.Kind.ART;
        switch (k) {
            case ART -> PacketHandler.INSTANCE.sendToServer(new PacketConfirmArtStrike(yes));
            case INVITE -> ClientSquadInvite.answer(yes);
            case DUEL -> ClientDuel.answer(yes);
            case CMD_VOTE -> {
                PacketHandler.INSTANCE.sendToServer(new PacketCMDVote(yes));
                mc.player.displayClientMessage(
                        Component.translatable(
                                        yes ? "gui.pwpwarfare.hud.vote.cast_yes" : "gui.pwpwarfare.hud.vote.cast_no")
                                .withStyle(yes ? ChatFormatting.GREEN : ChatFormatting.RED),
                        true);
            }
            case START_VOTE -> PacketHandler.INSTANCE.sendToServer(new PacketVoteAction(yes));
        }
    }
}
