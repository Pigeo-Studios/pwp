package com.pigeostudios.pwp.warfare.stats;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.match.MatchHighlights;
import com.pigeostudios.pwp.warfare.match.ScoreRules;
import com.pwp.api.core.CoreApi;
import com.pwp.api.progress.LevelCurve;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreclient.network.data.ProgressData;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Данные экрана итогов сверх пакета победы (этап 5 беты). Без новых пакетов — типы единой системы данных
 * ({@code DataRequests.send}), их сервер шлёт сам:
 *
 * <ul>
 *   <li>{@link #SUMMARY_TYPE} — сразу после итогов: мой вклад по категориям {@link ScoreRules}, лучшие по ролям
 *       ({@link MatchHighlights}, ники видны всем — это итоги), сколько секунд до возврата в лобби;
 *   <li>{@link ProgressData#MATCH_PROGRESS_TYPE} — когда core записал матч и XP: уровень «было → стало», задания
 *       недели, «Основатель»; без core — {@code {offline: true}}.
 * </ul>
 *
 * Клиент только показывает.
 */
public final class MatchSummary {
    private static final Logger LOG = LoggerFactory.getLogger(MatchSummary.class);
    public static final String SUMMARY_TYPE = "matchSummary";

    private MatchSummary() {}

    /** Снимок на главном потоке: uuid → JSON итогов игрока. */
    static Map<String, String> build(Collection<PlayerMatchStats> all, String winner, int returnInSec) {
        List<MatchHighlights.Line> lines = new ArrayList<>();
        for (PlayerMatchStats ps : all) {
            lines.add(new MatchHighlights.Line(
                    ps.uuid,
                    ps.nickname,
                    ps.team,
                    ps.kills + ps.vehicleKills,
                    ps.revives,
                    ps.logisticsPoints(),
                    ps.score(),
                    ps.squadId,
                    ps.ledSquad));
        }
        List<MatchHighlights.Pick> picks = MatchHighlights.pick(lines, winner);
        Map<String, String> out = new HashMap<>();
        for (PlayerMatchStats ps : all)
            out.put(ps.uuid, json(ps, picks, winner, returnInSec).toString());
        return out;
    }

    static JsonObject json(PlayerMatchStats ps, List<MatchHighlights.Pick> picks, String winner, int returnInSec) {
        JsonObject o = new JsonObject();
        o.addProperty("returnIn", returnInSec);
        o.addProperty("winner", winner);
        JsonObject me = new JsonObject();
        me.addProperty("score", ps.score());
        me.addProperty("kills", ps.kills + ps.vehicleKills);
        me.addProperty("deaths", ps.deaths);
        me.addProperty("assists", ps.assists);
        JsonArray cats = new JsonArray();
        ScoreRules.Counters c = ps.counters();
        for (ScoreRules.Category cat : ScoreRules.Category.values()) {
            int pts = ScoreRules.points(cat, c.get(cat));
            if (pts == 0) continue;
            JsonObject x = new JsonObject();
            x.addProperty("id", cat.name().toLowerCase(java.util.Locale.ROOT));
            x.addProperty("count", Math.round(c.get(cat)));
            x.addProperty("points", pts);
            cats.add(x);
        }
        me.add("cats", cats);
        o.add("me", me);
        JsonArray best = new JsonArray();
        for (MatchHighlights.Pick p : picks) {
            JsonObject x = new JsonObject();
            x.addProperty("award", p.award().id());
            x.addProperty("name", p.name());
            // Титул и нашивка лучших — на итогах матча их видят все (бой окончен, позиция не раскрывается)
            com.pwp.cosmetics.CosmeticLooks.write(
                    x, com.pwp.cosmetics.CosmeticLooks.of(java.util.UUID.fromString(p.uuid())));
            com.pwp.api.security.Supporters.write(x, java.util.UUID.fromString(p.uuid()));
            x.addProperty("team", p.team());
            x.addProperty("value", p.value());
            x.addProperty("me", p.uuid().equals(ps.uuid));
            best.add(x);
        }
        o.add("best", best);
        return o;
    }

    /** Из фонового потока: каждому игроку онлайн — его итоги (на главном потоке). */
    static void send(Map<String, String> byUuid) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        server.execute(() -> {
            for (Map.Entry<String, String> e : byUuid.entrySet()) {
                ServerPlayer p = player(server, e.getKey());
                if (p != null) DataRequests.send(p, SUMMARY_TYPE, e.getValue());
            }
        });
    }

    /** Ответ core на запись матча: {@code data.players} (uuid → {quests, rewardXp, rewardCoins, founder}) или null. */
    static JsonObject questsByPlayer(JsonObject saveResponse) {
        JsonObject d = CoreApi.dataObject(saveResponse);
        return d != null && d.has("players") && d.get("players").isJsonObject() ? d.getAsJsonObject("players") : null;
    }

    /**
     * Прогресс игрока после записи XP: уровень «после» — из ответа {@code /xp/add}, «до» — обратным счётом
     * {@link LevelCurve#subtract} на XP матча и наград заданий (core начислил их при записи матча).
     */
    /** Праздничное событие по игрокам из ответа {@code /match/save} ({@code data.event}); нет события — null. */
    static JsonObject eventByPlayer(JsonObject saveResponse) {
        JsonObject d = CoreApi.dataObject(saveResponse);
        return d != null && d.has("event") && d.get("event").isJsonObject() ? d.getAsJsonObject("event") : null;
    }

    static void sendProgress(
            String uuid, long matchXp, JsonObject xpResponse, JsonObject questsByPlayer, JsonObject eventByPlayer) {
        JsonObject o = new JsonObject();
        JsonObject quest = questsByPlayer != null
                        && questsByPlayer.has(uuid)
                        && questsByPlayer.get(uuid).isJsonObject()
                ? questsByPlayer.getAsJsonObject(uuid)
                : null;
        long questXp =
                quest != null && quest.has("rewardXp") ? quest.get("rewardXp").getAsLong() : 0;
        long gained = matchXp + questXp;
        o.addProperty("xp", gained);
        o.addProperty("questXp", questXp);
        o.addProperty(
                "questCoins",
                quest != null && quest.has("rewardCoins")
                        ? quest.get("rewardCoins").getAsLong()
                        : 0);
        JsonObject d = CoreApi.dataObject(xpResponse);
        if (d != null && d.has("level") && d.has("xp")) {
            LevelCurve.Level after =
                    new LevelCurve.Level(d.get("level").getAsInt(), d.get("xp").getAsLong());
            JsonObject level = new JsonObject();
            level.add("after", level(after));
            level.add("before", level(LevelCurve.subtract(after, gained)));
            o.add("level", level);
        }
        if (quest != null) {
            JsonElement q = quest.get("quests");
            if (q != null && q.isJsonArray()) o.add("quests", q);
            JsonElement f = quest.get("founder");
            if (f != null && f.isJsonPrimitive()) o.addProperty("founder", f.getAsString());
        }
        // праздник: валюта за матч, баланс, выданные вещи (core HolidayService.Outcome)
        if (eventByPlayer != null
                && eventByPlayer.has(uuid)
                && eventByPlayer.get(uuid).isJsonObject()) {
            o.add("event", eventByPlayer.getAsJsonObject(uuid));
        }
        o.addProperty("offline", d == null && quest == null);
        deliver(uuid, o);
    }

    /** Без core: XP показан в наградах, уровня и заданий нет. */
    static void sendOffline(String uuid, long matchXp) {
        JsonObject o = new JsonObject();
        o.addProperty("xp", matchXp);
        o.addProperty("offline", true);
        deliver(uuid, o);
    }

    private static JsonObject level(LevelCurve.Level l) {
        JsonObject o = new JsonObject();
        o.addProperty("level", l.level());
        o.addProperty("xp", l.xp());
        o.addProperty("cost", l.cost());
        return o;
    }

    private static void deliver(String uuid, JsonObject o) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        String json = o.toString();
        server.execute(() -> {
            ServerPlayer p = player(server, uuid);
            if (p != null) DataRequests.send(p, ProgressData.MATCH_PROGRESS_TYPE, json);
        });
    }

    private static ServerPlayer player(MinecraftServer server, String uuid) {
        try {
            return server.getPlayerList().getPlayer(UUID.fromString(uuid));
        } catch (IllegalArgumentException e) {
            LOG.warn("Итоги: некорректный uuid {}", uuid);
            return null;
        }
    }
}
