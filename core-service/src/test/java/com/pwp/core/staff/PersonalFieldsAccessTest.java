package com.pwp.core.staff;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.api.security.AccessLevel;
import io.javalin.http.Context;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Личные данные игрока (IP, HWID, почта, Telegram, Discord) в ответах персоналу — только с правом player.private:
 * помощник и модератор их не видят ни в списке игроков, ни в карточке, админ и ключ API — видят.
 */
class PersonalFieldsAccessTest {
    /** Ключи, которых не должно быть у помощника в списке игроков и карточке. */
    private static final List<String> HIDDEN = List.of("last_ip", "hwid", "email", "telegram_id");

    /** Сессия персонала с ролью: роль ставит verifyAdmin атрибутом {@link StaffAccess#ROLE_ATTR}. */
    private static Context session(AccessLevel role) {
        return (Context) Proxy.newProxyInstance(Context.class.getClassLoader(), new Class<?>[] {Context.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("attribute") && args != null && args.length == 1
                            && StaffAccess.ROLE_ATTR.equals(args[0])) return role;
                    if (method.getName().equals("attribute") && args != null && args.length == 1) return null;
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    /** Строка списка /admin/players — тем же путём, что в AdminController. */
    private static Map<String, Object> listRow(Context ctx) {
        boolean priv = PersonalFields.allowed(ctx);
        Map<String, Object> m = new HashMap<>();
        m.put("uuid", "0f3c7e2a-1111-2222-3333-444455556666");
        m.put("nickname", "Tester");
        PersonalFields.put(m, "last_ip", "203.0.113.7", priv);
        PersonalFields.put(m, "hwid", "HW-1234", priv);
        return m;
    }

    /** Карточка find-user — тем же путём, что в AdminController. */
    private static Map<String, Object> card(Context ctx) {
        boolean priv = PersonalFields.allowed(ctx);
        Map<String, Object> m = new HashMap<>();
        m.put("uuid", "0f3c7e2a-1111-2222-3333-444455556666");
        PersonalFields.put(m, "email", "t***r@example.com", priv);
        PersonalFields.put(m, "telegram_id", 12345L, priv);
        PersonalFields.put(m, "last_ip", "203.0.113.7", priv);
        PersonalFields.put(m, "hwid", "HW-1234", priv);
        return m;
    }

    @Test
    void helperAndModeratorDoNotSeePersonalFields() {
        for (AccessLevel role : List.of(AccessLevel.HELPER, AccessLevel.MODERATOR)) {
            Context ctx = session(role);
            assertFalse(PersonalFields.allowed(ctx), role.name());
            Map<String, Object> row = listRow(ctx);
            Map<String, Object> card = card(ctx);
            for (String k : HIDDEN) {
                assertFalse(row.containsKey(k), role + " список: " + k);
                assertFalse(card.containsKey(k), role + " карточка: " + k);
            }
            // остальное на месте
            assertEquals("Tester", row.get("nickname"));
        }
    }

    @Test
    void adminAndKeySeePersonalFields() {
        for (AccessLevel role : List.of(AccessLevel.ADMIN, AccessLevel.OWNER)) {
            Context ctx = session(role);
            assertTrue(PersonalFields.allowed(ctx), role.name());
            Map<String, Object> row = listRow(ctx);
            Map<String, Object> card = card(ctx);
            assertTrue(row.containsKey("last_ip") && row.containsKey("hwid"), role + " список");
            for (String k : HIDDEN) assertTrue(card.containsKey(k), role + " карточка: " + k);
        }
        // без роли (не персонал) — ничего
        assertFalse(PersonalFields.allowed(session(null)));
        assertFalse(PersonalFields.allowed((AccessLevel) null));
    }

    @Test
    void stripRemovesAllPersonalKeys() {
        Map<String, Object> m = new HashMap<>();
        for (String k : PersonalFields.KEYS) m.put(k, "x");
        m.put("nickname", "Tester");
        PersonalFields.strip(m, false);
        assertEquals(Set.of("nickname"), m.keySet());
        Map<String, Object> all = new HashMap<>();
        for (String k : PersonalFields.KEYS) all.put(k, "x");
        assertEquals(PersonalFields.KEYS, PersonalFields.strip(all, true).keySet());
    }

    // ---------------------------------------------------------------- статическая проверка исходников

    /** Ключ личного поля кладётся «голым» put или в любое поле кладётся значение личной колонки. */
    private static final Pattern RAW_KEY =
            Pattern.compile("\\.put\\(\\s*\"(last_ip|ip|hwid|email|telegram_id|discord_id)\"");
    private static final Pattern RAW_VALUE = Pattern.compile(
            "\\.put\\(\\s*\"[^\"]+\"\\s*,\\s*rs\\.getString\\(\\s*\"(last_ip|ip|hwid|email|telegram_id|discord_id)\"\\s*\\)\\s*\\)");

    /**
     * Разрешённые места (файл + строка без отступа): HWID в маршрутах punish.hwid — им банят и снимают бан,
     * право по умолчанию только у ADMIN+ ({@code StaffRoutes}: hwid-bans, player-hwid); адрес игрового сервера
     * в сводке сети — не игрока.
     */
    private static final Set<String> ALLOWED = Set.of(
            "HWIDBanController.java: b.put(\"hwid\", rs.getString(\"hwid\"));",
            "HWIDBanController.java: h.put(\"hwid\", rs.getString(\"hwid\"));",
            "NetworkController.java: srv.put(\"ip\", h.ip != null ? h.ip : \"\");");

    @Test
    void adminControllersPutPersonalFieldsOnlyThroughCheck() throws IOException {
        Path root = Path.of("src/main/java/com/pwp/core");
        assertTrue(Files.isDirectory(root), "тест запускается из папки core-service");
        List<String> bad = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String src = Files.readString(f, StandardCharsets.UTF_8);
                if (!src.contains("\"/api/v1/admin/")) continue; // только контроллеры персонала
                scanned++;
                String[] lines = src.split("\n", -1);
                for (int i = 0; i < lines.length; i++) {
                    String line = lines[i].trim();
                    if (line.startsWith("//") || line.startsWith("*")) continue;
                    if (!RAW_KEY.matcher(line).find() && !RAW_VALUE.matcher(line).find()) continue;
                    String key = f.getFileName() + ": " + line;
                    if (!ALLOWED.contains(key)) bad.add(f.getFileName() + ":" + (i + 1) + " " + line);
                }
            }
        }
        assertTrue(scanned >= 3, "admin-контроллеры не найдены");
        assertTrue(bad.isEmpty(), "личное поле без PersonalFields.put (проверка player.private): " + bad);
    }

    @Test
    void knownPlacesUsePersonalFields() throws IOException {
        String admin = Files.readString(
                Path.of("src/main/java/com/pwp/core/api/AdminController.java"), StandardCharsets.UTF_8);
        // список игроков, карточка find-user, карточка игрока, сессии античита
        for (String needle : List.of(
                "PersonalFields.put(m, \"last_ip\", rs.getString(\"last_ip\"), priv)",
                "PersonalFields.put(m, \"hwid\", rs.getString(\"hwid\"), priv)",
                "PersonalFields.put(m, \"email\", maskEmail(pl.email), priv)",
                "PersonalFields.put(m, \"telegram_id\", pl.telegramId, priv)",
                "PersonalFields.put(m, \"last_ip\", pl.lastIp, priv)",
                "PersonalFields.put(m, \"hwid\", hwid, com.pwp.core.staff.PersonalFields.allowed(ctx))")) {
            assertTrue(admin.contains(needle), "нет: " + needle);
        }
        String hwid = Files.readString(
                Path.of("src/main/java/com/pwp/core/api/HWIDBanController.java"), StandardCharsets.UTF_8);
        assertTrue(hwid.contains("PersonalFields.put(h, \"ip\", rs.getString(\"ip\"), priv)"));
    }
}
