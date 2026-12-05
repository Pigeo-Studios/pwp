package com.pwp.core.holiday;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.holiday.AdventCalendar;
import com.pwp.api.holiday.CommunityGoal;
import com.pwp.api.holiday.DailyOffers;
import com.pwp.api.holiday.EventQuests;
import com.pwp.api.holiday.EventTokens;
import com.pwp.api.holiday.EventTrack;
import com.pwp.api.holiday.HolidayCalendar;
import com.pwp.api.holiday.SeasonPhase;
import com.pwp.api.holiday.TokenExchange;
import com.pwp.core.db.CosmeticProgressRepository;
import com.pwp.core.db.CurrencyRepository;
import com.pwp.core.db.LogRepository;
import com.pwp.core.db.ProgressRepository;
import com.pwp.core.db.SkinRepository;
import com.pwp.core.model.MatchPlayer;
import com.pwp.core.model.MatchResult;
import com.pwp.core.model.SkinDefinition;
import com.pwp.core.progress.CosmeticAwards;
import com.pwp.core.progress.QuestService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Праздничные события в core ({@code docs/HOLIDAY_EVENTS_PLAN.md} §4): какое событие идёт, сезон для лаунчера, сайта и
 * серверов, валюта за матч, магазин дня и «Ночной рынок», дорожка, задания, общая цель, моменты (перемирие), обмен
 * остатка на Coins. Правила — pwp-logic {@code com.pwp.api.holiday} (общие с модом). Сбой события не мешает записи
 * матча и другим наградам.
 */
public final class HolidayService {
    private static final Logger LOG = LoggerFactory.getLogger(HolidayService.class);
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    /** Записи событий перечитываются не чаще (пульт сбрасывает кэш сразу, {@link #invalidate}). */
    static final long CACHE_MS = 30_000;
    /** Рост общей цели — в лаунчер не чаще раза в 10 минут и на каждые 5 %. */
    static final long GOAL_ANNOUNCE_GAP_MS = 10 * 60_000;
    static final int GOAL_ANNOUNCE_STEP_PCT = 5;

    private HolidayService() {}

    /**
     * Публикация живых событий (SSE {@code season} лаунчера и сайта, событие ≤ 300 байт): рост общей цели и её ступени
     * с тем же {@code id}, что начало праздника. Начало и конец праздника шлёт {@code EventWatch} по
     * {@link #activeSeasonId}. По умолчанию ничего; {@code CoreApplication} подключает {@code EventHub}.
     */
    public static volatile Publisher publisher = (type, key, payload) -> {};

    /** Куда публиковать: {@code EventHub.publish(type, key, payload)}. */
    @FunctionalInterface
    public interface Publisher {
        void publish(String type, String key, Map<String, ?> payload);
    }

    /** Событие: запись БД, разобранные настройки и окна. */
    public record Event(HolidayRepository.EventRow row, HolidayConfig cfg, HolidayCalendar.Window window) {
        public String id() {
            return row.eventId;
        }

        public SeasonPhase phase(long now) {
            return SeasonPhase.at(row.enabled, window, now);
        }
    }

    private static volatile List<Event> cache = List.of();
    private static volatile long cacheAt = -1;

    public static void invalidate() {
        cacheAt = -1;
    }

    /** Все события (кэш {@link #CACHE_MS}); БД недоступна — прежний список. */
    public static List<Event> events(long now) {
        if (cacheAt >= 0 && now - cacheAt < CACHE_MS) return cache;
        try {
            List<Event> out = new ArrayList<>();
            for (HolidayRepository.EventRow r : HolidayRepository.all()) {
                Event e = parse(r);
                if (e != null) out.add(e);
            }
            cache = List.copyOf(out);
            cacheAt = now;
        } catch (Exception e) {
            LOG.warn("Праздники: события не прочитаны: {}", e.getMessage());
        }
        return cache;
    }

    static Event parse(HolidayRepository.EventRow r) {
        try {
            HolidayConfig c = GSON.fromJson(r.config, HolidayConfig.class);
            if (c == null) return null;
            HolidayCalendar.Window w = window(r.eventId, r.kind, c);
            return w == null ? null : new Event(r, c, w);
        } catch (RuntimeException e) {
            LOG.warn("Праздники: настройки {} не разобраны: {}", r.eventId, e.getMessage());
            return null;
        }
    }

