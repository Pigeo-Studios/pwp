package com.pwp.coreclient.network.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.moderation.TicketRules;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.util.ServerThread;
import com.pwp.coreserver.community.ReportService;
import com.pwp.coreserver.community.TicketInbox;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Обращения (жалобы и «позвать админа») и история наказаний для GUI.
 *
 * <ul>
 *   <li>C2S {@link Send}/{@link Help}/{@link Follow} — игрок: жалоба, просьба о помощи, дописка в своё обращение
 *   <li>C2S {@link Claim}/{@link Reply}/{@link Resolve} (MODERATOR+) — взять в работу, ответить, закрыть с вердиктом
 *   <li>тип {@code adminReports} (MODERATOR+, q {@code status}) — очередь с перепиской; core недоступен — этот сервер
 *   <li>тип {@code adminReportTarget} (MODERATOR+, q {@code uuid}) — наказания и прошлые жалобы на игрока
 *   <li>тип {@code myTickets} — свои обращения с ответами; тип {@code reportTargets} — на кого можно пожаловаться
 *   <li>тип {@code adminPlayerHistory} (MODERATOR+, q {@code name}) — история наказаний игрока онлайн
 * </ul>
 */
public final class ReportData {
    public static final String REPORTS_TYPE = "adminReports";
    public static final String TARGET_TYPE = "adminReportTarget";
    public static final String MINE_TYPE = "myTickets";

    /**
     * Поля тикета, которые видит его автор («Мои обращения»). core отдаёт серверу вид модерации целиком: кто закрыл,
     * кому и почему передан старшим (внутренняя причина), когда взят, uuid сторон и сколько ещё жалоб на цель — автору
     * это не положено. Только белый список: новое служебное поле в core игроку не уйдёт.
     */
    private static final java.util.Set<String> MINE_FIELDS = java.util.Set.of(
            "id",
            "kind",
            "server",
            "reporter",
            "target",
            "reason",
            "details",
            "status",
            "claimedBy",
            "verdict",
            "createdAt",
            "updatedAt",
            "closedAt",
            "messages");

    static JsonArray mineView(JsonArray tickets) {
        JsonArray out = new JsonArray();
        for (JsonElement e : tickets) {
            if (!e.isJsonObject()) continue;
            JsonObject t = new JsonObject();
            for (var f : e.getAsJsonObject().entrySet()) {
                if (MINE_FIELDS.contains(f.getKey())) t.add(f.getKey(), f.getValue());
            }
            out.add(t);
        }
        return out;
    }

    public static final String TARGETS_TYPE = "reportTargets";
    public static final String HISTORY_TYPE = "adminPlayerHistory";
    public static final String ACTION_CLAIM = "report.claim";
    public static final String ACTION_REPLY = "report.reply";
    public static final String ACTION_RESOLVE = "report.resolve";
    private static final int IDS_MAX = 100;
    private static final int QUEUE_LIMIT = 200;

    private ReportData() {}

    private static boolean staff(ServerPlayer p) {
        return PwpPermissions.has(p, StaffPerm.TICKETS_VIEW);
    }

    private static JsonObject denied() {
        JsonObject o = new JsonObject();
        o.addProperty("error", AdminAction.ERR_NO_PERMISSION);
        return o;
    }

    private static boolean array(JsonObject r) {
        return CoreApi.isSuccess(r) && r.has("data") && r.get("data").isJsonArray();
    }

