package com.pwp.core.support;

import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.support.SupportGoal;
import com.pwp.api.support.SupportRules;
import com.pwp.core.progress.CosmeticAwards;
import java.sql.Timestamp;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Поддержка PWP» ({@code docs/SUPPORT.md}): выдача и отзыв статуса (титулы стажа догоняются сразу), цель сбора
 * месяца и награда всем, кто сыграл в месяце с закрытой целью. Деньги в core не проходят: владелец вносит суммы
 * руками (веб-модерация), позже то же сделает вебхук платёжного сервиса через {@link #grant}.
 */
public final class SupportService {
    private static final Logger LOG = LoggerFactory.getLogger(SupportService.class);

    /** Сколько ников на стене благодарности. */
    static final int WALL_LIMIT = 200;

    private static final long PUBLIC_TTL_MS = 60_000L;
    private static volatile Map<String, Object> publicCache;
    private static volatile long publicCachedAt;

    /** Ключ «Всем всё» в {@code support_config}. */
    static final String FREE_TIER = "free_tier";

    private static final long FREE_TTL_MS = 15_000L;
    private static volatile int freeTier = -1;
    private static volatile long freeReadAt;

    private SupportService() {}

    /**
     * «Всем всё» (тест или праздник): ступень эффектов лобби, открытая каждому (0 — выключено). Значок у ника и место
     * в очереди не даёт — только полёт, след, крылья, пейнтбол, высадку. Ошибка базы — 0.
     */
    public static int freeTier() {
        long now = System.currentTimeMillis();
        if (freeTier >= 0 && now - freeReadAt < FREE_TTL_MS) return freeTier;
        try {
            int v = SupportRepository.config(FREE_TIER);
            freeTier = SupportRules.validTier(v) ? v : 0;
        } catch (Exception e) {
            LOG.warn("«Всем всё» не прочитано: {}", e.getMessage());
            if (freeTier < 0) freeTier = 0;
        }
        freeReadAt = now;
        return freeTier;
    }

    /** Включить «Всем всё» на ступень {@code tier} (0 — выключить). */
    public static void setFreeTier(int tier, String by, long now) throws Exception {
        if (tier != 0 && !SupportRules.validTier(tier)) throw new IllegalArgumentException("tier");
        SupportRepository.setConfig(FREE_TIER, tier, by, now);
        freeTier = tier;
        freeReadAt = now;
    }

    /** «Ступень N, +M мес.»: продлить, сохранить, выдать титулы стажа. */
    public static SupportRules.State grant(String uuid, int tier, int months, long now) throws Exception {
        SupportRules.State s = SupportRules.extend(SupportRepository.get(uuid), now, tier, months);
        SupportRepository.save(uuid, s, now);
        CosmeticAwards.checkEarned(uuid);
        invalidate();
        return s;
    }

    /** Отзыв N мес. (ошибочная выдача). Выданные титулы стажа остаются — это отдельный «Забрать» предмета. */
    public static SupportRules.State revoke(String uuid, int tier, int months, long now) throws Exception {
        SupportRules.State s = SupportRules.revoke(SupportRepository.get(uuid), now, tier, months);
        SupportRepository.save(uuid, s, now);
        invalidate();
        return s;
    }

    /** Стаж для дорожки титулов ({@code CosmeticRules.Track.SUPPORT}); ошибка базы — 0 (титулы догонятся позже). */
    public static long months(String uuid) {
        try {
            return SupportRepository.get(uuid).months();
        } catch (Exception e) {
            LOG.warn("Стаж поддержки {} не прочитан: {}", uuid, e.getMessage());
            return 0;
        }
    }

    /** Статус игрока; ошибка базы — «нет»: статус просто не показывается. */
    public static SupportRules.State state(String uuid) {
        try {
            return SupportRepository.get(uuid);
        } catch (Exception e) {
            LOG.warn("Статус поддержки {} не прочитан: {}", uuid, e.getMessage());
            return SupportRules.State.NONE;
        }
    }

    /** Сроки ступеней {@code [до1, до2, до3]} — моду (значок, очередь, эффекты лобби считает он по своим часам). */
    public static long[] untils(String uuid) {
        SupportRules.State s = state(uuid);
        return new long[] {s.until1(), s.until2(), s.until3()};
    }

    /** Цель текущего месяца (не задана — null). */
    public static SupportGoal.Goal currentGoal(long now) throws Exception {
        return SupportRepository.goal(SupportRules.monthKey(now));
    }

    /** Итог правки цели: сохранённая цель и сколько игроков получили награду сейчас. */
    public record GoalUpdate(SupportGoal.Goal goal, int rewarded) {}

    /**
     * Цель месяца: {@code target}/{@code raised} — новые значения (null — не менять), {@code add} — прибавить к
     * собранному (поступил перевод). Закрылась сейчас и это текущий месяц — награда всем, кто уже сыграл в нём.
     */
    public static GoalUpdate updateGoal(String month, Long target, Long raised, long add, String reward, long now)
            throws Exception {
        SupportGoal.Goal before = SupportRepository.goal(month);
        long t = target != null ? target : before == null ? 0 : before.targetCents();
        long r = (raised != null ? raised : before == null ? 0 : before.raisedCents()) + add;
        String rw = reward != null ? reward.trim() : before == null ? "" : before.reward();
        String err = SupportGoal.validate(month, t, r);
        if (err != null) throw new IllegalArgumentException(err);
        if (!rw.isEmpty() && (!CosmeticRules.validSkinId(rw) || CosmeticAwards.slotRarity(rw) == null)) {
            throw new IllegalArgumentException("reward");
        }
        SupportGoal.Goal after = new SupportGoal.Goal(month, t, r, rw);
        SupportRepository.saveGoal(after, now);
        invalidate();
        int rewarded = 0;
        if (SupportGoal.newlyReached(before, after) && month.equals(SupportRules.monthKey(now))) {
            rewarded = rewardAll(after);
        }
        return new GoalUpdate(after, rewarded);
    }

    /** Всем, кто сыграл в месяце цели, — награда (идемпотентно: у кого уже есть, не дублируется). */
    static int rewardAll(SupportGoal.Goal g) throws Exception {
        YearMonth ym = YearMonth.parse(g.month());
        Timestamp from = Timestamp.from(ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant());
        int n = 0;
        for (String uuid : SupportRepository.playedSince(from)) {
            if (giveReward(uuid, g)) n++;
        }
        LOG.info("Цель сбора {} закрыта: награда {} выдана {} игрокам", g.month(), g.rewardOrDefault(), n);
        return n;
    }

    /** После матча игрока: цель месяца закрыта — награда (если ещё нет). Выданное — для «нового» после матча. */
    public static List<String> matchReward(String uuid, long now) {
        List<String> out = new ArrayList<>();
        try {
            SupportGoal.Goal g = currentGoal(now);
            if (g != null && g.reached() && giveReward(uuid, g)) out.add(g.rewardOrDefault());
        } catch (Exception e) {
            LOG.warn("Награда цели сбора игроку {} не выдана: {}", uuid, e.getMessage());
        }
        return out;
    }

    private static boolean giveReward(String uuid, SupportGoal.Goal g) throws Exception {
        boolean[] granted = new boolean[1];
        String err = CosmeticAwards.grant(uuid, g.rewardOrDefault(), CosmeticRules.SOURCE_SUPPORT, granted);
        if (err != null) {
            LOG.warn("Награда цели сбора {} не выдана {}: {}", g.rewardOrDefault(), uuid, err);
            return false;
        }
        return granted[0];
    }

    /** Статус для самого игрока (кабинет, лаунчер): срок, дни, стаж, ступени, согласие на стену. */
    public static Map<String, Object> playerView(String uuid, long now) throws Exception {
        SupportRules.State s = SupportRepository.get(uuid);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("active", s.active(now));
        m.put("tier", s.tier(now));
        m.put("until", s.untilMs());
        m.put("untils", new long[] {s.until1(), s.until2(), s.until3()});
        m.put("daysLeft", SupportRules.daysLeft(s.untilMs(), now));
        m.put("months", s.months());
        m.put("stage", SupportRules.stage(s.months()));
        m.put("nextStage", SupportRules.nextStage(s.months()));
        m.put("onWall", SupportRepository.onWall(uuid));
        return m;
    }

    /**
     * Публичное (сайт, лаунчер, лобби): цель месяца, сколько поддерживают, стена благодарности (только с согласия,
     * без uuid). Кэш 60 с; правки сбрасывают его.
     */
    public static Map<String, Object> publicView(long now) throws Exception {
        Map<String, Object> cached = publicCache;
        if (cached != null && now - publicCachedAt < PUBLIC_TTL_MS) return cached;
        Map<String, Object> out = new LinkedHashMap<>();
        String month = SupportRules.monthKey(now);
        SupportGoal.Goal g = SupportRepository.goal(month);
        Map<String, Object> goal = new LinkedHashMap<>();
        goal.put("month", month);
        goal.put("currency", "EUR");
        goal.put("targetCents", g == null ? 0 : g.targetCents());
        goal.put("raisedCents", g == null ? 0 : g.raisedCents());
        goal.put("target", SupportGoal.money(g == null ? 0 : g.targetCents()));
        goal.put("raised", SupportGoal.money(g == null ? 0 : g.raisedCents()));
        goal.put("fraction", g == null ? 0.0 : g.fraction());
        goal.put("reached", g != null && g.reached());
        goal.put("reward", g == null ? SupportGoal.DEFAULT_REWARD : g.rewardOrDefault());
        out.put("goal", goal);
        out.put("supporters", SupportRepository.activeCount(now));
        List<Map<String, Object>> wall = new ArrayList<>();
        for (SupportRepository.Row r : SupportRepository.wall(WALL_LIMIT)) {
            Map<String, Object> w = new LinkedHashMap<>();
            w.put("name", r.nickname());
            w.put("months", r.state().months());
            w.put("tier", r.state().tier(now));
            wall.add(w);
        }
        out.put("wall", wall);
        publicCache = out;
        publicCachedAt = now;
        return out;
    }

    /** Сбросить кэш публичного вида (правка статуса, цели, согласия на стену). */
    public static void invalidate() {
        publicCache = null;
    }
}
