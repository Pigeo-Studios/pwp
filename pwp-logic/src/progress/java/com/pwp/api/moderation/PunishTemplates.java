package com.pwp.api.moderation;

import com.pwp.api.security.StaffPerm;
import java.util.List;
import java.util.Locale;

/**
 * Шаблоны наказаний: категория нарушения → лестница ступеней (повтор — строже, как punishment ladders LiteBans/Gavel).
 * Сервер считает, сколько раз игрок уже наказан по категории за {@link #WINDOW_DAYS} дней (истёкшие предупреждения
 * не считаются), и предлагает следующую ступень; право на неё — {@link Step#perm()}: не хватает — «Передать
 * старшему». Общий код игры, сайта и core ({@code pwp-logic/src/progress}). Подписи — {@code
 * pwp_core.staff.tpl.<id>} и {@code .reason} (короткая причина игроку).
 */
public final class PunishTemplates {
    /** Окно счёта повторов. */
    public static final int WINDOW_DAYS = 90;

    /** Предупреждение живёт столько дней, потом серое и в лестницу не идёт. */
    public static final int WARN_DAYS = 90;

    public enum Kind {
        WARN,
        MUTE,
        KICK,
        BAN
    }

    /** Ступень: вид и срок в минутах (0 у бана — навсегда, у предупреждения и кика срока нет). */
    public record Step(Kind kind, int minutes) {
        /** Право на ступень (срок → короткий/долгий мут, бан на срок/навсегда). */
        public StaffPerm perm() {
            return switch (kind) {
                case WARN -> StaffPerm.PLAYER_WARN;
                case MUTE -> StaffPerm.forMute(minutes);
                case KICK -> StaffPerm.PUNISH_KICK;
                case BAN -> StaffPerm.forBan(minutes);
            };
        }

        /** Срок для бана вида {@code 3d}/{@code 12h}/{@code 30m}/{@code perm}. */
        public String banDuration() {
            if (minutes <= 0) return "perm";
            if (minutes % 1440 == 0) return (minutes / 1440) + "d";
            if (minutes % 60 == 0) return (minutes / 60) + "h";
            return minutes + "m";
        }
    }

    public record Template(String id, List<Step> ladder) {
        public String langKey() {
            return "pwp_core.staff.tpl." + id;
        }

        public String reasonKey() {
            return "pwp_core.staff.tpl." + id + ".reason";
        }
    }

    private static Step warn() {
        return new Step(Kind.WARN, 0);
    }

    private static Step mute(int min) {
        return new Step(Kind.MUTE, min);
    }

    private static Step kick() {
        return new Step(Kind.KICK, 0);
    }

    private static Step ban(int min) {
        return new Step(Kind.BAN, min);
    }

    private static final int H = 60;
    private static final int D = 24 * H;

    /** Порядок = порядок в форме. */
    public static final List<Template> ALL = List.of(
            new Template("insult", List.of(warn(), mute(30), mute(D), ban(3 * D))),
            new Template("spam", List.of(warn(), mute(15), mute(2 * H), mute(D))),
            new Template("teamkill", List.of(warn(), kick(), ban(D), ban(7 * D))),
            new Template("grief", List.of(warn(), kick(), ban(3 * D), ban(14 * D))),
            new Template("role_abuse", List.of(warn(), kick(), ban(D))),
            new Template("ads", List.of(mute(D), ban(7 * D), ban(0))),
            new Template("cheat", List.of(ban(0))));

    private PunishTemplates() {}

    public static Template byId(String id) {
        if (id == null) return null;
        String k = id.trim().toLowerCase(Locale.ROOT);
        for (Template t : ALL) if (t.id.equals(k)) return t;
        return null;
    }

    /** Прошлое наказание игрока: категория (может быть пустой), вид, когда и до какого времени (0 — без срока). */
    public record Past(String category, String type, long createdAt, long expiresAt) {}

    /** Сколько раз игрок наказан по категории в окне; истёкшие предупреждения и снятия не считаются. */
    public static int priorCount(String category, List<Past> history, long now) {
        if (category == null || history == null) return 0;
        long from = now - WINDOW_DAYS * 24L * 3600_000L;
        int n = 0;
        for (Past p : history) {
            if (p == null || !category.equalsIgnoreCase(p.category()) || p.createdAt() < from) continue;
            String type = p.type() == null ? "" : p.type().toUpperCase(Locale.ROOT);
            if (type.startsWith("UN") || type.equals("REVOKE")) continue;
            if (type.equals("WARN") && p.expiresAt() > 0 && p.expiresAt() <= now) continue;
            n++;
        }
        return n;
    }

    /** Следующая ступень (после последней — последняя). */
    public static Step next(Template t, int prior) {
        if (t == null || t.ladder.isEmpty()) return null;
        return t.ladder.get(Math.max(0, Math.min(prior, t.ladder.size() - 1)));
    }

    /** Ступень по истории (null — нет такого шаблона). */
    public static Step suggest(String templateId, List<Past> history, long now) {
        Template t = byId(templateId);
        return t == null ? null : next(t, priorCount(t.id, history, now));
    }
}
