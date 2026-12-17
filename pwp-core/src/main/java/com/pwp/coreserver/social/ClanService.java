package com.pwp.coreserver.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreserver.community.ChatGuard;
import com.pwp.coreserver.community.ReportService;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Кланы на игровом сервере (лобби и матч, {@code docs/SOCIAL_PLAN.md} §2). Хранит core ({@code ClanController}); здесь —
 * кэш тегов игроков онлайн (Tab, чат), действия из GUI (право и правила проверяет core по {@code ClanRules}),
 * фильтр тега/имени и чата ({@link ChatGuard}) и чат клана: своё — сразу бойцам на этом сервере, чужие серверы —
 * опрос core раз в {@link #FEED_MS}. Болванчики кланов не имеют ({@code Bots.isBot}).
 */
public final class ClanService {
    public static final String TYPE = "clan";
    public static final String LIST_TYPE = "clanList";
    /** Журнал клана (офицер+, {@code ClanRules.Action.VIEW_JOURNAL}): последние события вместе с модерацией. */
    public static final String JOURNAL_TYPE = "clanJournal";

    private static final long FEED_MS = 3_000L;
    private static final Pattern CODE = Pattern.compile("[a-z_]{1,32}");
    private static final Set<String> ACTIONS = Set.of(
            "create",
            "invite",
            "apply",
            "answer",
            "member",
            "leave",
            "disband",
            "edit",
            "settings",
            "motd",
            "contract",
            "rename",
            "color",
            "style",
            "emblem",
            "challenge",
            "challenge/answer",
            "challenge/start");

    /**
     * Клан игрока онлайн: тег, id (для чата), цвет тега ({@code ClanLevels.TAG_COLORS}, Соц-2) и вид тега ({@link
     * com.pwp.api.social.TagStyle}; core отдаёт уже разрешённый уровнем).
     */
    public record Info(long clanId, String tag, int color, com.pwp.api.social.TagStyle style) {
        public Info(long clanId, String tag, int color) {
            this(clanId, tag, color, com.pwp.api.social.TagStyle.solid(color));
        }

        public int rgb() {
            return com.pwp.api.social.ClanLevels.rgb(color);
        }
    }

    private static final Map<UUID, Info> INFO = new ConcurrentHashMap<>();
    /** Свои сообщения: показ ответом на отправку или лентой — что раньше, второе не дублирует. */
    private static final com.pwp.api.chat.EchoDedupe SENT = new com.pwp.api.chat.EchoDedupe();

    private static long nextFeed;
    private static boolean feedInFlight;
    /** Последний известный id чата кланов; -1 — узнать заново (нет кланов онлайн или старт). */
    private static long lastChatId = -1;

    // ───────────────────────────── кэш тегов ─────────────────────────────

    /** Тег клана игрока онлайн или null. */
    public static String tagOf(UUID uuid) {
        Info i = INFO.get(uuid);
        return i == null ? null : i.tag();
    }

    /** «[TAG] Ник» или просто ник. */
    public static String tagged(UUID uuid, String name) {
        String tag = tagOf(uuid);
        return tag == null ? name : "[" + tag + "] " + name;
    }

    public static Info infoOf(UUID uuid) {
        return INFO.get(uuid);
    }

    /** RGB цвета тега игрока онлайн или -1 (нет клана). */
    public static int colorOf(UUID uuid) {
        Info i = INFO.get(uuid);
        return i == null ? -1 : i.rgb();
    }

    /** «[TAG] » цветом клана + ник (чат отряда и команды); без клана — просто ник. */
    public static Component taggedName(UUID uuid, String name) {
        Info i = INFO.get(uuid);
        if (i == null) return Component.literal(name);
        return tagComponent(i.style(), i.tag()).append(" ").append(Component.literal(name));
    }

    /**
     * Тег в рамке вида клана буква за буквой — застывший кадр ({@code still}): ванильный чат и Tab не анимируются,
     * анимацию рисует клиент на экранах PWP ({@code CosmeticBadges.drawTag}).
     */
    public static net.minecraft.network.chat.MutableComponent tagComponent(
            com.pwp.api.social.TagStyle style, String tag) {
        String s = style.framed(tag);
        int len = s.codePointCount(0, s.length());
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        int i = 0;
        for (int off = 0; off < s.length(); i++) {
            int cp = s.codePointAt(off);
            int rgb = style.rgbAt(i, len, 0, true);
            out.append(Component.literal(new String(Character.toChars(cp))).withStyle(st -> st.withColor(rgb)));
            off += Character.charCount(cp);
        }
        return out;
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && !Bots.isBot(p)) reload(p, true);
    }

    @SubscribeEvent
    public void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        INFO.remove(e.getEntity().getUUID());
    }

    /** Перечитать клан игрока из core; {@code greet} — при входе напомнить о приглашениях. */
    public static void reload(ServerPlayer p, boolean greet) {
        if (!CoreApi.isConfigured()) return;
        ServerThread.thenForPlayer(CoreApi.clanMe(p.getStringUUID()), p, (online, resp) -> {
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            if (d == null) return;
            apply(online.getUUID(), d);
            if (greet) greetClan(online, d);
            if (greet) {
                int invites = 0;
                if (d.has("requests") && d.get("requests").isJsonArray()) {
                    for (JsonElement r : d.getAsJsonArray("requests")) {
                        if ("invite".equals(str(r.getAsJsonObject(), "kind"))) invites++;
                    }
                }
                if (invites > 0) {
                    online.sendSystemMessage(Component.translatable("pwp_core.clan.chat.invites", invites)
                            .withStyle(ChatFormatting.AQUA));
                }
            }
        });
    }

    /** При входе: объявление клана (раз за вход) и, если клан заморожен модерацией, — причина. */
    private static void greetClan(ServerPlayer p, JsonObject me) {
        JsonObject clan = me.has("clan") && me.get("clan").isJsonObject() ? me.getAsJsonObject("clan") : null;
        if (clan == null) return;
        String tag = str(clan, "tag");
        String motd = str(clan, "motd");
        if (!motd.isBlank()) {
            Component line = Component.translatable("pwp_core.clan.chat.motd", tag, motd, str(clan, "motdBy"))
                    .withStyle(ChatFormatting.GOLD);
            p.sendSystemMessage(line);
            ReportService.notice(p, line, "info");
        }
        String frozen = str(clan, "frozenReason");
        if (!frozen.isBlank()) {
            p.sendSystemMessage(Component.translatable("pwp_core.clan.chat.frozen", tag, frozen)
                    .withStyle(ChatFormatting.RED));
        }
    }

    private static void apply(UUID uuid, JsonObject me) {
        JsonObject clan = me.has("clan") && me.get("clan").isJsonObject() ? me.getAsJsonObject("clan") : null;
        if (clan == null) INFO.remove(uuid);
        else
            INFO.put(
                    uuid,
                    new Info(
                            clan.get("id").getAsLong(),
                            str(clan, "tag"),
                            clan.has("tagColor") ? clan.get("tagColor").getAsInt() : 0,
                            com.pwp.api.social.TagStyle.parse(
                                    str(clan, "tagStyle"),
                                    clan.has("tagColor") ? clan.get("tagColor").getAsInt() : 0)));
    }

    /**
     * После действия модерации: перечитать клан у всех его бойцов на этом сервере и у цели (исключённого, нового главы)
     * — тег в Tab и чате, заморозка и роль меняются сразу.
     */
    public static void afterModeration(MinecraftServer server, long clanId, String target) {
        for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
            Info i = INFO.get(p.getUUID());
            boolean member = i != null && i.clanId() == clanId;
            if ((member || p.getStringUUID().equalsIgnoreCase(target)) && !Bots.isBot(p)) {
                reload(p, false);
                DataRequests.refresh(p, TYPE);
            }
        }
    }

    private static void reloadIfOnline(MinecraftServer server, String uuid, String toastKey, Object... args) {
        if (uuid == null || uuid.isEmpty()) return;
        ServerPlayer t;
        try {
            t = server.getPlayerList().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            return;
        }
        if (t == null || Bots.isBot(t)) return;
        reload(t, false);
        DataRequests.refresh(t, TYPE);
        if (toastKey != null)
            ReportService.notice(t, Component.translatable(toastKey, args).withStyle(ChatFormatting.AQUA), "info");
    }

    // ───────────────────────────── данные для экрана ─────────────────────────────

    /** Тип {@link #TYPE}: клан, приглашения/заявки, чат (последние 50). */
    public static CompletableFuture<JsonObject> fetchState(ServerPlayer p) {
        if (Bots.isBot(p) || !CoreApi.isConfigured()) return DataRequests.empty();
        return CoreApi.clanMe(p.getStringUUID()).thenCompose(me -> {
            JsonObject d = CoreApi.isSuccess(me) ? CoreApi.dataObject(me) : null;
            if (d == null) return CompletableFuture.completedFuture((JsonObject) null);
            JsonObject clan = d.has("clan") && d.get("clan").isJsonObject() ? d.getAsJsonObject("clan") : null;
            if (clan == null) return CompletableFuture.completedFuture(d);
            return CoreApi.clanChatHistory(clan.get("id").getAsLong()).thenApply(chat -> {
                JsonElement msgs = CoreApi.isSuccess(chat) ? chat.get("data") : null;
                d.add("chat", msgs != null && msgs.isJsonArray() ? msgs : new JsonArray());
                return d;
            });
        });
    }

    public static String stateJson(ServerPlayer p, JsonObject state) {
        if (state == null) return "{\"error\":true}";
        apply(p.getUUID(), state);
        return state.toString();
    }

    /** Тип {@link #JOURNAL_TYPE}: журнал клана из core (право проверяет core). */
    public static CompletableFuture<JsonObject> fetchJournal(ServerPlayer p) {
        if (Bots.isBot(p) || !CoreApi.isConfigured()) return DataRequests.empty();
        return CoreApi.clanJournal(p.getStringUUID());
    }

    // ───────────────────────────── действия ─────────────────────────────

    /** Действие из GUI/команды; тело — поля действия, {@code uuid} ставится здесь. */
    public static void action(ServerPlayer p, String action, JsonObject body) {
        if (!ACTIONS.contains(action) || Bots.isBot(p)) return;
        if (!CoreApi.isConfigured()) {
            deny(p, "offline");
            return;
        }
        if (action.equals("create") || action.equals("rename")) {
            // тег и имя видят все — тот же фильтр, что у чата
            if (!ChatGuard.isClean(str(body, "tag")) || !ChatGuard.isClean(str(body, "name"))) {
                deny(p, "bad_words");
                return;
            }
        }
        // тексты, которые увидят другие: описание, объявление, «о себе» в заявке
        for (String field : new String[] {"description", "text", "message"}) {
            if (body.has(field) && !ChatGuard.isClean(str(body, field))) {
                deny(p, "bad_words");
                return;
            }
        }
        Info before = INFO.get(p.getUUID());
        body.addProperty("uuid", p.getStringUUID());
        // политика набора и мин. уровень — тот же эндпоинт, что описание (core различает по полям)
        String endpoint = action.equals("settings") ? "edit" : action;
        ServerThread.thenForPlayer(CoreApi.clanAction(endpoint, body), p, (online, resp) -> {
            if (resp == null) {
                deny(online, "offline");
                return;
            }
            if (!CoreApi.isSuccess(resp)) {
                String code = resp.has("error") && !resp.get("error").isJsonNull()
                        ? resp.get("error").getAsString()
                        : "";
                deny(online, code);
                return;
            }
            JsonObject d = CoreApi.dataObject(resp);
            String ok = action.equals("member") ? "member." + str(body, "action") : action.replace('/', '_');
            if (action.equals("apply")
                    && d != null
                    && d.has("joined")
                    && d.get("joined").getAsBoolean()) ok = "joined";
            if (action.equals("motd") && str(body, "text").isBlank()) ok = "motd_cleared";
            if (action.equals("answer"))
                ok = d != null && d.has("joined") && d.get("joined").getAsBoolean() ? "joined" : "answered";
            if (action.equals("challenge/answer"))
                ok = body.has("accept") && body.get("accept").getAsBoolean()
                        ? "challenge_accepted"
                        : "challenge_declined";
            ReportService.notice(
                    online,
                    Component.translatable("pwp_core.clan.ok." + ok).withStyle(ChatFormatting.GREEN),
                    "success");
            after(online, action, body, d, before);
            reload(online, false);
            DataRequests.refresh(online, TYPE);
        });
    }

    /** Кого ещё задело действие: сообщить и перечитать, если он на этом сервере. */
    private static void after(ServerPlayer actor, String action, JsonObject body, JsonObject d, Info before) {
        MinecraftServer server = actor.server;
        String tag = before == null ? "" : before.tag();
        switch (action) {
            case "invite" -> {
                if (d != null) {
                    String target = str(d, "target");
                    reloadIfOnline(server, target, "pwp_core.clan.toast.invited", tag);
                    tellIfOnline(
                            server,
                            target,
                            Component.translatable(
                                    "pwp_core.clan.chat.invited",
                                    tag,
                                    actor.getGameProfile().getName()));
                }
            }
            case "answer" -> {
                if (d != null && !str(d, "player").equalsIgnoreCase(actor.getStringUUID())) {
                    boolean joined = d.has("joined") && d.get("joined").getAsBoolean();
                    reloadIfOnline(
                            server,
                            str(d, "player"),
                            joined ? "pwp_core.clan.toast.accepted" : null,
                            str(d, "clanTag"));
                }
            }
            case "member" -> {
                if (d != null) {
                    String act = str(body, "action");
                    String toast =
                            switch (act) {
                                case "kick" -> "pwp_core.clan.toast.kicked";
                                case "mute" -> "pwp_core.clan.toast.muted";
                                case "unmute" -> "pwp_core.clan.toast.unmuted";
                                default -> "pwp_core.clan.toast.role";
                            };
                    if (act.equals("mute")) reloadIfOnline(server, str(d, "target"), toast, tag, str(body, "minutes"));
                    else reloadIfOnline(server, str(d, "target"), toast, tag);
                }
            }
            case "color", "style", "emblem" -> {
                // новый цвет тега — всем бойцам клана на этом сервере (Tab и чат)
                if (before == null) return;
                for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
                    Info i = INFO.get(p.getUUID());
                    if (p != actor && i != null && i.clanId() == before.clanId()) reload(p, false);
                }
            }
            case "disband" -> {
                if (before == null) return;
                for (ServerPlayer p : new ArrayList<>(server.getPlayerList().getPlayers())) {
                    Info i = INFO.get(p.getUUID());
                    if (p != actor && i != null && i.clanId() == before.clanId())
                        reloadIfOnline(server, p.getStringUUID(), "pwp_core.clan.toast.disbanded", tag);
                }
            }
            default -> {}
        }
    }

    private static void tellIfOnline(MinecraftServer server, String uuid, Component line) {
        try {
            ServerPlayer t = server.getPlayerList().getPlayer(UUID.fromString(uuid));
            if (t != null) t.sendSystemMessage(line.copy().withStyle(ChatFormatting.AQUA));
        } catch (IllegalArgumentException e) {
            // core вернул не uuid — сообщать некому
        }
    }

    public static void deny(ServerPlayer p, String code) {
        String c = code != null && CODE.matcher(code).matches() ? code : "unknown";
        ReportService.notice(
                p, Component.translatable("pwp_core.clan.deny." + c).withStyle(ChatFormatting.RED), "error");
    }

    // ───────────────────────────── чат клана ─────────────────────────────

    /** Сообщение в чат клана (экран «Клан» или {@code /cc}). */
    public static void chat(ServerPlayer p, String raw) {
        if (Bots.isBot(p)) return;
        Info i = INFO.get(p.getUUID());
        if (i == null) {
            deny(p, "not_member");
            return;
        }
        String text = ChatGuard.filter(p, raw);
        if (text == null || text.isBlank()) return;
        JsonObject body = new JsonObject();
        body.addProperty("uuid", p.getStringUUID());
        body.addProperty("name", p.getGameProfile().getName());
        body.addProperty("text", text);
        String name = p.getGameProfile().getName();
        ServerThread.thenOnServer(CoreApi.clanAction("chat", body), p.server, resp -> {
            if (!CoreApi.isSuccess(resp)) {
                ServerPlayer online = p.server.getPlayerList().getPlayer(p.getUUID());
                if (online != null)
                    deny(
                            online,
                            resp != null && resp.has("error")
                                    ? resp.get("error").getAsString()
                                    : "offline");
                return;
            }
            JsonObject d = CoreApi.dataObject(resp);
            if (d == null || !d.has("id") || !d.get("id").isJsonPrimitive()) return;
            long id = d.get("id").getAsLong();
            // лента могла принести эту строку раньше ответа — тогда она уже показана
            if (!SENT.claimOwn(id)) return;
            ServerPlayer author = online(p);
            for (ServerPlayer m : members(p.server, i.clanId())) {
                // заблокировавший автора его строк не видит (как в бою — PacketSquadChat.blocked)
                if (m != author && FriendService.blocks(m.getUUID(), author.getUUID())) continue;
                com.pwp.coreserver.chat.ChatLines.send(m, com.pwp.api.chat.ChatChannel.CLAN, author, text);
            }
        });
    }

    /** Событие клана из ленты core ({@code sys}: «вид|кто|кого|число», {@code ClanRepository.history}) — системной строкой. */
    static Component eventLine(String text) {
        return com.pwp.api.social.ClanFeedText.ofLine(text).copy().withStyle(ChatFormatting.GOLD);
    }

    /** Свой автор мог выйти, пока core отвечал: строку всё равно доставить (без ссылки на ушедшего — тот же объект). */
    private static ServerPlayer online(ServerPlayer p) {
        ServerPlayer o = p.server.getPlayerList().getPlayer(p.getUUID());
        return o != null ? o : p;
    }

    private static List<ServerPlayer> members(MinecraftServer server, long clanId) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Info i = INFO.get(p.getUUID());
            if (i != null && i.clanId() == clanId) out.add(p);
        }
        return out;
    }

    private static void deliver(MinecraftServer server, long clanId, Component line) {
        Component l = line.copy().withStyle(s -> s.getColor() == null ? s.withColor(ChatFormatting.AQUA) : s);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Info i = INFO.get(p.getUUID());
            if (i != null && i.clanId() == clanId) p.sendSystemMessage(l);
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || feedInFlight || !CoreApi.isConfigured()) return;
        long now = GameClock.realMillis();
        if (now < nextFeed) return;
        nextFeed = now + FEED_MS;
        MinecraftServer server = event.getServer();
        Set<Long> clans = new LinkedHashSet<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Info i = INFO.get(p.getUUID());
            if (i != null) clans.add(i.clanId());
        }
        if (clans.isEmpty()) {
            // никого из кланов: при следующем входе не вываливать старое
            lastChatId = -1;
            SENT.clear();
            return;
        }
        feedInFlight = true;
        long after = lastChatId;
        ServerThread.thenOnServer(CoreApi.clanChatFeed(clans, after), server, resp -> {
            feedInFlight = false;
            JsonObject d = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
            if (d == null) return;
            lastChatId = d.get("last").getAsLong();
            if (after < 0 || !d.get("messages").isJsonArray()) return;
            List<JsonObject> msgs = new ArrayList<>();
            for (JsonElement e : d.getAsJsonArray("messages")) msgs.add(e.getAsJsonObject());
            for (JsonObject m : msgs) {
                long id = m.get("id").getAsLong();
                if (!SENT.claimFeed(id)) continue;
                long clanId = m.get("clanId").getAsLong();
                Info clan = null;
                for (Info i : INFO.values()) {
                    if (i.clanId() == clanId) {
                        clan = i;
                        break;
                    }
                }
                String source = str(m, "source");
                if ("sys".equals(source)) {
                    // события клана — системная строка игры, ванильная
                    deliver(server, clanId, eventLine(str(m, "text")));
                    continue;
                }
                // строка игрока с другого сервера, сайта, лаунчера или из Discord — структурой, как свои (волна 3);
                // не из игры её уже проверил core при входе (OffGameChat: мут, частота, фильтр слов — волна 3Б)
                boolean ds = "ds".equals(source);
                String text = str(m, "text");
                UUID from = ds ? null : parseUuid(str(m, "uuid"));
                for (ServerPlayer to : members(server, clanId)) {
                    // заблокировавший автора его строк не видит
                    if (from != null && FriendService.blocks(to.getUUID(), from)) continue;
                    com.pwp.coreserver.chat.ChatLines.sendRemote(
                            to,
                            com.pwp.api.chat.ChatChannel.CLAN,
                            from,
                            str(m, "name"),
                            text,
                            clan,
                            com.pwp.coreclient.chat.ChatNet.sourceFlag(source));
                }
            }
        });
    }

    static String str(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    /** uuid из ленты core; битый/пустой — null (строка без профиля по клику). */
    static UUID parseUuid(String s) {
        if (s == null || s.length() != 36) return null;
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null; // заведомо битый ввод: строка просто без uuid
        }
    }
}