    public static void registerData() {
        DataRequests.register(REPORTS_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!staff(p)) return DataRequests.empty();
                String status = "closed".equals(DataRequests.str(q, "status", "open")) ? "closed" : "open";
                return CoreApi.listReports(status, QUEUE_LIMIT);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                if (!staff(p)) return denied().toString();
                JsonObject o = new JsonObject();
                o.addProperty("me", p.getGameProfile().getName());
                o.addProperty("status", DataRequests.str(q, "status", "open"));
                JsonArray online = new JsonArray();
                p.server
                        .getPlayerList()
                        .getPlayers()
                        .forEach(pl -> online.add(pl.getGameProfile().getName()));
                o.add("online", online);
                if (array(r)) {
                    o.addProperty("source", "core");
                    o.add("tickets", r.getAsJsonArray("data"));
                } else {
                    o.addProperty("source", "local");
                    o.add("tickets", localTickets());
                }
                return o.toString();
            }
        });

        DataRequests.register(TARGET_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                String uuid = DataRequests.str(q, "uuid", "");
                if (!staff(p) || !uuid.matches("[0-9a-fA-F-]{32,36}")) return DataRequests.empty();
                return CoreApi.getPunishments(uuid).thenCombine(CoreApi.reportTarget(uuid), (history, counts) -> {
                    JsonObject o = new JsonObject();
                    if (array(history)) o.add("history", history.get("data"));
                    if (CoreApi.isSuccess(counts) && counts.has("data")) o.add("counts", counts.get("data"));
                    return o;
                });
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                if (!staff(p)) return denied().toString();
                JsonObject o = r == null ? new JsonObject() : r;
                o.addProperty("uuid", DataRequests.str(q, "uuid", ""));
                return o.toString();
            }
        });

        DataRequests.register(MINE_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return CoreApi.reportsBy(p.getStringUUID());
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject o = new JsonObject();
                o.addProperty("staff", ReportService.staffOnline(p.server));
                if (array(r)) o.add("tickets", mineView(r.getAsJsonArray("data")));
                else o.addProperty("error", AdminAction.ERR_CORE_DOWN);
                return o.toString();
            }
        });

        DataRequests.register(TARGETS_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject o = new JsonObject();
                JsonArray online = new JsonArray();
                for (ServerPlayer pl : p.server.getPlayerList().getPlayers()) {
                    if (pl != p) online.add(pl.getGameProfile().getName());
                }
                JsonArray left = new JsonArray();
                for (ReportService.Left l : ReportService.recentlyLeft()) {
                    if (p.server.getPlayerList().getPlayerByName(l.name()) == null) left.add(l.name());
                }
                o.add("online", online);
                o.add("left", left);
                o.addProperty("staff", ReportService.staffOnline(p.server));
                return o.toString();
            }
        });

        DataRequests.register(HISTORY_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!staff(p)) return DataRequests.empty();
                ServerPlayer target = p.server.getPlayerList().getPlayerByName(DataRequests.str(q, "name", ""));
                return target == null ? DataRequests.empty() : CoreApi.getPunishments(target.getStringUUID());
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject o = new JsonObject();
                o.addProperty("name", DataRequests.str(q, "name", ""));
                if (!staff(p)) {
                    o.addProperty("error", AdminAction.ERR_NO_PERMISSION);
                } else if (array(r)) {
                    o.add("items", r.getAsJsonArray("data"));
                } else {
                    o.addProperty("error", AdminAction.ERR_CORE_DOWN);
                }
                return o.toString();
            }
        });
    }

    /** Обращения из памяти сервера в том же виде, что отдаёт core (номер 0 — действия с ними недоступны). */
    private static JsonArray localTickets() {
        JsonArray out = new JsonArray();
        for (JsonElement e : ReportService.local()) {
            JsonObject l = e.getAsJsonObject();
            JsonObject x = new JsonObject();
            x.addProperty("id", 0);
            x.add("kind", l.get("kind"));
            x.add("server", l.get("server"));
            x.add("reporter", l.get("reporterName"));
            x.add("reporterUuid", l.get("reporterUuid"));
            x.add("target", l.get("targetName"));
            x.add("targetUuid", l.get("targetUuid"));
            x.add("reason", l.get("reason"));
            x.add("details", l.get("details"));
            x.add("createdAt", l.get("createdAt"));
            x.addProperty("status", "open");
            out.add(x);
        }
        return out;
    }

    private static void sayError(ServerPlayer sender, String key) {
        if (key != null) com.pwp.api.util.PlayerFeedback.deny(sender, key);
    }

    /** Жалоба: ник цели, причина (из {@link ReportService#REASONS}), подробности (необязательно). */
    public record Send(String target, String reason, String details) implements Net.C2S {
        public static void encode(Send m, FriendlyByteBuf b) {
            b.writeUtf(m.target, 16);
            b.writeUtf(m.reason, 24);
            b.writeUtf(m.details, TicketRules.TEXT_MAX);
        }

        public static Send decode(FriendlyByteBuf b) {
            return new Send(b.readUtf(16), b.readUtf(24), b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.id("target", target, 16),
                    Validate.oneOf("reason", reason, ReportService.REASONS.toArray(String[]::new)),
                    Validate.optionalText("details", details, TicketRules.TEXT_MAX));
        }

        @Override
        public void handle(ServerPlayer sender) {
            sayError(sender, ReportService.report(sender, target, reason, details));
        }
    }

    /** «Позвать админа». */
    public record Help(String text) implements Net.C2S {
        public static void encode(Help m, FriendlyByteBuf b) {
            b.writeUtf(m.text, TicketRules.TEXT_MAX);
        }

        public static Help decode(FriendlyByteBuf b) {
            return new Help(b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            return Validate.text("text", text, TicketRules.TEXT_MAX);
        }

        @Override
        public void handle(ServerPlayer sender) {
            sayError(sender, ReportService.help(sender, text));
        }
    }

    /** Игрок дописывает в своё обращение. */
    public record Follow(long id, String text) implements Net.C2S {
        public static void encode(Follow m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.text, TicketRules.TEXT_MAX);
        }

        public static Follow decode(FriendlyByteBuf b) {
            return new Follow(b.readVarLong(), b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            return id > 0 ? Validate.text("text", text, TicketRules.TEXT_MAX) : "id: " + id;
        }

        @Override
        public void handle(ServerPlayer sender) {
            sayError(sender, ReportService.followUp(sender, id, text));
        }
    }

    private static void writeIds(FriendlyByteBuf b, List<Long> ids) {
        b.writeVarInt(ids.size());
        ids.forEach(b::writeVarLong);
    }

    private static List<Long> readIds(FriendlyByteBuf b) {
        int n = b.readVarInt();
        if (n < 0 || n > IDS_MAX) throw new IllegalArgumentException("ids: " + n);
        List<Long> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) out.add(b.readVarLong());
        return out;
    }

    private static String checkIds(List<Long> ids) {
        if (ids.isEmpty() || ids.size() > IDS_MAX) return "ids: " + ids.size();
        for (long id : ids) if (id <= 0) return "id: " + id;
        return null;
    }

    /** Общий путь действий модератора: права и аудит → core в фоне → обновить очередь, об ошибке — сказать. */
    private static void act(
            ServerPlayer sender,
            String action,
            StaffPerm perm,
            String details,
            String status,
            java.util.function.Supplier<CompletableFuture<JsonObject>> call) {
        AdminAction.runLocal(sender, action, perm, details, () -> {
            ServerThread.thenForPlayer(call.get(), sender, (online, resp) -> {
                if (!CoreApi.isSuccess(resp)) {
                    // отказ по правилу (взял другой, передано выше) — с причиной; прочее — core недоступен
                    String rule = CoreApi.ticketError(resp);
                    JsonObject o = new JsonObject();
                    o.addProperty("action", action);
                    o.addProperty("success", false);
                    o.addProperty("error", rule != null ? rule : AdminAction.ERR_CORE_DOWN);
                    DataRequests.send(online, DataRequests.ACTION_RESULT, o.toString());
                    if (rule != null) DataRequests.refresh(online, status);
                    return;
                }
                TicketInbox.soon();
                DataRequests.refresh(online, status);
            });
            return null;
        });
    }

    /**
     * Взять дело в работу ({@code take}) или отпустить; {@code force} — «Перехватить» чужое взятое (клиент спросил
     * подтверждение; правила — core {@code TicketClaim}, перехват пишется в журнал core). Право то же — tickets.reply,
     * как у кнопки сайта.
     */
    public record Claim(List<Long> ids, boolean take, boolean force) implements Net.C2S {
        public static void encode(Claim m, FriendlyByteBuf b) {
            writeIds(b, m.ids);
            b.writeBoolean(m.take);
            b.writeBoolean(m.force);
        }

        public static Claim decode(FriendlyByteBuf b) {
            return new Claim(readIds(b), b.readBoolean(), b.readBoolean());
        }

        @Override
        public String validate() {
            return checkIds(ids);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String by = sender.getGameProfile().getName();
            act(
                    sender,
                    ACTION_CLAIM,
                    StaffPerm.TICKETS_REPLY,
                    ids + (take ? " take" : " release") + (force ? " force" : ""),
                    REPORTS_TYPE,
                    () -> CoreApi.claimReports(ids, by, PwpPermissions.level(sender), !take, force));
        }
    }

    /** Ответ всем авторам дела, дело остаётся открытым. */
    public record Reply(List<Long> ids, String text) implements Net.C2S {
        public static void encode(Reply m, FriendlyByteBuf b) {
            writeIds(b, m.ids);
            b.writeUtf(m.text, TicketRules.TEXT_MAX);
        }

        public static Reply decode(FriendlyByteBuf b) {
            return new Reply(readIds(b), b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            return Validate.first(checkIds(ids), Validate.text("text", text, TicketRules.TEXT_MAX));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(
                    sender,
                    ACTION_REPLY,
                    StaffPerm.TICKETS_REPLY,
                    ids + " " + text,
                    REPORTS_TYPE,
                    () -> CoreApi.replyReports(ids, sender.getGameProfile().getName(), text));
        }
    }

    /** Закрыть дело целиком с вердиктом и (необязательно) словом авторам. */
    public record Resolve(List<Long> ids, String verdict, String text) implements Net.C2S {
        public static void encode(Resolve m, FriendlyByteBuf b) {
            writeIds(b, m.ids);
            b.writeUtf(m.verdict, 16);
            b.writeUtf(m.text, TicketRules.TEXT_MAX);
        }

        public static Resolve decode(FriendlyByteBuf b) {
            return new Resolve(readIds(b), b.readUtf(16), b.readUtf(TicketRules.TEXT_MAX));
        }

        @Override
        public String validate() {
            if (TicketRules.Verdict.parse(verdict) == null) return "verdict: " + verdict;
            return Validate.first(checkIds(ids), Validate.optionalText("text", text, TicketRules.TEXT_MAX));
        }

        @Override
        public void handle(ServerPlayer sender) {
            act(
                    sender,
                    ACTION_RESOLVE,
                    StaffPerm.TICKETS_RESOLVE,
                    ids + " " + verdict + " " + text,
                    REPORTS_TYPE,
                    () -> CoreApi.resolveReports(ids, sender.getGameProfile().getName(), verdict, text));
        }
    }
}
