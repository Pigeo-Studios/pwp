package com.pwp.core.staff;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import io.javalin.http.Context;
import java.util.Map;
import java.util.Set;

/**
 * Личные данные игрока в ответах {@code /api/v1/admin/*}: IP, HWID, почта, Telegram, Discord — только с правом
 * {@link StaffPerm#PLAYER_PRIVATE} (по умолчанию ADMIN+; помощнику и модератору — нет). Ключ API (сервер, бот,
 * пульт) — роль OWNER, ему можно. Такой ключ в ответ персоналу кладётся только через {@link #put}: статический тест
 * {@code PersonalFieldsAccessTest} ищет «голые» {@code put("last_ip"…)} и т. п. в admin-контроллерах.
 */
public final class PersonalFields {
    /** Ключи ответа с личными данными. */
    public static final Set<String> KEYS = Set.of("last_ip", "ip", "hwid", "email", "telegram_id", "discord_id");

    private PersonalFields() {}

    /** Можно ли роли видеть личные данные (по действующей таблице прав, с переопределениями владельца). */
    public static boolean allowed(AccessLevel role) {
        return role != null && StaffPermTable.current().allows(role, StaffPerm.PLAYER_PRIVATE);
    }

    /** Можно ли исполнителю запроса видеть личные данные. */
    public static boolean allowed(Context ctx) {
        return StaffAccess.has(ctx, StaffPerm.PLAYER_PRIVATE);
    }

    /** Кладёт личное поле в ответ, только если можно; иначе поля в ответе нет совсем. */
    public static void put(Map<String, Object> m, String key, Object value, boolean allowed) {
        if (allowed) m.put(key, value);
    }

    /**
     * Начало токена сессии (лаунчер, агент античита) — отличить сессии в списке. Целиком токен не отдаётся никому:
     * по нему агент шлёт пульс и детекты, с полным токеном персонал мог бы «держать живой» чужую сессию.
     */
    public static String tokenPrefix(String token) {
        if (token == null || token.isEmpty()) return null;
        return token.length() <= 8 ? "…" : token.substring(0, 8) + "…";
    }

    /** Убирает личные поля из готового ответа, если нельзя. Возвращает ту же карту. */
    public static Map<String, Object> strip(Map<String, Object> m, boolean allowed) {
        if (!allowed) m.keySet().removeAll(KEYS);
        return m;
    }
}
