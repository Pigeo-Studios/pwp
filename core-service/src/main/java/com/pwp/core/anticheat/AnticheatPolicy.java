package com.pwp.core.anticheat;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Правила античита в core без БД и HTTP (тест {@code AnticheatPolicyTest}).
 *
 * <ul>
 *   <li>Серьёзность детекта — из правила в БД ({@code anticheat_blacklist}); клиенту не доверяем:
 *       без правила его оценка обрезается до {@link #MAX_CLIENT_SEVERITY}, то есть сам себе кик
 *       он не назначит и порог не «занизит» — кик решает только правило.</li>
 *   <li>Кадр экрана агент шлёт только по запросу (правило или модератор): id запроса —
 *       {@link #newShotId()}, проверка формы — {@link #validShotId(String)}.</li>
 *   <li>Фильтр списка детектов веб-модерации — {@link #detectionFilter}.</li>
 * </ul>
 */
public final class AnticheatPolicy {
    private AnticheatPolicy() {}

    /** Потолок серьёзности, которую клиент может заявить сам (порог кика по умолчанию — 100). */
    public static final int MAX_CLIENT_SEVERITY = 9;

    /** Сколько живёт невыполненный запрос кадра (агент спрашивает heartbeat'ом). */
    public static final long SHOT_REQUEST_TTL_MINUTES = 10;

    /** Вердикты модератора по детекту; null в БД — «не разобран». */
    public static final Set<String> VERDICTS = Set.of("false-positive", "confirmed");

    /** Донат-тиры; NONE в БД — NULL. */
    public static final List<String> DONATE_TIERS = List.of("NONE", "SILVER", "GOLD", "PLATINUM");

    private static final SecureRandom RNG = new SecureRandom();
    private static final char[] ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    /** Серьёзность детекта: правило БД, если есть; иначе оценка клиента в [0, MAX_CLIENT_SEVERITY]. */
    public static int effectiveSeverity(Integer ruleSeverity, int claimed) {
        if (ruleSeverity != null) return Math.max(0, ruleSeverity);
        return Math.max(0, Math.min(claimed, MAX_CLIENT_SEVERITY));
    }

    /** Кикать ли: серьёзность не ниже порога {@code anticheat.banSeverity}. */
    public static boolean shouldKick(int severity, int banSeverity) {
        return severity >= banSeverity;
    }

    /** Новый id запроса кадра (агент принимает {@code [A-Za-z0-9-]{1,40}}). */
    public static String newShotId() {
        StringBuilder sb = new StringBuilder("s-");
        for (int i = 0; i < 16; i++) sb.append(ALPHABET[RNG.nextInt(ALPHABET.length)]);
        return sb.toString();
    }

    public static boolean validShotId(String id) {
        return id != null && id.matches("[A-Za-z0-9-]{1,40}");
    }

    /** Донат-тир для БД: null — снять (NONE); IllegalArgumentException — неизвестный. */
    public static String donateTierForDb(String tier) {
        String t = tier == null ? "NONE" : tier.trim().toUpperCase(Locale.ROOT);
        if (!DONATE_TIERS.contains(t)) throw new IllegalArgumentException("unknown tier");
        return t.equals("NONE") ? null : t;
    }

    /** Кто запросил кадр — для аудита: «rule:<сигнатура>» или uuid модератора / «api-key». */
    public static String ruleRequester(String signature) {
        String s = signature == null ? "" : signature;
        return "rule:" + (s.length() > 59 ? s.substring(0, 59) : s);
    }

    /** WHERE (с ведущим " WHERE ") и параметры по порядку. */
    public record Filter(String where, List<Object> params) {}

    /**
     * Фильтр детектов. Все параметры необязательны (null/пусто — без условия).
     *
     * @param type        тип детекта (точно)
     * @param player      ник (подстрока) или uuid (точно)
     * @param minSeverity не ниже
     * @param source      launcher | agent | p5
     * @param verdict     open (не разобран) | false-positive | confirmed
     * @param sinceHours  за последние N часов
     * @param hideAlive   скрыть служебные «agent-alive»
     */
    public static Filter detectionFilter(String type, String player, Integer minSeverity, String source,
                                         String verdict, Integer sinceHours, boolean hideAlive) {
        List<String> cond = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        if (hideAlive) cond.add("d.type <> 'agent-alive'");
        if (notBlank(type)) {
            cond.add("d.type = ?");
            params.add(type.trim());
        }
        if (notBlank(player)) {
            String p = player.trim();
            cond.add("(d.player_uuid = ? OR p.nickname LIKE ? ESCAPE '!')");
            params.add(p);
            params.add("%" + escapeLike(p) + "%");
        }
        if (minSeverity != null && minSeverity > 0) {
            cond.add("d.severity >= ?");
            params.add(minSeverity);
        }
        if (notBlank(source)) {
            cond.add("d.source = ?");
            params.add(source.trim());
        }
        if (notBlank(verdict)) {
            if (verdict.equals("open")) {
                cond.add("d.verdict IS NULL");
            } else if (VERDICTS.contains(verdict)) {
                cond.add("d.verdict = ?");
                params.add(verdict);
            }
        }
        if (sinceHours != null && sinceHours > 0) {
            cond.add("d.created_at > DATE_SUB(CURRENT_TIMESTAMP, INTERVAL ? HOUR)");
            params.add(Math.min(sinceHours, 24 * 365));
        }
        return new Filter(cond.isEmpty() ? "" : " WHERE " + String.join(" AND ", cond), params);
    }

    /** Экранирует % _ ! для LIKE ... ESCAPE '!'. */
    static String escapeLike(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
