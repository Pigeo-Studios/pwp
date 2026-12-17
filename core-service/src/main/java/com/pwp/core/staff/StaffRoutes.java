package com.pwp.core.staff;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Право маршрута {@code /api/v1/admin/*}: метод + путь → {@link StaffPerm} (или минимальная роль). Сессия персонала
 * проходит, если её роль имеет право по действующей таблице ({@link com.pwp.api.security.StaffPermTable}); маршрут
 * без строки — ADMIN, как было до ролей. Тоньше маршрута (срок бана, роль цели, вид выдачи) хэндлер проверяет сам
 * через {@link StaffAccess#require}. Новый маршрут персонала — строка здесь.
 */
public final class StaffRoutes {
    private StaffRoutes() {}

    /** Что нужно маршруту: право или (если права нет) роль. */
    public record Need(StaffPerm perm, AccessLevel level) {
        public boolean allows(AccessLevel role, com.pwp.api.security.StaffPermTable table) {
            if (role == null) return false;
            return perm != null ? table.allows(role, perm) : role.atLeast(level);
        }

        public String describe() {
            return perm != null ? perm.id : level.name();
        }
    }

    private record Rule(Pattern pattern, Need need) {}

    private static Rule r(String rule, StaffPerm perm) {
        int sp = rule.indexOf(' ');
        return new Rule(
                Pattern.compile("^(" + rule.substring(0, sp) + ") /api/v1/admin/" + rule.substring(sp + 1) + "/?$"),
                new Need(perm, null));
    }

    private static Rule lvl(String rule, AccessLevel level) {
        int sp = rule.indexOf(' ');
        return new Rule(
                Pattern.compile("^(" + rule.substring(0, sp) + ") /api/v1/admin/" + rule.substring(sp + 1) + "/?$"),
                new Need(null, level));
    }

    /** Порядок важен: первое совпадение. */
    private static final List<Rule> RULES = List.of(
            // свой профиль, права и сводка смены — любому персоналу
            lvl("GET me", AccessLevel.HELPER),
            lvl("POST logout", AccessLevel.HELPER),
            lvl("GET staff/(permissions|templates|summary)", AccessLevel.HELPER),
            r("POST staff/permissions", StaffPerm.STAFF_PERMS),
            r("GET (staff/audit|audit|logs)", StaffPerm.STAFF_AUDIT),
            // игроки: поиск, карточка, история, заметки, предупреждение
            r("POST find-user", StaffPerm.PLAYER_CARD),
            r("GET (players|player/[^/]+/(card|punishments|notes|suggest))", StaffPerm.PLAYER_CARD),
            r("POST player/[^/]+/notes", StaffPerm.PLAYER_NOTE),
            r("POST warn", StaffPerm.PLAYER_WARN),
            // обращения
            r("GET (reports|reports/target/[^/]+|reports/by-reporter/[^/]+)", StaffPerm.TICKETS_VIEW),
            r("POST (reports/claim|reports/reply|inbox/claim)", StaffPerm.TICKETS_REPLY),
            r("POST reports/escalate", StaffPerm.TICKETS_ESCALATE),
            r("POST (reports/resolve|reports/[^/]+/close)", StaffPerm.TICKETS_RESOLVE),
            r("(GET|POST) feedback(/.*)?", StaffPerm.TICKETS_BUGS),
            // наказания: срок бана хэндлер уточняет (forBan)
            r("POST ban", StaffPerm.PUNISH_BAN_TEMP),
            r("POST unban", StaffPerm.PUNISH_REVOKE),
            r("(GET|POST) (hwid-ban|hwid-unban|hwid-bans|player-hwid)", StaffPerm.PUNISH_HWID),
            r("GET anticheat(/.*)?", StaffPerm.ANTICHEAT_VIEW),
            r("POST anticheat(/.*)?", StaffPerm.ANTICHEAT_MANAGE),
            // роли и аккаунты: роль цели хэндлер уточняет (staff.roles для админа и владельца)
            r("POST set-role", StaffPerm.STAFF_ROLES_JUNIOR),
            r("POST delete-account", StaffPerm.SERVER_ACCOUNTS),
            r("POST broadcast", StaffPerm.CHAT_BROADCAST),
            // выдача: вид хэндлер уточняет (монеты, предмет, поддержка)
            r("(GET|POST) support(/.*)?", StaffPerm.GRANT_SUPPORT),
            r("POST grant/item", StaffPerm.CATALOG_EDIT),
            r("(GET|POST) (grant|grant/catalog|revoke|cosmetics/grant|cosmetics/grant-beta)", StaffPerm.GRANT_COSMETIC),
            r("(GET|POST) (cosmetics/item|cases|cases/save|catalog(/.*)?)", StaffPerm.CATALOG_EDIT),
            // сообщество
            r("(GET|POST) clans(/.*)?", StaffPerm.CLANS_MODERATE),
            r("GET tournaments(/.*)?", StaffPerm.TOURNAMENT_JUDGE),
            r("POST tournaments/[^/]+/(result|reset)", StaffPerm.TOURNAMENT_JUDGE),
            r("POST tournaments(/.*)?", StaffPerm.TOURNAMENT_MANAGE),
            r("(GET|POST) social/config", StaffPerm.SOCIAL_CONFIG),
            // контент и сервер
            r("(GET|POST|PUT|DELETE) news(/.*)?", StaffPerm.NEWS),
            r("(GET|POST|PUT|DELETE) events(/.*)?", StaffPerm.EVENTS),
            r("(GET|POST) backup(/.*)?", StaffPerm.SERVER_BACKUP),
            r("GET (stats|schema|metrics(/.*)?)", StaffPerm.SERVER_METRICS));

    private static final Need DEFAULT = new Need(null, AccessLevel.ADMIN);

    /** Что нужно для {@code method path} (путь — полный, {@code /api/v1/admin/...}). */
    public static Need of(String method, String path) {
        String key = method.toUpperCase(Locale.ROOT) + " " + path;
        for (Rule rule : RULES) if (rule.pattern.matcher(key).matches()) return rule.need;
        return DEFAULT;
    }
}
