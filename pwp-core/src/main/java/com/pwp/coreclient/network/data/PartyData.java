package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.RateLimiter;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Пати ({@code docs/SOCIAL_PLAN.md} §1): тип данных {@link #TYPE} и пакеты действий (один пакет — одно действие).
 * Клиент шлёт только намерение и ник/uuid/код; право, баланс и состав решает лобби ({@code PartyService}). Вне лобби
 * (матч-сервер) действия получают отказ «только в лобби».
 */
public final class PartyData {
    public static final String TYPE = "party";

    /** Антиспам действий пати на игрока. */
    private static final RateLimiter GUARD = new RateLimiter(400);

    private static final int MAX_NAME = 16;
    private static final int MAX_UUID = 36;
    private static final int MAX_CODE = 12;

    private PartyData() {}

    /** Сервер (общий setup): тип данных; на матче — {@code {"lobby":false}}. */
    public static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return com.pwp.api.ServerRole.isMatchServer()
                        ? "{\"lobby\":false}"
                        : com.pwp.lobby.party.PartyService.stateJson(p);
            }
        });
    }

    private static void act(ServerPlayer p, String action, Consumer<ServerPlayer> run) {
        if (!GUARD.tryAcquire(p.getStringUUID() + ":" + action)) return;
        if (com.pwp.api.ServerRole.isMatchServer()) {
            com.pwp.coreserver.community.ReportService.notice(
                    p,
                    net.minecraft.network.chat.Component.translatable("pwp_core.party.deny.not_lobby")
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    "error");
            return;
        }
        run.accept(p);
    }

    private static String nick(String v) {
        String t = Validate.text("name", v, MAX_NAME);
        if (t != null) return t;
        for (char c : v.toCharArray()) {
            if (!(Character.isLetterOrDigit(c) || c == '_') || c > 127) return "name: недопустимый символ";
        }
        return null;
    }

    private static String uuid(String v) {
        String t = Validate.text("uuid", v, MAX_UUID);
        if (t != null) return t;
        try {
            java.util.UUID.fromString(v);
            return null;
        } catch (IllegalArgumentException e) {
            return "uuid: не uuid";
        }
    }

    /** Создать пати. */
    public record Create() implements Net.C2S {
        public static void encode(Create m, FriendlyByteBuf b) {}

        public static Create decode(FriendlyByteBuf b) {
            return new Create();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "create", com.pwp.lobby.party.PartyService::create);
        }
    }

    /** Позвать игрока лобби по нику (из списка онлайна или введённому). */
    public record Invite(String name) implements Net.C2S {
        public static void encode(Invite m, FriendlyByteBuf b) {
            b.writeUtf(m.name, MAX_NAME);
        }

        public static Invite decode(FriendlyByteBuf b) {
            return new Invite(b.readUtf(MAX_NAME));
        }

        @Override
        public String validate() {
            return nick(name);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "invite", p -> com.pwp.lobby.party.PartyService.invite(p, name));
        }
    }

    /** Ответ на приглашение. */
    public record Answer(boolean accept) implements Net.C2S {
        public static void encode(Answer m, FriendlyByteBuf b) {
            b.writeBoolean(m.accept);
        }

        public static Answer decode(FriendlyByteBuf b) {
            return new Answer(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "answer", p -> com.pwp.lobby.party.PartyService.answer(p, accept));
        }
    }

    /** Войти по коду пати. */
    public record JoinCode(String code) implements Net.C2S {
        public static void encode(JoinCode m, FriendlyByteBuf b) {
            b.writeUtf(m.code, MAX_CODE);
        }

        public static JoinCode decode(FriendlyByteBuf b) {
            return new JoinCode(b.readUtf(MAX_CODE));
        }

        @Override
        public String validate() {
            return Validate.text("code", code, MAX_CODE);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "code", p -> com.pwp.lobby.party.PartyService.joinByCode(p, code));
        }
    }

    /** Выйти из пати. */
    public record Leave() implements Net.C2S {
        public static void encode(Leave m, FriendlyByteBuf b) {}

        public static Leave decode(FriendlyByteBuf b) {
            return new Leave();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "leave", com.pwp.lobby.party.PartyService::leave);
        }
    }

    /** Исключить участника (лидер). */
    public record Kick(String id) implements Net.C2S {
        public static void encode(Kick m, FriendlyByteBuf b) {
            b.writeUtf(m.id, MAX_UUID);
        }

        public static Kick decode(FriendlyByteBuf b) {
            return new Kick(b.readUtf(MAX_UUID));
        }

        @Override
        public String validate() {
            return uuid(id);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "kick", p -> com.pwp.lobby.party.PartyService.kick(p, id));
        }
    }

    /** Передать лидерство (лидер). */
    public record Promote(String id) implements Net.C2S {
        public static void encode(Promote m, FriendlyByteBuf b) {
            b.writeUtf(m.id, MAX_UUID);
        }

        public static Promote decode(FriendlyByteBuf b) {
            return new Promote(b.readUtf(MAX_UUID));
        }

        @Override
        public String validate() {
            return uuid(id);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "promote", p -> com.pwp.lobby.party.PartyService.promote(p, id));
        }
    }

    /** Сменить код пати (лидер). */
    public record NewCode() implements Net.C2S {
        public static void encode(NewCode m, FriendlyByteBuf b) {}

        public static NewCode decode(FriendlyByteBuf b) {
            return new NewCode();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "newcode", com.pwp.lobby.party.PartyService::newCode);
        }
    }

    /** Распустить пати (лидер). */
    public record Disband() implements Net.C2S {
        public static void encode(Disband m, FriendlyByteBuf b) {}

        public static Disband decode(FriendlyByteBuf b) {
            return new Disband();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "disband", com.pwp.lobby.party.PartyService::disband);
        }
    }

    /** «Ищу пати» вкл/выкл (волна 3Б, M): свой выбор, сам снимается в пати и вне сети — решает core. */
    public record Lfg(boolean on) implements Net.C2S {
        public static void encode(Lfg m, FriendlyByteBuf b) {
            b.writeBoolean(m.on);
        }

        public static Lfg decode(FriendlyByteBuf b) {
            return new Lfg(b.readBoolean());
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "lfg", p -> com.pwp.lobby.party.PartyService.lfg(p, on));
        }
    }

    /** «По одному» в очереди матча (лидер). */
    public record Split() implements Net.C2S {
        public static void encode(Split m, FriendlyByteBuf b) {}

        public static Split decode(FriendlyByteBuf b) {
            return new Split();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "split", com.pwp.lobby.party.PartyService::split);
        }
    }
}