    /** Окна из настроек; даты неверны — null (событие не показывается, пульт видит ошибку при сохранении). */
    static HolidayCalendar.Window window(String id, String kind, HolidayConfig c) {
        try {
            HolidayCalendar.Kind k = HolidayCalendar.Kind.byId(kind);
            if (k == null || c.live == null || c.live.isEmpty()) return null;
            List<HolidayCalendar.Span> live = new ArrayList<>();
            for (HolidayConfig.Span s : c.live) live.add(new HolidayCalendar.Span(LocalDate.parse(s.start), LocalDate.parse(s.end)));
            for (int i = 1; i < live.size(); i++) {
                if (!live.get(i).start().isAfter(live.get(i - 1).end())) return null;
            }
            LocalDate teaser = c.teaser == null || c.teaser.isBlank() ? null : LocalDate.parse(c.teaser);
            LocalDate after = c.afterglowUntil == null || c.afterglowUntil.isBlank() ? null : LocalDate.parse(c.afterglowUntil);
            return new HolidayCalendar.Window(k, id, teaser, live, after);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Проверка настроек перед сохранением: null — ок, иначе причина. */
    public static String validate(String id, String kind, HolidayConfig c) {
        if (id == null || !id.matches("[a-z0-9_]{3,32}")) return "bad event id";
        if (HolidayCalendar.Kind.byId(kind) == null) return "bad kind";
        if (c == null) return "no config";
        if (window(id, kind, c) == null) return "bad dates";
        if (c.shop != null) {
            if (c.shop.offers < 0 || c.shop.offers > 8) return "bad shop size";
            for (HolidayConfig.ShopItem it : c.shop.items) {
                if (it == null || !CosmeticRules.validSkinId(it.skinId) || it.price < 0 || it.price > 100_000) {
                    return "bad shop item";
                }
            }
        }
        for (HolidayConfig.QuestDef q : c.quests) {
            if (q == null || EventQuests.Kind.byId(q.kind) == null || q.target <= 0) return "bad quest";
            if (q.day != null && !q.day.isBlank()) {
                try {
                    LocalDate.parse(q.day);
                } catch (RuntimeException e) {
                    return "bad quest day";
                }
            }
        }
        for (HolidayConfig.MomentDef m : c.moments) {
            if (m == null || m.id == null || m.id.isBlank() || momentStart(m) < 0) return "bad moment";
        }
        if (c.advent != null) {
            if (advent(c) == null) return "bad advent";
            for (HolidayConfig.AdventCell cell : c.advent.cells) {
                if (cell == null || cell.tokens < 0 || (cell.skinId != null && !cell.skinId.isBlank()
                        && !CosmeticRules.validSkinId(cell.skinId))) {
                    return "bad advent cell";
                }
            }
        }
        return null;
    }

    /** Текущее событие: идущее, иначе перерыв, «после», анонс; несколько — раньше начавшееся. null — нет. */
    public static Event current(long now) {
        Event best = null;
        int bestRank = 0;
        for (Event e : events(now)) {
            int rank = switch (e.phase(now)) {
                case LIVE -> 4;
                case BREAK -> 3;
                case AFTERGLOW -> 2;
                case TEASER -> 1;
                case OFF -> 0;
            };
            if (rank > bestRank || (rank == bestRank && rank > 0 && e.window().start().isBefore(best.window().start()))) {
                best = e;
                bestRank = rank;
            }
        }
        return bestRank == 0 ? null : best;
    }

    // ===== сезон: лаунчер, сайт, серверы =====

    /**
     * Ответ {@code /api/v1/public/season} ({@code internal = false}) и {@code /api/v1/network/season} (+ флаги боя).
     * {@code active}/{@code next} — формат лаунчера ({@link LauncherSeason}, {@code pwp-launcher/docs/SEASONS.md});
     * {@code event} — полное событие для сайта и серверов (фаза, даты, тема, валюта, цель, моменты).
     */
    public static Map<String, Object> season(long now, boolean internal) {
        Map<String, Object> out = new LinkedHashMap<>();
        Event e = current(now);
        boolean shown = e != null && LauncherSeason.shown(e.phase(now));
        out.put("active", shown ? LauncherSeason.active(e, now, goalView(e)) : null);
        Event next = null;
        LocalDate day = today(now);
        for (Event x : events(now)) {
            if (!x.row().enabled || !x.window().start().isAfter(day)) continue;
            if (next == null || x.window().start().isBefore(next.window().start())) next = x;
        }
        if (next != null) {
            Map<String, Object> n = new LinkedHashMap<>();
            n.put("id", next.id());
            n.put("start", next.window().start().toString());
            n.put("kind", next.row().kind);
            n.put("teaserAt", iso(next.window().teaser() != null ? next.window().teaser() : next.window().start(), false));
            out.put("next", n);
        } else {
            out.put("next", null);
        }
        out.put("event", e == null ? null : eventView(e, now, internal));
        return out;
    }

    /** id праздника, который лаунчер сейчас оформляет (пусто — нет): для SSE {@code season} и снимка {@code state}. */
    public static String activeSeasonId(long now) {
        Event e = current(now);
        return e != null && LauncherSeason.shown(e.phase(now)) ? e.id() : "";
    }

    static Map<String, Object> eventView(Event e, long now, boolean internal) {
        HolidayConfig c = e.cfg();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", e.id());
        v.put("kind", e.row().kind);
        v.put("phase", e.phase(now).id());
        v.put("rev", e.row().rev);
        v.put("title", c.title);
        v.put("greeting", c.greeting);
        if (e.window().teaser() != null) v.put("teaserAt", iso(e.window().teaser(), false));
        v.put("startsAt", iso(e.window().start(), false));
        v.put("endsAt", iso(e.window().end(), true));
        if (e.window().afterglowUntil() != null) v.put("afterglowUntil", iso(e.window().afterglowUntil(), true));
        List<Map<String, String>> live = new ArrayList<>();
        for (HolidayCalendar.Span s : e.window().live()) live.add(Map.of("start", iso(s.start(), false), "end", iso(s.end(), true)));
        v.put("live", live);
        Map<String, Object> theme = new LinkedHashMap<>();
        theme.put("accent", c.theme.accent);
        theme.put("background", c.theme.background);
        theme.put("particles", c.theme.particles);
        theme.put("sound", c.theme.sound);
        v.put("theme", theme);
        v.put("currency", Map.of("id", c.currency.id, "name", c.currency.name));
        Map<String, Object> goal = goalView(e);
        if (goal != null) v.put("goal", goal);
        List<Map<String, Object>> moments = new ArrayList<>();
        for (HolidayConfig.MomentDef m : c.moments) {
            if (m == null || !m.enabled) continue;
            Map<String, Object> mv = new LinkedHashMap<>();
            mv.put("id", m.id);
            mv.put("at", m.at);
            mv.put("seconds", m.seconds);
            mv.put("title", m.title);
            if (internal) {
                mv.put("startMs", momentStart(m));
                mv.put("rewardSkinId", m.rewardSkinId == null ? "" : m.rewardSkinId);
            }
            moments.add(mv);
        }
        v.put("moments", moments);
        if (c.newsId > 0) v.put("newsId", c.newsId);
        if (internal) {
            JsonObject flags = c.flags == null ? new JsonObject() : c.flags.deepCopy();
            Map<String, Object> g = goalView(e);
            if (g != null) {
                for (HolidayConfig.GoalTier t : c.goal.tiers) {
                    if (t != null && t.unlock != null && !t.unlock.isBlank()) {
                        flags.addProperty(t.unlock, ((Number) g.get("progress")).longValue() >= t.threshold);
                    }
                }
            }
            v.put("flags", flags);
        }
        return v;
    }

    static Map<String, Object> goalView(Event e) {
        HolidayConfig.Goal g = e.cfg().goal;
        if (g == null || g.counter == null || g.counter.isBlank() || g.target <= 0) return null;
        long progress = 0;
        try {
            progress = HolidayRepository.goal(e.id())[0];
        } catch (Exception ex) {
            LOG.warn("Праздники: цель {} не прочитана: {}", e.id(), ex.getMessage());
        }
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", g.counter + "_" + g.target);
        v.put("title", g.title);
        v.put("progress", progress);
        v.put("target", g.target);
        List<Long> tiers = new ArrayList<>();
        for (HolidayConfig.GoalTier t : g.tiers) if (t != null) tiers.add(t.threshold);
        v.put("tiers", tiers);
        v.put("reached", CommunityGoal.reached(goalTiers(g), progress));
        return v;
    }

    static List<CommunityGoal.Tier> goalTiers(HolidayConfig.Goal g) {
        List<CommunityGoal.Tier> out = new ArrayList<>();
        for (HolidayConfig.GoalTier t : g.tiers) if (t != null) out.add(new CommunityGoal.Tier(t.threshold, t.skinId, t.unlock));
        return out;
    }

    static List<EventTrack.Tier> trackTiers(HolidayConfig c) {
        List<EventTrack.Tier> out = new ArrayList<>();
        for (HolidayConfig.TrackTier t : c.track) if (t != null) out.add(new EventTrack.Tier(t.threshold, t.skinId, t.tokens));
        return EventTrack.normalized(out);
    }

    /** Настройки «12 дней фронта» для правила; нет календаря или дата неверна — null. */
    static AdventCalendar.Config advent(HolidayConfig c) {
        if (c.advent == null || c.advent.start == null || c.advent.cells.isEmpty()) return null;
        try {
            return new AdventCalendar.Config(LocalDate.parse(c.advent.start), c.advent.cells.size(),
                            c.advent.minMatchSeconds, c.advent.perDay)
                    .normalized();
        } catch (RuntimeException e) {
            return null;
        }
    }

    static EventTokens.Config tokens(HolidayConfig c) {
        HolidayConfig.Tokens t = c.tokens == null ? new HolidayConfig.Tokens() : c.tokens;
        return new EventTokens.Config(t.participation, t.minParticipationSeconds, t.minScore, t.pointsPerToken,
                t.deedCap, t.supplyUnitsPerDeed, t.win, t.loss, t.perMatchCap, t.perDayCap, t.warmupFactor).normalized();
    }

    static long momentStart(HolidayConfig.MomentDef m) {
        try {
            return OffsetDateTime.parse(m.at).toInstant().toEpochMilli();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    static String iso(LocalDate day, boolean endOfDay) {
        return (endOfDay ? day.plusDays(1).atStartOfDay(HolidayCalendar.ZONE).minusSeconds(1)
                        : day.atStartOfDay(HolidayCalendar.ZONE))
                .toOffsetDateTime()
                .toString();
    }

    static LocalDate today(long now) {
        return Instant.ofEpochMilli(now).atZone(HolidayCalendar.ZONE).toLocalDate();
    }

    // ===== матч =====

    /** Итог по игроку для экрана итогов: заработано, баланс, взятые ступени и выполненные задания. */
    public record Outcome(
            String eventId,
            Map<String, String> currency,
            int tokens,
            long balance,
            long earned,
            List<String> items,
            List<String> quests) {}

    /** Счётчики игрока для правил. */
    static EventTokens.Line line(MatchResult m, MatchPlayer p) {
        String winner = m.winner == null ? "" : m.winner.trim();
        boolean finished = !winner.isEmpty() && !winner.equalsIgnoreCase("NONE") && !winner.equalsIgnoreCase("DRAW");
        boolean won = finished && winner.equalsIgnoreCase(p.team == null ? "" : p.team.trim());
        // командная игра — из записи матча (поля match_players, мод считает по TeamPlay); старый мод — нули
        return new EventTokens.Line(m.mode, m.durationSeconds, p.score, won, finished, p.revives, p.fobsBuilt,
                p.ralliesPlaced, p.suppliesDelivered, p.defends, p.transports, p.vehicleAssists, p.spawnsOn);
    }

    /** Начислить матч всем игрокам (кроме ботов). Пустая карта — события нет или оно не идёт. */
    public static Map<String, Outcome> applyMatch(MatchResult m, long now) {
        Map<String, Outcome> out = new LinkedHashMap<>();
        if (m == null || m.players == null) return out;
        Event e = current(now);
        if (e == null || !e.phase(now).earning()) return out;
        HolidayConfig c = e.cfg();
        EventTokens.Config tc = tokens(c);
        LocalDate day = today(now);
        long goalGain = 0;
        CommunityGoal.Counter counter = c.goal == null ? null : CommunityGoal.Counter.byId(c.goal.counter);
        boolean hasGoal = c.goal != null && c.goal.counter != null && !c.goal.counter.isBlank() && c.goal.target > 0;
        for (MatchPlayer p : m.players) {
            if (!QuestService.played(p) || p.bot) continue;
            try {
                EventTokens.Line l = line(m, p);
                out.put(p.uuid, applyPlayer(e, tc, p, l, m, day, now));
                if (hasGoal) goalGain += CommunityGoal.gain(counter, l, p.captures);
            } catch (Exception ex) {
                LOG.warn("Праздники: игрок {} не начислен: {}", p.uuid, ex.getMessage());
            }
        }
        if (hasGoal && goalGain > 0) addGoal(e, goalGain, now);
        return out;
    }

    private static Outcome applyPlayer(Event e, EventTokens.Config tc, MatchPlayer p, EventTokens.Line l, MatchResult m,
            LocalDate day, long now) throws Exception {
        HolidayConfig c = e.cfg();
        HolidayRepository.Wallet w = HolidayRepository.wallet(p.uuid, e.id());
        int earnedToday = w.earnedOn(day);
        int gain = EventTokens.capForDay(tc, earnedToday, EventTokens.forMatch(tc, l));
        HolidayRepository.addMatch(p.uuid, e.id(), gain, day, earnedToday + gain, now);
        if (gain > 0) LogRepository.log(p.uuid, "EVENT_ADD", gain, "{\"event\":\"" + e.id() + "\",\"reason\":\"MATCH\"}");
        long earnedBefore = w.earned;
        long bonus = 0;
        List<String> items = new ArrayList<>();
        List<String> doneQuests = new ArrayList<>();
        // задания события
        LocalDate start = e.window().start();
        Map<String, Integer> progress = ProgressRepository.questProgress(p.uuid, start);
        EventQuests.Match qm = new EventQuests.Match(l, p.kills + p.vehicleKills, p.captures, p.logisticsPoints, day);
        for (EventQuests.Update u : EventQuests.apply(quests(c), progress, qm)) {
            EventQuests.Quest q = u.quest();
            if (u.after() != u.before()) {
                ProgressRepository.saveQuest(p.uuid, start, q.id(), u.after(), q.target(), u.justDone() ? now : 0, now);
            }
            if (!u.justDone()) continue;
            doneQuests.add(q.id());
            bonus += q.rewardTokens();
            if (q.rewardSkinId() != null && !q.rewardSkinId().isBlank()
                    && CosmeticAwards.grantQuestReward(p.uuid, q.rewardSkinId())) {
                items.add(q.rewardSkinId());
            }
        }
        // «12 дней фронта»: матч от 10 мин открывает следующую наступившую ячейку (не больше двух в день)
        AdventCalendar.Config ac = advent(c);
        if (ac != null) {
            AdventCalendar.State st = HolidayRepository.advent(p.uuid, e.id());
            int cell = AdventCalendar.open(ac, st, day, m.mode, m.durationSeconds);
            if (cell >= 0 && HolidayRepository.openAdvent(p.uuid, e.id(), st.opened(), day,
                    AdventCalendar.after(st, day).openedThatDay())) {
                HolidayConfig.AdventCell ce = c.advent.cells.get(cell);
                bonus += Math.max(0, ce.tokens);
                if (ce.skinId != null && !ce.skinId.isBlank() && grantEvent(p.uuid, ce.skinId)) items.add(ce.skinId);
            }
        }
        // дорожка: по заработанному, ступени с валютой могут дотянуть до следующей
        long earned = earnedBefore + gain + bonus;
        long from = earnedBefore;
        for (int pass = 0; pass < 3 && earned > from; pass++) {
            long extra = 0;
            for (EventTrack.Tier t : EventTrack.newlyReached(trackTiers(c), from, earned)) {
                extra += Math.max(0, t.tokens());
                if (t.skinId() != null && !t.skinId().isBlank() && grantEvent(p.uuid, t.skinId())) items.add(t.skinId());
            }
            from = earned;
            bonus += extra;
            earned += extra;
        }
        if (bonus > 0) {
            HolidayRepository.addBonus(p.uuid, e.id(), bonus, now);
            LogRepository.log(p.uuid, "EVENT_ADD", bonus, "{\"event\":\"" + e.id() + "\",\"reason\":\"QUEST_TRACK\"}");
        }
        // ступени общей цели — и тем, кто зашёл после их взятия
        if (c.goal != null && c.goal.target > 0) {
            long progressNow = HolidayRepository.goal(e.id())[0];
            for (CommunityGoal.Tier t : goalTiers(c.goal)) {
                if (progressNow >= t.threshold() && t.skinId() != null && !t.skinId().isBlank()
                        && grantEvent(p.uuid, t.skinId())) {
                    items.add(t.skinId());
                }
            }
        }
        return new Outcome(e.id(), c.currency == null ? Map.of() : c.currency.name, (int) (gain + bonus), w.balance + gain + bonus, earned, items, doneQuests);
    }

    static List<EventQuests.Quest> quests(HolidayConfig c) {
        List<EventQuests.Quest> out = new ArrayList<>();
        for (HolidayConfig.QuestDef q : c.quests) {
            EventQuests.Kind k = q == null ? null : EventQuests.Kind.byId(q.kind);
            if (k == null || q.target <= 0) continue;
            LocalDate d = q.day == null || q.day.isBlank() ? null : LocalDate.parse(q.day);
            out.add(new EventQuests.Quest(EventQuests.storageId(q.id), k, q.target, Math.max(0, q.rewardTokens), q.rewardSkinId, d));
        }
        return out;
    }

    /** Выдать вещь события (источник EVENT, не продаётся). true — выдана сейчас. */
    static boolean grantEvent(String uuid, String skinId) {
        boolean[] g = new boolean[1];
        try {
            String err = CosmeticAwards.grant(uuid, skinId, CosmeticRules.SOURCE_EVENT, g);
            if (err != null) LOG.warn("Праздники: {} игроку {} не выдан: {}", skinId, uuid, err);
        } catch (Exception ex) {
            LOG.warn("Праздники: {} игроку {} не выдан: {}", skinId, uuid, ex.getMessage());
        }
        return g[0];
    }

    private static void addGoal(Event e, long gain, long now) {
        try {
            long[] r = HolidayRepository.addGoal(e.id(), gain);
            long before = r[0], after = r[1], announcedAt = r[2];
            List<CommunityGoal.Tier> tiers = goalTiers(e.cfg().goal);
            List<CommunityGoal.Tier> reached = CommunityGoal.newlyReached(tiers, before, after);
            if (!reached.isEmpty()) {
                List<String> everyone = HolidayRepository.participants(e.id());
                for (CommunityGoal.Tier t : reached) {
                    if (t.skinId() != null && !t.skinId().isBlank()) for (String u : everyone) grantEvent(u, t.skinId());
                }
                Map<String, Object> pl = new LinkedHashMap<>();
                pl.put("id", e.id());
                pl.put("phase", e.phase(now).id());
                pl.put("rev", e.row().rev);
                pl.put("goal", round2(CommunityGoal.fraction(after, e.cfg().goal.target)));
                pl.put("moment", "goal_tier");
                publish(e.id(), pl);
                HolidayRepository.setAnnounced(e.id(), now);
            } else if (CommunityGoal.shouldAnnounce(before, after, e.cfg().goal.target, GOAL_ANNOUNCE_STEP_PCT,
                    now - announcedAt, GOAL_ANNOUNCE_GAP_MS)) {
                publish(e.id(), seasonPing(e, now, after));
                HolidayRepository.setAnnounced(e.id(), now);
            }
        } catch (Exception ex) {
            LOG.warn("Праздники: цель {} не обновлена: {}", e.id(), ex.getMessage());
        }
    }

    static Map<String, Object> seasonPing(Event e, long now, long goalProgress) {
        Map<String, Object> pl = new LinkedHashMap<>();
        pl.put("id", e.id());
        pl.put("phase", e.phase(now).id());
        pl.put("rev", e.row().rev);
        if (e.cfg().goal != null && e.cfg().goal.target > 0) {
            pl.put("goal", round2(CommunityGoal.fraction(goalProgress, e.cfg().goal.target)));
        }
        return pl;
    }

    static void publish(String key, Map<String, Object> payload) {
        try {
            // key EventHub глушит повторы: у каждого шага цели свой ключ (иначе совпал бы с началом праздника)
            publisher.publish("season", "season:" + key + ":goal:" + payload.get("goal") + ":" + payload.get("moment"), payload);
        } catch (RuntimeException ex) {
            LOG.warn("Праздники: событие season не отправлено: {}", ex.getMessage());
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }

    // ===== игрок: магазин дня, рынок, дорожка, задания =====

    /** Состояние события для игрока (вкладка «Арсенала»). {@code {event: null}} — события нет. */
    public static Map<String, Object> playerState(String uuid, long now) throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        Event e = current(now);
        if (e == null) {
            out.put("event", null);
            return out;
        }
        HolidayConfig c = e.cfg();
        SeasonPhase phase = e.phase(now);
        out.put("event", eventView(e, now, false));
        out.put("phase", phase.id());
        HolidayRepository.Wallet w = HolidayRepository.wallet(uuid, e.id());
        LocalDate day = today(now);
        out.put("balance", w.balance);
        out.put("earned", w.earned);
        out.put("dayEarned", w.earnedOn(day));
        out.put("dayCap", tokens(c).perDayCap());
        out.put("exchangedCoins", w.exchangedCoins);
        out.put("nextDayAt", day.plusDays(1).atStartOfDay(HolidayCalendar.ZONE).toInstant().toEpochMilli());
        Set<String> owned = CosmeticProgressRepository.ownedIds(uuid);
        Map<String, Integer> prices = prices(c);
        List<Map<String, Object>> offers = new ArrayList<>();
        if (phase.shopOpen()) {
            for (String id : todayOffers(uuid, e, owned, now)) offers.add(itemView(id, prices.getOrDefault(id, 0), owned, 0));
        }
        out.put("offers", offers);
        List<Map<String, Object>> market = new ArrayList<>();
        if (phase.marketOpen()) {
            for (DailyOffers.MarketOffer o : marketOffers(uuid, e, owned)) {
                market.add(itemView(o.itemId(), prices.getOrDefault(o.itemId(), 0), owned, o.discountPct()));
            }
        }
        out.put("market", market);
        List<Map<String, Object>> track = new ArrayList<>();
        for (EventTrack.Tier t : trackTiers(c)) {
            Map<String, Object> tv = new LinkedHashMap<>();
            tv.put("threshold", t.threshold());
            tv.put("tokens", t.tokens());
            tv.put("reached", w.earned >= t.threshold());
            if (t.skinId() != null && !t.skinId().isBlank()) tv.put("item", itemView(t.skinId(), 0, owned, 0));
            track.add(tv);
        }
        out.put("track", track);
        Map<String, Integer> progress = ProgressRepository.questProgress(uuid, e.window().start());
        List<Map<String, Object>> qs = new ArrayList<>();
        for (EventQuests.Quest q : quests(c)) {
            if (q.day() != null && !q.day().equals(day)) continue; // задание дня — только в свой день
            Map<String, Object> qv = new LinkedHashMap<>();
            int pr = Math.min(q.target(), progress.getOrDefault(q.id(), 0));
            qv.put("id", q.id());
            qv.put("kind", q.kind().id());
            qv.put("target", q.target());
            qv.put("progress", pr);
            qv.put("done", pr >= q.target());
            qv.put("rewardTokens", q.rewardTokens());
            if (q.rewardSkinId() != null && !q.rewardSkinId().isBlank()) qv.put("item", itemView(q.rewardSkinId(), 0, owned, 0));
            qv.put("daily", q.day() != null);
            qs.add(qv);
        }
        out.put("quests", qs);
        AdventCalendar.Config ac = advent(c);
        if (ac != null) {
            AdventCalendar.State st = HolidayRepository.advent(uuid, e.id());
            Map<String, Object> av = new LinkedHashMap<>();
            av.put("title", c.advent.title);
            av.put("opened", st.opened());
            av.put("available", AdventCalendar.available(ac, day));
            av.put("todayLeft", Math.max(0, ac.perDay() - st.openedOn(day)));
            av.put("minMatchSeconds", ac.minMatchSeconds());
            List<Map<String, Object>> cells = new ArrayList<>();
            for (HolidayConfig.AdventCell ce : c.advent.cells) {
                Map<String, Object> cv = new LinkedHashMap<>();
                cv.put("tokens", ce == null ? 0 : ce.tokens);
                if (ce != null && ce.skinId != null && !ce.skinId.isBlank()) cv.put("item", itemView(ce.skinId, 0, owned, 0));
                cells.add(cv);
            }
            av.put("cells", cells);
            out.put("advent", av);
        }
        return out;
    }

    static Map<String, Integer> prices(HolidayConfig c) {
        Map<String, Integer> m = new LinkedHashMap<>();
        if (c.shop != null) for (HolidayConfig.ShopItem it : c.shop.items) if (it != null && it.skinId != null) m.put(it.skinId, it.price);
        return m;
    }

    /** Предложения дня игрока: выданные сегодня — те же; нет — новые по {@link DailyOffers#pick}, запоминаются. */
    static List<String> todayOffers(String uuid, Event e, Set<String> owned, long now) throws Exception {
        int day = SeasonPhase.dayIndex(e.window(), now);
        Map<Integer, List<String>> history = HolidayRepository.offers(uuid, e.id());
        List<String> today = history.get(day);
        if (today != null) return today;
        Map<String, Integer> last = new HashMap<>();
        history.forEach((d, items) -> items.forEach(id -> last.merge(id, d, Math::max)));
        int count = e.cfg().shop == null ? DailyOffers.DEFAULT_COUNT : e.cfg().shop.offers;
        List<String> picked = DailyOffers.pick(prices(e.cfg()).keySet(), owned, last,
                DailyOffers.seed(uuid, e.id(), day), count <= 0 ? DailyOffers.DEFAULT_COUNT : count);
        HolidayRepository.saveOffers(uuid, e.id(), day, picked);
        return picked;
    }

    /** «Ночной рынок» игрока: стабилен на всё «после» (сид — игрок и событие). */
    static List<DailyOffers.MarketOffer> marketOffers(String uuid, Event e, Set<String> owned) {
        int count = e.cfg().shop == null ? DailyOffers.MARKET_COUNT : e.cfg().shop.marketCount;
        // сид без купленного: рынок не тасуется после покупки (купленное просто помечено owned)
        List<DailyOffers.MarketOffer> all = DailyOffers.market(prices(e.cfg()).keySet(), Set.of(),
                DailyOffers.seed(uuid, e.id(), -1), count <= 0 ? DailyOffers.MARKET_COUNT : count);
        List<DailyOffers.MarketOffer> out = new ArrayList<>(all);
        out.removeIf(o -> o == null);
        return out;
    }

    static Map<String, Object> itemView(String skinId, int price, Set<String> owned, int discount) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("skinId", skinId);
        SkinDefinition d = null;
        try {
            d = SkinRepository.findById(skinId);
        } catch (Exception ex) {
            LOG.warn("Праздники: вещь {} не прочитана: {}", skinId, ex.getMessage());
        }
        v.put("name", d == null ? skinId : d.name);
        v.put("slotType", d == null ? "" : d.slotType);
        v.put("rarity", d == null ? "" : d.rarity);
        v.put("modelPath", d == null || d.modelPath == null ? "" : d.modelPath);
        v.put("owned", owned.contains(skinId));
        if (price > 0) {
            v.put("price", discount > 0 ? DailyOffers.discounted(price, discount) : price);
            if (discount > 0) {
                v.put("oldPrice", price);
                v.put("discount", discount);
            }
        }
        return v;
    }

    /** Итог покупки: ошибка — ключ причины ({@code holiday.buy.<код>}), иначе баланс после. */
    public record Buy(String error, long balance, String skinId) {}

    /** Купить вещь из сегодняшних предложений (или «Ночного рынка» в фазе «после»). */
    public static synchronized Buy buy(String uuid, String skinId, long now) throws Exception {
        Event e = current(now);
        if (e == null) return new Buy("no_event", 0, skinId);
        SeasonPhase phase = e.phase(now);
        Set<String> owned = CosmeticProgressRepository.ownedIds(uuid);
        HolidayRepository.Wallet w = HolidayRepository.wallet(uuid, e.id());
        if (owned.contains(skinId)) return new Buy("owned", w.balance, skinId);
        Integer base = prices(e.cfg()).get(skinId);
        if (base == null || base <= 0) return new Buy("not_for_sale", w.balance, skinId);
        int price;
        if (phase.shopOpen()) {
            if (!todayOffers(uuid, e, owned, now).contains(skinId)) return new Buy("not_today", w.balance, skinId);
            price = base;
        } else if (phase.marketOpen()) {
            DailyOffers.MarketOffer o = null;
            for (DailyOffers.MarketOffer x : marketOffers(uuid, e, owned)) if (x.itemId().equals(skinId)) o = x;
            if (o == null) return new Buy("not_today", w.balance, skinId);
            price = DailyOffers.discounted(base, o.discountPct());
        } else {
            return new Buy("closed", w.balance, skinId);
        }
        if (!HolidayRepository.spend(uuid, e.id(), price, now)) return new Buy("no_money", w.balance, skinId);
        boolean[] g = new boolean[1];
        String err;
        try {
            err = CosmeticAwards.grant(uuid, skinId, CosmeticRules.SOURCE_EVENT, g);
        } catch (Exception ex) {
            err = ex.getMessage();
        }
        if (err != null || !g[0]) {
            HolidayRepository.refund(uuid, e.id(), price, now);
            LOG.warn("Праздники: покупка {} игроком {} отменена: {}", skinId, uuid, err == null ? "уже есть" : err);
            return new Buy(err == null ? "owned" : "failed", w.balance, skinId);
        }
        LogRepository.log(uuid, "EVENT_SPEND", price, "{\"event\":\"" + e.id() + "\",\"skin_id\":\"" + skinId + "\"}");
        return new Buy(null, w.balance - price, skinId);
    }

    // ===== моменты (перемирие) =====

    /** Сервер сообщил, кто был в сети во время момента: выдать награду момента. Возвращает число выданных. */
    public static int moment(String eventId, String momentId, List<String> uuids, long now) {
        Event e = null;
        for (Event x : events(now)) if (x.id().equals(eventId)) e = x;
        if (e == null || !e.row().enabled || uuids == null) return 0;
        HolidayConfig.MomentDef m = null;
        for (HolidayConfig.MomentDef x : e.cfg().moments) if (x != null && x.enabled && momentId.equals(x.id)) m = x;
        if (m == null || m.rewardSkinId == null || m.rewardSkinId.isBlank()) return 0;
        long start = momentStart(m);
        // окно приёма: от начала до часа после конца (сервер мог прислать с опозданием)
        if (now < start - 60_000 || now > start + m.seconds * 1000L + 3_600_000) return 0;
        int n = 0;
        Set<String> seen = new HashSet<>();
        for (String u : uuids) {
            if (u == null || u.isBlank() || !seen.add(u) || seen.size() > 500) continue;
            if (grantEvent(u, m.rewardSkinId)) n++;
        }
        return n;
    }

    // ===== обмен остатка =====

    /** Раз в несколько минут: события, кончившиеся совсем, меняют остаток валюты на Coins (один раз). */
    public static void exchangeTick(long now) {
        for (Event e : events(now)) {
            if (e.row().exchangedAt > 0 || !SeasonPhase.finished(e.window(), now)) continue;
            HolidayConfig.Exchange x = e.cfg().exchange == null ? new HolidayConfig.Exchange() : e.cfg().exchange;
            try {
                int n = 0;
                for (Map.Entry<String, Long> l : HolidayRepository.leftovers(e.id()).entrySet()) {
                    long coins = TokenExchange.coins(l.getValue(), x.firstAmount, x.firstRate, x.restRate);
                    if (!HolidayRepository.exchange(l.getKey(), e.id(), l.getValue(), coins, now)) continue;
                    if (coins > 0) {
                        CurrencyRepository.add(l.getKey(), coins);
                        LogRepository.log(l.getKey(), "COINS_ADD", coins,
                                "{\"reason\":\"EVENT_EXCHANGE\",\"event\":\"" + e.id() + "\"}");
                    }
                    n++;
                }
                if (HolidayRepository.markExchanged(e.id(), now)) {
                    LOG.info("Праздники: остаток {} обменян на Coins у {} игроков", e.id(), n);
                    invalidate();
                }
            } catch (Exception ex) {
                LOG.warn("Праздники: обмен остатка {} не завершён: {}", e.id(), ex.getMessage());
            }
        }
    }
}
