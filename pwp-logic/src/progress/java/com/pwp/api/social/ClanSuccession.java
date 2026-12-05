package com.pwp.api.social;

import com.pwp.api.social.ClanRules.Role;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Автопередача главы неактивного клана ({@code docs/CLAN_ROLES_PLAN.md} §1.3): глава не заходил дольше
 * {@link SocialConfig#CLAN_LEADER_IDLE_DAYS} дней — главой становится старший по роли среди активных (заходили за
 * {@link SocialConfig#CLAN_ACTIVE_DAYS}), при равенстве — вступивший раньше. Активных нет — клан «спит», никого не
 * назначаем. За {@link #WARN_DAYS} дней до срока главу и заместителей предупреждают.
 */
public final class ClanSuccession {
    /** За сколько дней до автопередачи предупредить. */
    public static final int WARN_DAYS = 7;

    private ClanSuccession() {}

    /** Кандидат в главы: роль, когда вступил, когда последний раз был в игре. */
    public record Candidate(String uuid, Role role, long joinedAt, long lastSeenAt) {}

    /** Пора ли передавать: глава не был в игре дольше {@code idleDays} (0 — автопередача выключена). */
    public static boolean leaderIdle(long leaderLastSeen, long now, int idleDays) {
        if (idleDays <= 0 || leaderLastSeen <= 0) return false;
        return now - leaderLastSeen >= idleDays * ClanRules.DAY_MS;
    }

    /** Когда предупредить (мс): за {@link #WARN_DAYS} до срока, но не раньше, чем глава пропал. */
    public static long warnAt(long leaderLastSeen, int idleDays) {
        long due = leaderLastSeen + idleDays * ClanRules.DAY_MS;
        return Math.max(leaderLastSeen, due - WARN_DAYS * ClanRules.DAY_MS);
    }

    /**
     * Предупредить ли сейчас: автопередача включена, срок предупреждения настал, а с последнего предупреждения глава
     * не появлялся (иначе предупреждаем заново в следующий раз).
     */
    public static boolean shouldWarn(long leaderLastSeen, long warnedAt, long now, int idleDays) {
        if (idleDays <= 0 || leaderLastSeen <= 0) return false;
        if (leaderIdle(leaderLastSeen, now, idleDays)) return false;
        return now >= warnAt(leaderLastSeen, idleDays) && warnedAt < leaderLastSeen;
    }

    /** Преемник: не глава, был в игре за {@code activeDays}; старше роль → раньше вступил → меньший uuid. */
    public static Optional<String> pick(List<Candidate> members, long now, int activeDays) {
        long activeMs = Math.max(1, activeDays) * ClanRules.DAY_MS;
        return members.stream()
                .filter(m -> m.role() != Role.LEADER)
                .filter(m -> m.lastSeenAt() > 0 && now - m.lastSeenAt() <= activeMs)
                .min(Comparator.comparing((Candidate m) -> -m.role().ordinal())
                        .thenComparingLong(Candidate::joinedAt)
                        .thenComparing(Candidate::uuid))
                .map(Candidate::uuid);
    }
}
