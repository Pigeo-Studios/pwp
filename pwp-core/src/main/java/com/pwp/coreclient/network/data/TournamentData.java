package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.RateLimiter;
import com.pwp.coreserver.social.TournamentService;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Турниры ({@code docs/SOCIAL_PLAN.md} §3): типы данных {@link TournamentService#TYPE} (список и моя команда) и
 * {@link TournamentService#VIEW_TYPE} (сетка и составы, параметр {@code id}) и пакеты — одно действие на пакет. Клиент
 * шлёт только id и ввод; правила проверяет core, права судьи — сервер ({@code AdminAction}).
 */
public final class TournamentData {
    private static final RateLimiter GUARD = new RateLimiter(500);

    private TournamentData() {}

    public static void registerData() {
        DataRequests.register(TournamentService.TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                return TournamentService.fetchList(p);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return TournamentService.listJson(p, response);
            }
        });
        DataRequests.register(TournamentService.VIEW_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                long id = com.pwp.api.util.Parse.intOr(DataRequests.str(params, "id", "0"), 0);
                return TournamentService.fetchView(p, id);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return TournamentService.viewJson(p, response);
            }
        });
    }

    private static boolean guard(ServerPlayer p, String action) {
        return GUARD.tryAcquire(p.getStringUUID() + ":tournament:" + action);
    }

    /** Заявить команду: кланом (название — тег) или сборную с названием. */
    public record Register(long id, String name) implements Net.C2S {
        public static void encode(Register m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.name, 32);
        }

        public static Register decode(FriendlyByteBuf b) {
            return new Register(b.readVarLong(), b.readUtf(32));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.range("id", id, 1, Long.MAX_VALUE), Validate.optionalText("name", name, 32));
        }

        @Override
        public void handle(ServerPlayer sender) {
            if (guard(sender, "register")) TournamentService.action(sender, "register", id, name);
        }
    }

    /** Войти в команду: клановый турнир — к своему клану, сборные — по коду. */
    public record Join(long id, String code) implements Net.C2S {
        public static void encode(Join m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.code, 16);
        }

        public static Join decode(FriendlyByteBuf b) {
            return new Join(b.readVarLong(), b.readUtf(16));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.range("id", id, 1, Long.MAX_VALUE), Validate.optionalText("code", code, 16));
        }

        @Override
        public void handle(ServerPlayer sender) {
            if (guard(sender, "join")) TournamentService.action(sender, "join", id, code);
        }
    }

    /** Выйти из команды турнира (пока открыта регистрация). */
    public record Leave(long id) implements Net.C2S {
        public static void encode(Leave m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
        }

        public static Leave decode(FriendlyByteBuf b) {
            return new Leave(b.readVarLong());
        }

        @Override
        public String validate() {
            return Validate.range("id", id, 1, Long.MAX_VALUE);
        }

        @Override
        public void handle(ServerPlayer sender) {
            if (guard(sender, "leave")) TournamentService.action(sender, "leave", id, "");
        }
    }

    /** «В бой»: перейти на поднятый матч своей пары (лобби). */
    public record Play(long id) implements Net.C2S {
        public static void encode(Play m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
        }

        public static Play decode(FriendlyByteBuf b) {
            return new Play(b.readVarLong());
        }

        @Override
        public String validate() {
            return Validate.range("id", id, 1, Long.MAX_VALUE);
        }

        @Override
        public void handle(ServerPlayer sender) {
            if (guard(sender, "play")) TournamentService.play(sender, id);
        }
    }

    /** Судья: итог матча сетки ({@code winner} — id команды) или переигровка ({@code winner = 0}). */
    public record Judge(long id, int match, long winner) implements Net.C2S {
        public static void encode(Judge m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeVarInt(m.match);
            b.writeVarLong(m.winner);
        }

        public static Judge decode(FriendlyByteBuf b) {
            return new Judge(b.readVarLong(), b.readVarInt(), b.readVarLong());
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.range("id", id, 1, Long.MAX_VALUE),
                    Validate.range("match", match, 0, 1024),
                    Validate.range("winner", winner, 0, Long.MAX_VALUE));
        }

        @Override
        public void handle(ServerPlayer sender) {
            TournamentService.judge(sender, id, match, winner);
        }
    }

    /** Админ: статус турнира (регистрация, закрыть, старт, отмена). */
    public record SetStatus(long id, String status) implements Net.C2S {
        public static void encode(SetStatus m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.status, 16);
        }

        public static SetStatus decode(FriendlyByteBuf b) {
            return new SetStatus(b.readVarLong(), b.readUtf(16));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.range("id", id, 1, Long.MAX_VALUE), Validate.id("status", status, 16));
        }

        @Override
        public void handle(ServerPlayer sender) {
            TournamentService.status(sender, id, status);
        }
    }
}
