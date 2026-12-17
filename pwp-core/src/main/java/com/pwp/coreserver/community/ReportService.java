package com.pwp.coreserver.community;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.api.ServerRole;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Обращения игроков: жалоба на игрока (экран «Сообщество» или {@code /report}) и «позвать админа». Запись — в core
 * ({@code player_reports}: очередь F6 всех серверов и боты). Повтор того же автора на того же игрока не создаёт новую
 * строку, а дописывается в открытую ({@link TicketRules}); модераторам сообщается только о новых обращениях. Пока
 * core недоступен — обращения живут в памяти сервера (последние {@link #LOCAL_MAX}) с той же склейкой. Автоматические
 * жалобы (тимкиллы) идут от имени «PWP».
 */
public final class ReportService {
    private static final Logger LOG = LoggerFactory.getLogger(ReportService.class);
    public static final List<String> REASONS = List.of("teamkill", "grief", "cheat", "toxic", "spam", "afk", "rules");
    public static final String SYSTEM_NAME = "PWP";
    static final int LOCAL_MAX = 50;
    /** Пауза между просьбами о помощи и дописками в них. */
    private static final long HELP_COOLDOWN_MS = 20_000L;
    /** Сколько после выхода на игрока ещё можно пожаловаться (гриферы часто выходят сразу). */
    private static final long LEFT_MS = 15 * 60_000L;

    /** Тип данных-уведомления сервер → клиент (тост модератору и ответ игроку). */
    public static final String NOTICE_TYPE = "ticketNotice";

    public static final String ERR_COOLDOWN = "pwp_core.report.error.cooldown";
    public static final String ERR_OFFLINE = "pwp_core.report.error.offline";
    public static final String ERR_SELF = "pwp_core.report.error.self";
    public static final String ERR_REASON = "pwp_core.report.error.reason";
    public static final String ERR_EMPTY = "pwp_core.report.error.empty";

    /** Недавно вышедший игрок: на него ещё можно пожаловаться. */
    public record Left(UUID uuid, String name, long at) {}

    private static final Map<String, Long> LAST_REPORT = new ConcurrentHashMap<>();
    private static final Map<String, Long> LAST_HELP = new ConcurrentHashMap<>();
    private static final Map<String, Left> LEFT = new ConcurrentHashMap<>();
    private static final Deque<JsonObject> LOCAL = new ArrayDeque<>();

    private ReportService() {}

    /** Жалоба игрока: null — принята в обработку (итог придёт игроку), иначе ключ причины отказа. */
    public static String report(ServerPlayer reporter, String targetName, String reason, String details) {
        if (!REASONS.contains(reason)) return ERR_REASON;
        ServerPlayer target = reporter.server.getPlayerList().getPlayerByName(targetName);
        Left gone = target == null ? left(targetName) : null;
        if (target == null && gone == null) return ERR_OFFLINE;
        UUID targetId = target != null ? target.getUUID() : gone.uuid();
        String name = target != null ? target.getGameProfile().getName() : gone.name();
        if (targetId.equals(reporter.getUUID())) return ERR_SELF;
        long cd = ServerRole.settings().community().reportCooldownSeconds() * 1000L;
        if (onCooldown(LAST_REPORT, reporter, cd)) return ERR_COOLDOWN; // для всех, включая модераторов
        JsonObject r = ticket(
                TicketRules.REPORT,
                reporter.getStringUUID(),
                reporter.getGameProfile().getName());
        r.addProperty("targetUuid", targetId.toString());
        r.addProperty("targetName", name);
        r.addProperty("reason", reason);
        r.addProperty("details", TicketRules.clean(details, TicketRules.TEXT_MAX));
        submit(reporter.server, r, reporter);
        return null;
    }

    /** «Позвать админа»: null — принята в обработку, иначе ключ причины отказа. */
    public static String help(ServerPlayer player, String text) {
        String clean = TicketRules.clean(text, TicketRules.TEXT_MAX);
        if (clean.isEmpty()) return ERR_EMPTY;
        if (onCooldown(LAST_HELP, player, HELP_COOLDOWN_MS)) return ERR_COOLDOWN;
        JsonObject r = ticket(
                TicketRules.HELP,
                player.getStringUUID(),
                player.getGameProfile().getName());
        r.addProperty("reason", TicketRules.HELP_REASON);
        r.addProperty("details", clean);
        submit(player.server, r, player);
        return null;
    }

    /** Дописка игрока в своё обращение. */
    public static String followUp(ServerPlayer player, long id, String text) {
        String clean = TicketRules.clean(text, TicketRules.TEXT_MAX);
        if (clean.isEmpty()) return ERR_EMPTY;
        if (onCooldown(LAST_HELP, player, HELP_COOLDOWN_MS)) return ERR_COOLDOWN;
        String name = player.getGameProfile().getName();
        ServerThread.thenForPlayer(
                CoreApi.reportMessage(id, player.getStringUUID(), name, clean), player, (online, resp) -> {
                    if (CoreApi.isSuccess(resp)) {
                        tell(online, Component.translatable("pwp_core.ticket.message_sent"), ChatFormatting.GREEN);
                        notifyStaff(
                                online.server,
                                Component.translatable("pwp_core.ticket.staff_message", name, clean),
                                name);
                    } else {
                        PlayerFeedback.deny(online, errorKey(resp));
                    }
                });
        return null;
    }

    /** Жалоба от системы (лестница тимкиллов и т.п.). */
    public static void auto(ServerPlayer target, String reason, String details) {
        JsonObject r = ticket(TicketRules.REPORT, TicketRules.SYSTEM_UUID, SYSTEM_NAME);
        r.addProperty("targetUuid", target.getStringUUID());
        r.addProperty("targetName", target.getGameProfile().getName());
        r.addProperty("reason", reason);
        r.addProperty("details", TicketRules.clean(details, TicketRules.TEXT_MAX));
        submit(target.server, r, null);
    }

    private static boolean onCooldown(Map<String, Long> map, ServerPlayer p, long cooldownMs) {
        long now = GameClock.realMillis();
        Long last = map.get(p.getStringUUID());
        if (last != null && now - last < cooldownMs) return true;
        map.put(p.getStringUUID(), now);
        return false;
    }

    private static JsonObject ticket(String kind, String uuid, String name) {
        JsonObject r = new JsonObject();
        r.addProperty("kind", kind);
        r.addProperty("server", serverName());
        r.addProperty("reporterUuid", uuid);
        r.addProperty("reporterName", name);
        r.addProperty("targetUuid", "");
        r.addProperty("targetName", "");
        r.addProperty("createdAt", GameClock.realMillis());
        return r;
    }

    private static void submit(MinecraftServer server, JsonObject r, ServerPlayer author) {
        LOG.info(
                "Обращение {}: {} → {} ({}) {}",
                str(r, "kind"),
                str(r, "reporterName"),
                str(r, "targetName"),
                str(r, "reason"),
                str(r, "details"));
        UUID authorId = author == null ? null : author.getUUID();
        ServerThread.thenOnServer(CoreApi.sendReport(r), server, resp -> {
            ServerPlayer p = authorId == null ? null : server.getPlayerList().getPlayer(authorId);
            if (CoreApi.isSuccess(resp)) {
                // core записал обращение; неполный ответ (нет data/result) — как новое, а не NPE и тишина игроку
                JsonObject data = CoreApi.dataObject(resp);
                if (data == null || !data.has("result") || !data.get("result").isJsonPrimitive())
                    LOG.warn("Обращение записано, но ответ core неполный: {}", resp);
                boolean merged = data != null
                        && data.has("result")
                        && data.get("result").isJsonPrimitive()
                        && TicketRules.Decision.MERGE
                                .code()
                                .equals(data.get("result").getAsString());
                accepted(server, r, p, merged);
            } else if (resp != null
                    && resp.has("error")
                    && TicketRules.Decision.parse(resp.get("error").getAsString()) != null) {
                // core отказал по лимиту: модераторов не тревожим
                if (p != null) PlayerFeedback.deny(p, errorKey(resp));
            } else {
                LOG.warn("Обращение не записано в core (останется только на этом сервере)");
                accepted(server, r, p, keepLocal(r));
            }
        });
    }

    private static void accepted(MinecraftServer server, JsonObject r, ServerPlayer author, boolean merged) {
        boolean help = TicketRules.HELP.equals(str(r, "kind"));
        String target = str(r, "targetName");
        if (author != null) {
            Component text;
            if (help) {
                text = Component.translatable(
                        merged ? "pwp_core.ticket.help_added" : "pwp_core.ticket.help_sent", staffOnline(server));
            } else {
                text = Component.translatable(
                        merged ? "pwp_core.ticket.report_merged" : "pwp_core.report.sent", target);
            }
            tell(author, text, ChatFormatting.GREEN);
        }
        // повтор — молча: ради этого склейка и нужна (кроме новой реплики в просьбе о помощи)
        if (merged && !help) return;
        String from = str(r, "reporterName");
        Component msg = help
                ? Component.translatable("pwp_core.ticket.staff_help", from, str(r, "details"))
                : Component.translatable(
                        "pwp_core.report.staff",
                        from,
                        target,
                        Component.translatable("pwp_core.report.reason." + str(r, "reason")));
        notifyStaff(server, msg, help ? from : target);
    }

    /** Строка в чат и тост всем модераторам этого сервера; клик по строке подставляет телепорт. */
    static void notifyStaff(MinecraftServer server, Component msg, String tpTo) {
        MutableComponent line = msg.copy().withStyle(s -> s.withColor(ChatFormatting.GOLD)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/tp " + tpTo))
                .withHoverEvent(new HoverEvent(
                        HoverEvent.Action.SHOW_TEXT, Component.translatable("pwp_core.report.staff_hover"))));
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Bots.isBot(p) || !PwpPermissions.has(p, AccessLevel.MODERATOR)) continue;
            p.sendSystemMessage(line);
            notice(p, msg, "info");
        }
    }

    /** Тост игроку: готовый компонент (переведёт клиент) и вид {@code info|success}. */
    /** Тост игроку (тип {@code ticketNotice}): kind — info/success/error. Им пользуются и пати/кланы. */
    public static void notice(ServerPlayer p, Component text, String kind) {
        JsonObject o = new JsonObject();
        o.addProperty("text", Component.Serializer.toJson(text));
        o.addProperty("kind", kind);
        DataRequests.send(p, NOTICE_TYPE, o.toString());
    }

    private static void tell(ServerPlayer p, Component text, ChatFormatting color) {
        p.sendSystemMessage(text.copy().withStyle(color));
    }

    /** Ключ lang для отказа core. */
    private static String errorKey(JsonObject resp) {
        String code = resp != null && resp.has("error") ? resp.get("error").getAsString() : "";
        if (TicketRules.Decision.parse(code) != null) return "pwp_core.report.error." + code;
        return "closed".equals(code) ? "pwp_core.report.error.closed" : "pwp_core.admin.error.core_down";
    }

    public static int staffOnline(MinecraftServer server) {
        int n = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!Bots.isBot(p) && PwpPermissions.has(p, AccessLevel.MODERATOR)) n++;
        }
        return n;
    }

    /** Пока core лежит: та же склейка «один автор — один предмет»; true — дописано в уже имеющееся. */
    private static boolean keepLocal(JsonObject r) {
        synchronized (LOCAL) {
            for (JsonObject old : LOCAL) {
                if (str(old, "reporterUuid").equals(str(r, "reporterUuid"))
                        && str(old, "kind").equals(str(r, "kind"))
                        && str(old, "targetUuid").equals(str(r, "targetUuid"))) {
                    old.addProperty("reason", str(r, "reason"));
                    if (!str(r, "details").isEmpty()) old.addProperty("details", str(r, "details"));
                    return true;
                }
            }
            LOCAL.addFirst(r.deepCopy());
            while (LOCAL.size() > LOCAL_MAX) LOCAL.removeLast();
            return false;
        }
    }

    /** Локальные обращения (новые сверху) — для F6, когда core недоступен. */
    public static JsonArray local() {
        JsonArray a = new JsonArray();
        synchronized (LOCAL) {
            LOCAL.forEach(o -> a.add(o.deepCopy()));
        }
        return a;
    }

    /** Недавно вышедшие (новые сверху) — экран жалобы предлагает и их. */
    public static List<Left> recentlyLeft() {
        long now = GameClock.realMillis();
        LEFT.values().removeIf(l -> now - l.at() > LEFT_MS);
        List<Left> out = new ArrayList<>(LEFT.values());
        out.sort((a, b) -> Long.compare(b.at(), a.at()));
        return out;
    }

    private static Left left(String name) {
        for (Left l : recentlyLeft()) if (l.name().equalsIgnoreCase(name)) return l;
        return null;
    }

    public static void forget(ServerPlayer p) {
        // кулдауны жалоб и просьб о помощи на выходе НЕ стираем (перезаход обходил бы паузу) — чистим по давности
        long now = GameClock.realMillis();
        long reportCd = Math.max(0, ServerRole.settings().community().reportCooldownSeconds() * 1000L);
        LAST_REPORT.values().removeIf(t -> now - t >= reportCd);
        LAST_HELP.values().removeIf(t -> now - t >= HELP_COOLDOWN_MS);
        LEFT.values().removeIf(l -> now - l.at() > LEFT_MS);
        if (!Bots.isBot(p)) {
            String name = p.getGameProfile().getName();
            LEFT.put(name, new Left(p.getUUID(), name, GameClock.realMillis()));
        }
    }

    /** Имя сервера для жалобы: папка (match_01, lobby). */
    static String serverName() {
        Path dir = Path.of("").toAbsolutePath().getFileName();
        return dir == null ? "server" : dir.toString();
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }
}
