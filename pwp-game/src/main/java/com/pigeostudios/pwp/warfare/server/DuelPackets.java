package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.duel.DuelDesign;
import com.pigeostudios.pwp.warfare.duel.DuelRules;
import com.pwp.api.net.Net;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Дуэли лобби ({@link DuelService}): клиент шлёт только намерение — «создать или поменять свою комнату с такими
 * настройками», «войти в комнату N», «позвать такого-то», «принять / отказать», «сдаться» и т. п. Можно ли, какие киты
 * и какая арена — решает сервер. Позванному — {@link Offer} (карточка запроса PageUp/PageDown и тост).
 */
public final class DuelPackets {
    private DuelPackets() {}

    static final int MAX = 64;

    /** Создать свою комнату или поменять её настройки (хозяин). */
    public record Configure(
            String name,
            byte design,
            long seed,
            String factionA,
            String kitA,
            String factionB,
            String kitB,
            byte wins,
            short roundSeconds,
            boolean open)
            implements Net.C2S {
        public static void encode(Configure m, FriendlyByteBuf b) {
            b.writeUtf(m.name, DuelRules.NAME_MAX * 4);
            b.writeByte(m.design);
            b.writeLong(m.seed);
            b.writeUtf(m.factionA, MAX);
            b.writeUtf(m.kitA, MAX);
            b.writeUtf(m.factionB, MAX);
            b.writeUtf(m.kitB, MAX);
            b.writeByte(m.wins);
            b.writeShort(m.roundSeconds);
            b.writeBoolean(m.open);
        }

        public static Configure decode(FriendlyByteBuf b) {
            return new Configure(
                    b.readUtf(DuelRules.NAME_MAX * 4),
                    b.readByte(),
                    b.readLong(),
                    b.readUtf(MAX),
                    b.readUtf(MAX),
                    b.readUtf(MAX),
                    b.readUtf(MAX),
                    b.readByte(),
                    b.readShort(),
                    b.readBoolean());
        }

        @Override
        public String validate() {
            if (design < 0 || design >= DuelDesign.values().length) return "нет такого дизайна";
            if (factionA.isBlank() || kitA.isBlank() || factionB.isBlank() || kitB.isBlank()) return "пустой кит";
            return null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.configure(
                    sender,
                    DuelRules.Settings.of(
                            name,
                            DuelDesign.values()[design],
                            seed,
                            factionA,
                            kitA,
                            factionB,
                            kitB,
                            wins,
                            roundSeconds,
                            open));
        }
    }

    /** Закрыть свою комнату (не в бою). */
    public record CloseRoom() implements Net.C2S {
        public static void encode(CloseRoom m, FriendlyByteBuf b) {}

        public static CloseRoom decode(FriendlyByteBuf b) {
            return new CloseRoom();
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.closeRoom(sender);
        }
    }

    /** Войти в комнату {@code room} соперником; {@code room < 0} — «Быстрый вход» в первую открытую. */
    public record Join(int room) implements Net.C2S {
        public static void encode(Join m, FriendlyByteBuf b) {
            b.writeInt(m.room);
        }

        public static Join decode(FriendlyByteBuf b) {
            return new Join(b.readInt());
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.join(sender, room);
        }
    }

    /** Выйти из чужой комнаты, пока боя нет (или отозвать своё приглашение). */
    public record Leave() implements Net.C2S {
        public static void encode(Leave m, FriendlyByteBuf b) {}

        public static Leave decode(FriendlyByteBuf b) {
            return new Leave();
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.leave(sender);
        }
    }

    /** Позвать игрока {@code target} в свою комнату. */
    public record Invite(String target) implements Net.C2S {
        public static void encode(Invite m, FriendlyByteBuf b) {
            b.writeUtf(m.target, MAX);
        }

        public static Invite decode(FriendlyByteBuf b) {
            return new Invite(b.readUtf(MAX));
        }

        @Override
        public String validate() {
            return target == null || target.isBlank() ? "пустой соперник" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.invite(sender, target);
        }
    }

    /** Ответить на приглашение хозяина {@code from}. */
    public record Answer(String from, boolean accept) implements Net.C2S {
        public static void encode(Answer m, FriendlyByteBuf b) {
            b.writeUtf(m.from, MAX);
            b.writeBoolean(m.accept);
        }

        public static Answer decode(FriendlyByteBuf b) {
            return new Answer(b.readUtf(MAX), b.readBoolean());
        }

        @Override
        public String validate() {
            return from == null || from.isBlank() ? "пустой хозяин" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.answer(sender, from, accept);
        }
    }

    /** Сдаться: поражение серии, оба — в хаб после итога. */
    public record Surrender() implements Net.C2S {
        public static void encode(Surrender m, FriendlyByteBuf b) {}

        public static Surrender decode(FriendlyByteBuf b) {
            return new Surrender();
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.surrender(sender);
        }
    }

    /** «Принимать приглашения»: выключено — позвать нельзя (зовущий видит причину). */
    public record Accepting(boolean on) implements Net.C2S {
        public static void encode(Accepting m, FriendlyByteBuf b) {
            b.writeBoolean(m.on);
        }

        public static Accepting decode(FriendlyByteBuf b) {
            return new Accepting(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer sender) {
            DuelService.setAccepting(sender, on);
        }
    }

    /**
     * Позванному: кто зовёт, в какую комнату (имя, пусто — по нику хозяина), дизайн, киты сторон (роль хозяина —
     * {@code kitA}, твоя — {@code kitB}), до скольких побед, сколько секунд ждёт ответа; {@code seconds = 0} — приглашение
     * снято (отозвано, истекло, комната закрыта).
     */
    public record Offer(String from, String room, String design, String kitA, String kitB, int wins, int seconds)
            implements Net.S2C {
        public static void encode(Offer m, FriendlyByteBuf b) {
            b.writeUtf(m.from, MAX);
            b.writeUtf(m.room, DuelRules.NAME_MAX * 4);
            b.writeUtf(m.design, MAX);
            b.writeUtf(m.kitA, MAX);
            b.writeUtf(m.kitB, MAX);
            b.writeVarInt(m.wins);
            b.writeVarInt(Math.max(0, m.seconds));
        }

        public static Offer decode(FriendlyByteBuf b) {
            return new Offer(
                    b.readUtf(MAX),
                    b.readUtf(DuelRules.NAME_MAX * 4),
                    b.readUtf(MAX),
                    b.readUtf(MAX),
                    b.readUtf(MAX),
                    b.readVarInt(),
                    b.readVarInt());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientDuel.offer(this);
        }
    }

    /** Протокол 35 — в конец канала. */
    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Configure.class, Configure::encode, Configure::decode)
                .c2s(CloseRoom.class, CloseRoom::encode, CloseRoom::decode)
                .c2s(Join.class, Join::encode, Join::decode)
                .c2s(Leave.class, Leave::encode, Leave::decode)
                .c2s(Invite.class, Invite::encode, Invite::decode)
                .c2s(Answer.class, Answer::encode, Answer::decode)
                .c2s(Surrender.class, Surrender::encode, Surrender::decode)
                .c2s(Accepting.class, Accepting::encode, Accepting::decode)
                .s2c(Offer.class, Offer::encode, Offer::decode)
                .nextId();
    }
}
