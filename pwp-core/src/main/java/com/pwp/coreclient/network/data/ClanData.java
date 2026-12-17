package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.RateLimiter;
import com.pwp.coreserver.social.ClanService;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Кланы ({@code docs/SOCIAL_PLAN.md} §2): типы данных {@link ClanService#TYPE} (мой клан, приглашения, чат) и
 * {@link ClanService#LIST_TYPE} (рейтинг/поиск, параметр {@code q}) и пакеты действий — одно действие на пакет.
 * Клиент шлёт только намерение и строки ввода; права и правила проверяет core ({@code ClanRules}), фильтр — сервер.
 */
public final class ClanData {
    private static final RateLimiter GUARD = new RateLimiter(500);
    private static final int MAX_TAG = 8;
    private static final int MAX_NAME = 32;
    private static final int MAX_DESC = 240;
    private static final int MAX_CHAT = 256;

    private ClanData() {}

    public static void registerData() {
        DataRequests.register(ClanService.TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                return ClanService.fetchState(p);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return ClanService.stateJson(p, response);
            }
        });
        DataRequests.register(ClanService.JOURNAL_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                return ClanService.fetchJournal(p);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return CoreApi.isSuccess(response) && response.get("data").isJsonObject()
                        ? response.getAsJsonObject("data").toString()
                        : "{\"entries\":[],\"error\":true}";
            }
        });
        DataRequests.register(ClanService.LIST_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject params) {
                String q = DataRequests.str(params, "q", "");
                return CoreApi.clanList(q.length() > 24 ? q.substring(0, 24) : q);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject params, JsonObject response) {
                return CoreApi.isSuccess(response) ? response.toString() : "{\"data\":[],\"error\":true}";
            }
        });
    }

    private static void act(ServerPlayer p, String action, JsonObject body) {
        if (!GUARD.tryAcquire(p.getStringUUID() + ":clan:" + action)) {
            // как у друзей (FriendData): отказ с причиной, а не тишина
            com.pwp.api.util.PlayerFeedback.deny(p, "pwp_core.admin.error.busy");
            return;
        }
        ClanService.action(p, action, body);
    }

    private static JsonObject obj(Object... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            Object v = kv[i + 1];
            if (v instanceof String s) o.addProperty((String) kv[i], s);
            else if (v instanceof Number n) o.addProperty((String) kv[i], n);
            else if (v instanceof Boolean b) o.addProperty((String) kv[i], b);
        }
        return o;
    }

    private static String nick(String v) {
        String t = Validate.text("name", v, 16);
        if (t != null) return t;
        for (char c : v.toCharArray()) {
            if (!(Character.isLetterOrDigit(c) || c == '_') || c > 127) return "name: недопустимый символ";
        }
        return null;
    }

    /** Создать клан. */
    public record Create(String tag, String name) implements Net.C2S {
        public static void encode(Create m, FriendlyByteBuf b) {
            b.writeUtf(m.tag, MAX_TAG);
            b.writeUtf(m.name, MAX_NAME);
        }

        public static Create decode(FriendlyByteBuf b) {
            return new Create(b.readUtf(MAX_TAG), b.readUtf(MAX_NAME));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.text("tag", tag, MAX_TAG), Validate.text("name", name, MAX_NAME));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "create", obj("tag", tag, "name", name));
        }
    }

    /** Пригласить игрока по нику (офицер+). */
    public record Invite(String name) implements Net.C2S {
        public static void encode(Invite m, FriendlyByteBuf b) {
            b.writeUtf(m.name, 16);
        }

        public static Invite decode(FriendlyByteBuf b) {
            return new Invite(b.readUtf(16));
        }

        @Override
        public String validate() {
            return nick(name);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "invite", obj("target", name));
        }
    }

    /** Подать заявку в клан по тегу. */
    public record Apply(String tag) implements Net.C2S {
        public static void encode(Apply m, FriendlyByteBuf b) {
            b.writeUtf(m.tag, MAX_TAG);
        }

        public static Apply decode(FriendlyByteBuf b) {
            return new Apply(b.readUtf(MAX_TAG));
        }

        @Override
        public String validate() {
            return Validate.text("tag", tag, MAX_TAG);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "apply", obj("tag", tag));
        }
    }

    /** Ответ на приглашение/заявку (принять, отклонить, отозвать). */
    public record Answer(long id, boolean accept) implements Net.C2S {
        public static void encode(Answer m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeBoolean(m.accept);
        }

        public static Answer decode(FriendlyByteBuf b) {
            return new Answer(b.readVarLong(), b.readBoolean());
        }

        @Override
        public String validate() {
            return Validate.range("id", id, 1, Long.MAX_VALUE);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "answer", obj("id", id, "accept", accept));
        }
    }

    /** Боец: исключить, повысить, понизить, передать главу, снять мут (мут со сроком — {@link Mute}). */
    public record Member(String uuid, String action) implements Net.C2S {
        public static void encode(Member m, FriendlyByteBuf b) {
            b.writeUtf(m.uuid, 36);
            b.writeUtf(m.action, 16);
        }

        public static Member decode(FriendlyByteBuf b) {
            return new Member(b.readUtf(36), b.readUtf(16));
        }

        @Override
        public String validate() {
            String t = Validate.oneOf("action", action, "kick", "promote", "demote", "transfer", "unmute");
            if (t != null) return t;
            try {
                java.util.UUID.fromString(uuid);
                return null;
            } catch (IllegalArgumentException e) {
                return "uuid: не uuid";
            }
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "member", obj("target", uuid, "action", action));
        }
    }

    /** Выйти из клана. */
    public record Leave() implements Net.C2S {
        public static void encode(Leave m, FriendlyByteBuf b) {}

        public static Leave decode(FriendlyByteBuf b) {
            return new Leave();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "leave", new JsonObject());
        }
    }

    /** Распустить клан (глава). */
    public record Disband() implements Net.C2S {
        public static void encode(Disband m, FriendlyByteBuf b) {}

        public static Disband decode(FriendlyByteBuf b) {
            return new Disband();
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "disband", new JsonObject());
        }
    }

    /** Описание и «набор открыт» (глава). */
    public record Edit(String description, boolean recruiting) implements Net.C2S {
        public static void encode(Edit m, FriendlyByteBuf b) {
            b.writeUtf(m.description, MAX_DESC);
            b.writeBoolean(m.recruiting);
        }

        public static Edit decode(FriendlyByteBuf b) {
            return new Edit(b.readUtf(MAX_DESC), b.readBoolean());
        }

        @Override
        public String validate() {
            return Validate.optionalText("description", description, MAX_DESC);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "edit", obj("description", description, "recruiting", recruiting));
        }
    }

    /** Переименовать (на модерацию). */
    public record Rename(String tag, String name) implements Net.C2S {
        public static void encode(Rename m, FriendlyByteBuf b) {
            b.writeUtf(m.tag, MAX_TAG);
            b.writeUtf(m.name, MAX_NAME);
        }

        public static Rename decode(FriendlyByteBuf b) {
            return new Rename(b.readUtf(MAX_TAG), b.readUtf(MAX_NAME));
        }

        @Override
        public String validate() {
            return Validate.first(Validate.text("tag", tag, MAX_TAG), Validate.text("name", name, MAX_NAME));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "rename", obj("tag", tag, "name", name));
        }
    }

    /** Сообщение в чат клана. */
    public record Chat(String text) implements Net.C2S {
        public static void encode(Chat m, FriendlyByteBuf b) {
            b.writeUtf(m.text, MAX_CHAT);
        }

        public static Chat decode(FriendlyByteBuf b) {
            return new Chat(b.readUtf(MAX_CHAT));
        }

        @Override
        public String validate() {
            return Validate.text("text", text, MAX_CHAT);
        }

        @Override
        public void handle(ServerPlayer sender) {
            ClanService.chat(sender, text);
        }
    }

    // ── «Соц-2» (docs/SOCIAL_PLAN.md §6.3): цвет тега, вызовы клан на клан ──

    /** Цвет тега (глава; номер из {@code ClanLevels.TAG_COLORS}, доступность по уровню — core). */
    public record Color(int color) implements Net.C2S {
        public static void encode(Color m, FriendlyByteBuf b) {
            b.writeVarInt(m.color);
        }

        public static Color decode(FriendlyByteBuf b) {
            return new Color(b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.range("color", color, 0, com.pwp.api.social.ClanLevels.TAG_COLORS.length - 1);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "color", obj("color", color));
        }
    }

    /** Вид тега (заместитель+): строка {@code TagStyle.encode}; открытия по уровню проверяет core. */
    public record Style(String style) implements Net.C2S {
        public static void encode(Style m, FriendlyByteBuf b) {
            b.writeUtf(m.style, 40);
        }

        public static Style decode(FriendlyByteBuf b) {
            return new Style(b.readUtf(40));
        }

        @Override
        public String validate() {
            com.pwp.api.social.TagStyle t = com.pwp.api.social.TagStyle.parse(style, -1);
            return style != null && t.encode().equals(style) ? null : "style";
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "style", obj("style", style));
        }
    }

    /** Герб клана (заместитель+): строка {@code ClanEmblem.encode}; открытия по уровню проверяет core. */
    public record Emblem(String emblem) implements Net.C2S {
        public static void encode(Emblem m, FriendlyByteBuf b) {
            b.writeUtf(m.emblem, 40);
        }

        public static Emblem decode(FriendlyByteBuf b) {
            return new Emblem(b.readUtf(40));
        }

        @Override
        public String validate() {
            return emblem != null
                            && com.pwp.api.social.ClanEmblem.parse(emblem)
                                    .encode()
                                    .equals(emblem)
                    ? null
                    : "emblem";
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "emblem", obj("emblem", emblem));
        }
    }

    /** Вызвать клан по тегу на матч N на N (офицер+). */
    public record Challenge(String tag, int teamSize) implements Net.C2S {
        public static void encode(Challenge m, FriendlyByteBuf b) {
            b.writeUtf(m.tag, MAX_TAG);
            b.writeVarInt(m.teamSize);
        }

        public static Challenge decode(FriendlyByteBuf b) {
            return new Challenge(b.readUtf(MAX_TAG), b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.first(Validate.text("tag", tag, MAX_TAG), Validate.range("teamSize", teamSize, 2, 50));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "challenge", obj("tag", tag, "teamSize", teamSize));
        }
    }

    /** Ответ на вызов: принять/отклонить (вызванный клан) или отозвать (вызвавший). */
    public record ChallengeAnswer(long id, boolean accept) implements Net.C2S {
        public static void encode(ChallengeAnswer m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeBoolean(m.accept);
        }

        public static ChallengeAnswer decode(FriendlyByteBuf b) {
            return new ChallengeAnswer(b.readVarLong(), b.readBoolean());
        }

        @Override
        public String validate() {
            return Validate.range("id", id, 1, Long.MAX_VALUE);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "challenge/answer", obj("id", id, "accept", accept));
        }
    }

    /** «В бой» по принятому вызову: составы закрываются, лобби поднимает матч (как у турнира). */
    public record ChallengeStart(long id) implements Net.C2S {
        public static void encode(ChallengeStart m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
        }

        public static ChallengeStart decode(FriendlyByteBuf b) {
            return new ChallengeStart(b.readVarLong());
        }

        @Override
        public String validate() {
            return Validate.range("id", id, 1, Long.MAX_VALUE);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "challenge/start", obj("id", id));
        }
    }

    // ── «Соц-3» (docs/CLAN_ROLES_PLAN.md): мут в чате клана, объявление, политика набора, заявка с «о себе» ──

    private static String uuidCheck(String uuid) {
        try {
            java.util.UUID.fromString(uuid);
            return null;
        } catch (IllegalArgumentException e) {
            return "uuid: не uuid";
        }
    }

    /** Закрыть бойцу чат клана на срок из {@code ClanRules.muteMinutes()} (офицер+ над младшим). */
    public record Mute(String uuid, int minutes) implements Net.C2S {
        public static void encode(Mute m, FriendlyByteBuf b) {
            b.writeUtf(m.uuid, 36);
            b.writeVarInt(m.minutes);
        }

        public static Mute decode(FriendlyByteBuf b) {
            return new Mute(b.readUtf(36), b.readVarInt());
        }

        @Override
        public String validate() {
            if (!com.pwp.api.social.ClanRules.muteMinutesValid(minutes)) return "minutes: не из списка";
            return uuidCheck(uuid);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "member", obj("target", uuid, "action", "mute", "minutes", minutes));
        }
    }

    /** Объявление клана (офицер+); пустая строка — снять. */
    public record Motd(String text) implements Net.C2S {
        public static void encode(Motd m, FriendlyByteBuf b) {
            b.writeUtf(m.text, com.pwp.api.social.ClanRules.MOTD_MAX);
        }

        public static Motd decode(FriendlyByteBuf b) {
            return new Motd(b.readUtf(com.pwp.api.social.ClanRules.MOTD_MAX));
        }

        @Override
        public String validate() {
            return Validate.optionalText("text", text, com.pwp.api.social.ClanRules.MOTD_MAX);
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "motd", obj("text", text));
        }
    }

    /** Выбрать контракт недели ({@code ClanContracts}, офицер+): вид — id из вариантов недели; право проверяет core. */
    public record Contract(String kind) implements Net.C2S {
        public static void encode(Contract m, FriendlyByteBuf b) {
            b.writeUtf(m.kind, 16);
        }

        public static Contract decode(FriendlyByteBuf b) {
            return new Contract(b.readUtf(16));
        }

        @Override
        public String validate() {
            return com.pwp.api.social.ClanContracts.Kind.byId(kind) == null ? "kind: нет такого контракта" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "contract", obj("kind", kind));
        }
    }

    /** Политика набора ({@code ClanJoinPolicy.Policy}, номер) и минимальный уровень (заместитель+). */
    public record Settings(int policy, int minLevel) implements Net.C2S {
        public static void encode(Settings m, FriendlyByteBuf b) {
            b.writeVarInt(m.policy);
            b.writeVarInt(m.minLevel);
        }

        public static Settings decode(FriendlyByteBuf b) {
            return new Settings(b.readVarInt(), b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.range("policy", policy, 0, com.pwp.api.social.ClanJoinPolicy.Policy.values().length - 1),
                    Validate.range("minLevel", minLevel, 1, com.pwp.api.social.ClanRules.MIN_JOIN_LEVEL_MAX));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "settings", obj("policy", policy, "minLevel", minLevel));
        }
    }

    /** Заявка в клан с коротким «о себе» (видят офицеры). Открытый клан принимает сразу. */
    public record ApplyNote(String tag, String message) implements Net.C2S {
        public static void encode(ApplyNote m, FriendlyByteBuf b) {
            b.writeUtf(m.tag, MAX_TAG);
            b.writeUtf(m.message, com.pwp.api.social.ClanRules.JOIN_MESSAGE_MAX);
        }

        public static ApplyNote decode(FriendlyByteBuf b) {
            return new ApplyNote(b.readUtf(MAX_TAG), b.readUtf(com.pwp.api.social.ClanRules.JOIN_MESSAGE_MAX));
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.text("tag", tag, MAX_TAG),
                    Validate.optionalText("message", message, com.pwp.api.social.ClanRules.JOIN_MESSAGE_MAX));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(sender, "apply", obj("tag", tag, "message", message));
        }
    }
}
