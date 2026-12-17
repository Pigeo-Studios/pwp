package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.RateLimiter;
import com.pwp.coreserver.social.FriendService;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Друзья ({@code docs/SOCIAL_PLAN.md} §6.2): типы данных {@link FriendService#TYPE} (друзья, заявки, блок-лист,
 * недавние) и {@link FriendService#CHAT_TYPE} (переписка, параметр {@code other}) и пакеты — одно действие на пакет.
 * Клиент шлёт только намерение (uuid/ник цели, текст); правила — core ({@code FriendRules}), фильтр и мут — сервер.
 */
public final class FriendData {
    private static final RateLimiter GUARD = new RateLimiter(400);
    private static final int MAX_DM = 256;
    /** «Слишком часто — подождите» (готовый ключ lang). */
    private static final String BUSY_KEY = "pwp_core.admin.error.busy";

    private FriendData() {}

    public static void registerData() {
        DataRequests.register(FriendService.TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                return FriendService.fetchState(p);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return FriendService.stateJson(p, response);
            }
        });
        DataRequests.register(FriendService.CHAT_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                String other = DataRequests.str(params, "other", "");
                // DataRequests.refresh шлёт пустые параметры — берём последнего собеседника игрока
                if (other.isEmpty()) other = LAST_CHAT.getOrDefault(p.getUUID(), "");
                else LAST_CHAT.put(p.getUUID(), other);
                return FriendService.fetchChat(p, other);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return response != null ? response.toString() : "{\"error\":true}";
            }
        });
    }

    /** С кем игрок последний раз открывал переписку (обновление после ЛС приходит без параметров). */
    private static final java.util.Map<java.util.UUID, String> LAST_CHAT =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Выход игрока: последний собеседник больше не нужен (карта не растёт). */
    public static void forget(java.util.UUID player) {
        LAST_CHAT.remove(player);
    }

    private static void act(ServerPlayer p, String action, JsonObject body) {
        if (!GUARD.tryAcquire(p.getStringUUID() + ":friend:" + action)) {
            com.pwp.api.util.PlayerFeedback.deny(p, BUSY_KEY);
            return;
        }
        FriendService.action(p, action, body);
    }

    private static JsonObject obj(String k, String v) {
        JsonObject o = new JsonObject();
        o.addProperty(k, v);
        return o;
    }

    private static String uuid(String v) {
        try {
            java.util.UUID.fromString(v);
            return v.length() == 36 ? null : "uuid: не uuid";
        } catch (IllegalArgumentException e) {
            return "uuid: не uuid";
        }
    }

    private static String nick(String v) {
        String t = Validate.text("name", v, 16);
        if (t != null) return t;
        for (char c : v.toCharArray()) {
            if (!(Character.isLetterOrDigit(c) || c == '_') || c > 127) return "name: недопустимый символ";
        }
        return null;
    }

    /** Заявка в друзья по нику (встречная заявка — сразу дружба). */
    public record Request(String name) implements Net.C2S {
        public static void encode(Request m, FriendlyByteBuf b) {
            b.writeUtf(m.name, 16);
        }

        public static Request decode(FriendlyByteBuf b) {
            return new Request(b.readUtf(16));
        }

        @Override
        public String validate() {
            return nick(name);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "request", obj("target", name));
        }
    }

    /** Ответ на заявку: принять или отклонить. */
    public record Answer(String from, boolean accept) implements Net.C2S {
        public static void encode(Answer m, FriendlyByteBuf b) {
            b.writeUtf(m.from, 36);
            b.writeBoolean(m.accept);
        }

        public static Answer decode(FriendlyByteBuf b) {
            return new Answer(b.readUtf(36), b.readBoolean());
        }

        @Override
        public String validate() {
            return uuid(from);
        }

        @Override
        public void handle(ServerPlayer sender) {
            JsonObject o = obj("from", from);
            o.addProperty("accept", accept);
            act(sender, "answer", o);
        }
    }

    /** С игроком: {@code cancel} (отозвать заявку), {@code remove} (из друзей), {@code unblock}. */
    public record Touch(String target, String action) implements Net.C2S {
        public static void encode(Touch m, FriendlyByteBuf b) {
            b.writeUtf(m.target, 36);
            b.writeUtf(m.action, 16);
        }

        public static Touch decode(FriendlyByteBuf b) {
            return new Touch(b.readUtf(36), b.readUtf(16));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.oneOf("action", action, "cancel", "remove", "unblock"), uuid(target));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, action, obj("target", target));
        }
    }

    /** Заблокировать (uuid из списков или ник): ни заявок, ни ЛС, ни приглашений в пати и клан. */
    public record Block(String target) implements Net.C2S {
        public static void encode(Block m, FriendlyByteBuf b) {
            b.writeUtf(m.target, 36);
        }

        public static Block decode(FriendlyByteBuf b) {
            return new Block(b.readUtf(36));
        }

        @Override
        public String validate() {
            return target.length() == 36 ? uuid(target) : nick(target);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "block", obj("target", target));
        }
    }

    /** Личное сообщение другу; {@code toName} — только для строки «[ЛС → ник]» самому отправителю. */
    public record Dm(String to, String toName, String text) implements Net.C2S {
        public static void encode(Dm m, FriendlyByteBuf b) {
            b.writeUtf(m.to, 36);
            b.writeUtf(m.toName, 16);
            b.writeUtf(m.text, MAX_DM);
        }

        public static Dm decode(FriendlyByteBuf b) {
            return new Dm(b.readUtf(36), b.readUtf(16), b.readUtf(MAX_DM));
        }

        @Override
        public String validate() {
            return Validate.first(uuid(to), nick(toName), Validate.text("text", text, MAX_DM));
        }

        @Override
        public void handle(ServerPlayer sender) {
            if (!GUARD.tryAcquire(sender.getStringUUID() + ":friend:dm")) {
                com.pwp.api.util.PlayerFeedback.deny(sender, BUSY_KEY);
                return;
            }
            FriendService.dm(sender, to, toName, text);
        }
    }

    /** «К другу»: из лобби — в его матч (где он, сервер спросит у core). */
    public record JoinFriend(String friend) implements Net.C2S {
        public static void encode(JoinFriend m, FriendlyByteBuf b) {
            b.writeUtf(m.friend, 36);
        }

        public static JoinFriend decode(FriendlyByteBuf b) {
            return new JoinFriend(b.readUtf(36));
        }

        @Override
        public String validate() {
            return uuid(friend);
        }

        @Override
        public void handle(ServerPlayer sender) {
            if (!GUARD.tryAcquire(sender.getStringUUID() + ":friend:join")) {
                com.pwp.api.util.PlayerFeedback.deny(sender, BUSY_KEY);
                return;
            }
            FriendService.joinFriend(sender, friend);
        }
    }
}
