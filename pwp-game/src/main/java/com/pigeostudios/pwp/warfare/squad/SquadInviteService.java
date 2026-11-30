package com.pigeostudios.pwp.warfare.squad;

import com.pigeostudios.pwp.warfare.match.SquadInvites;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.util.PlayerFeedback;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.time.GameClock;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

/**
 * Приглашение в отряд (этап 10 беты): лидер зовёт игрока своей команды (вкладка «Команды» меню K), приглашённый
 * отвечает «Вступить / Отклонить» в меню K. Правила — {@link SquadInvites} (pwp-logic), книга приглашений — в памяти
 * сервера (матч = процесс), срок — 60 с по тикам сервера. Вступление по приглашению — {@code SquadActions.join(…,
 * invited = true)}: замок не мешает, полный отряд — отказ. Все отказы — с причиной ({@link PlayerFeedback#deny}).
 */
public final class SquadInviteService {
    private static final SquadInvites.Book BOOK = new SquadInvites.Book();

    private SquadInviteService() {}

    /** В самый конец канала warfare (протокол 22). */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Invite.class, Invite::encode, Invite::decode)
                .c2s(Answer.class, Answer::encode, Answer::decode)
                .s2c(Offer.class, Offer::encode, Offer::decode)
                .nextId();
    }

    private static boolean sameTeam(ServerPlayer a, ServerPlayer b) {
        return a.getTeam() != null && b.getTeam() != null && a.getTeam().getName().equalsIgnoreCase(b.getTeam().getName());
    }

    static void invite(ServerPlayer leader, String target) {
        WarfareWorldData data = WarfareWorldData.get(leader.serverLevel());
        String me = leader.getScoreboardName();
        WarfareWorldData.Squad sq = SquadActions.getPlayerSquad(me, data);
        boolean isLeader = sq != null && sq.leader.equals(me);
        ServerPlayer t = leader.server.getPlayerList().getPlayerByName(target);
        long now = GameClock.serverTicks(leader.server);
        BOOK.expire(now);
        String deny = SquadInvites.inviteDeny(
                isLeader,
                t != null,
                me.equals(target),
                t != null && sameTeam(leader, t),
                isLeader && sq.members.contains(target),
                isLeader ? sq.members.size() : 0,
                isLeader && BOOK.get(target, sq.id, now) != null);
        if (deny != null) {
            PlayerFeedback.deny(leader, deny);
            return;
        }
        SquadInvites.Invite inv = BOOK.put(target, sq.id, me, now);
        PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> t), new Offer(sq.id, sq.name, me, inv.secondsLeft(now)));
        PlayerFeedback.info(leader, "pwpwarfare.msg.squad.invite.sent", target);
    }

    static void answer(ServerPlayer player, int squadId, boolean accept) {
        String me = player.getScoreboardName();
        long now = GameClock.serverTicks(player.server);
        SquadInvites.Invite inv = BOOK.get(me, squadId, now);
        if (!accept) {
            if (inv == null) return; // уже истекло — отклонять нечего, экран и так уберёт плашку
            BOOK.take(me, squadId);
            ServerPlayer inviter = player.server.getPlayerList().getPlayerByName(inv.inviter());
            PlayerFeedback.info(inviter, "pwpwarfare.msg.squad.invite.declined", me);
            return;
        }
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        WarfareWorldData.Squad sq = null;
        for (WarfareWorldData.Squad s : data.squadRegistry.squads) if (s.id == squadId) sq = s;
        // id отрядов переиспользуются: «тот же отряд» — пока позвавший в нём
        boolean exists = sq != null && inv != null && sq.members.contains(inv.inviter());
        String team = player.getTeam() != null ? player.getTeam().getName() : "";
        String deny = SquadInvites.acceptDeny(
                inv, now, exists, exists && sq.team.equalsIgnoreCase(team), exists ? sq.members.size() : 0);
        if (deny != null) {
            BOOK.take(me, squadId);
            PlayerFeedback.deny(player, deny);
            return;
        }
        if (sq.members.contains(me)) {
            BOOK.take(me, squadId);
            return;
        }
        BOOK.take(me, squadId);
        SquadActions.perform(player, (pl, d, n, t) -> SquadActions.join(pl, d, n, t, squadId, true));
    }

    /** Лидер зовёт игрока своей команды. */
    public record Invite(String target) implements Net.C2S {
        public static void encode(Invite m, FriendlyByteBuf b) {
            b.writeUtf(m.target, SquadPackets.MAX_PLAYER_NAME);
        }

        public static Invite decode(FriendlyByteBuf b) {
            return new Invite(b.readUtf(SquadPackets.MAX_PLAYER_NAME));
        }

        @Override
        public String validate() {
            return SquadPackets.playerName("target", target);
        }

        @Override
        public void handle(ServerPlayer p) {
            invite(p, target);
        }
    }

    /** Ответ приглашённого: вступить (true) или отклонить. */
    public record Answer(int squadId, boolean accept) implements Net.C2S {
        public static void encode(Answer m, FriendlyByteBuf b) {
            b.writeVarInt(m.squadId);
            b.writeBoolean(m.accept);
        }

        public static Answer decode(FriendlyByteBuf b) {
            return new Answer(b.readVarInt(), b.readBoolean());
        }

        @Override
        public String validate() {
            return SquadPackets.checkSquadId(squadId);
        }

        @Override
        public void handle(ServerPlayer p) {
            answer(p, squadId, accept);
        }
    }

    /** Приглашённому: кто и в какой отряд зовёт, сколько секунд осталось. */
    public record Offer(int squadId, String squadName, String inviter, int seconds) implements Net.S2C {
        public static void encode(Offer m, FriendlyByteBuf b) {
            b.writeVarInt(m.squadId);
            b.writeUtf(m.squadName, SquadPackets.MAX_SQUAD_NAME);
            b.writeUtf(m.inviter, SquadPackets.MAX_PLAYER_NAME);
            b.writeVarInt(Math.max(0, m.seconds));
        }

        public static Offer decode(FriendlyByteBuf b) {
            return new Offer(
                    b.readVarInt(),
                    b.readUtf(SquadPackets.MAX_SQUAD_NAME),
                    b.readUtf(SquadPackets.MAX_PLAYER_NAME),
                    b.readVarInt());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientSquadInvite.offer(squadId, squadName, inviter, seconds);
        }
    }
}
