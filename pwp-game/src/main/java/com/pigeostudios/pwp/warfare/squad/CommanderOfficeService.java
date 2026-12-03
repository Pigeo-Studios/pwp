package com.pigeostudios.pwp.warfare.squad;

import com.pigeostudios.pwp.warfare.match.CommanderOffice;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Строка командира как у Squad (UI_BEHAVIOR_GAPS Q4): командир складывает полномочия ({@code RESIGN}), кандидат снимает
 * свою кандидатуру. Выдвижение — прежний {@code PacketRequestCMD}, итог голосования — {@code GameLogicEvents}. Правила
 * — {@link CommanderOffice} (pwp-logic); отказ — с причиной, команде — строка в чат через {@link PacketHandler#tellTeam}.
 */
public final class CommanderOfficeService {
    private CommanderOfficeService() {}

    /** В самый конец канала warfare: только C→S, старому клиенту не мешает (протокол не поднимается). */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Resign.class, Resign::encode, Resign::decode)
                .c2s(Withdraw.class, Withdraw::encode, Withdraw::decode)
                .nextId();
    }

    private static String team(ServerPlayer p) {
        return p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "";
    }

    static void resign(ServerPlayer player) {
        String team = team(player);
        if (!team.equals("BLUE") && !team.equals("RED")) return;
        boolean blue = team.equals("BLUE");
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String me = player.getScoreboardName();
        WarfareWorldData.Squad sq = SquadActions.getPlayerSquad(me, data);
        int cmdId = blue ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;
        String deny = CommanderOffice.resignDeny(sq != null && sq.leader.equals(me), sq != null ? sq.id : -1, cmdId);
        if (deny != null) {
            PlayerFeedback.deny(player, deny);
            return;
        }
        if (blue) data.squadRegistry.blueCMDId = -1;
        else data.squadRegistry.redCMDId = -1;
        data.setDirty();
        PacketHandler.sendToAllClients(player.serverLevel(), data);
        PacketHandler.tellTeam(
                player.server,
                team,
                Component.translatable("pwp_ui_game.cmd.resigned", me).withStyle(ChatFormatting.YELLOW));
    }

    static void withdraw(ServerPlayer player) {
        String team = team(player);
        if (!team.equals("BLUE") && !team.equals("RED")) return;
        boolean blue = team.equals("BLUE");
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String me = player.getScoreboardName();
        var reg = data.squadRegistry;
        boolean active = blue ? reg.blueCmdVoteActive : reg.redCmdVoteActive;
        String candidate = blue ? reg.blueCmdCandidateName : reg.redCmdCandidateName;
        String deny = CommanderOffice.withdrawDeny(active, me.equals(candidate));
        if (deny != null) {
            PlayerFeedback.deny(player, deny);
            return;
        }
        if (blue) {
            reg.blueCmdVoteActive = false;
            reg.blueCmdVotes.clear();
        } else {
            reg.redCmdVoteActive = false;
            reg.redCmdVotes.clear();
        }
        data.setDirty();
        PacketHandler.sendToAllClients(player.serverLevel(), data);
        PacketHandler.tellTeam(
                player.server,
                team,
                Component.translatable("pwp_ui_game.cmd.withdrawn", me).withStyle(ChatFormatting.YELLOW));
    }

    /** Командир складывает полномочия. */
    public record Resign() implements Net.C2S {
        public static void encode(Resign m, FriendlyByteBuf b) {}

        public static Resign decode(FriendlyByteBuf b) {
            return new Resign();
        }

        @Override
        public void handle(ServerPlayer p) {
            resign(p);
        }
    }

    /** Кандидат снимает свою кандидатуру, пока идёт выдвижение. */
    public record Withdraw() implements Net.C2S {
        public static void encode(Withdraw m, FriendlyByteBuf b) {}

        public static Withdraw decode(FriendlyByteBuf b) {
            return new Withdraw();
        }

        @Override
        public void handle(ServerPlayer p) {
            withdraw(p);
        }
    }
}
