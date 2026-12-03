package com.pwp.core.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Таблицы косметики, которые core создаёт сам ({@link DatabaseManager#cosmeticTables()}), совпадают с
 * {@code sql/schema.sql} по колонкам и типам; номер платежа уникален в обоих.
 */
class CosmeticSchemaTest {
    private static final Set<String> KEYWORDS = Set.of("PRIMARY", "FOREIGN", "UNIQUE", "INDEX", "KEY");
    private static final Pattern NAME = Pattern.compile("CREATE TABLE (?:IF NOT EXISTS )?(\\w+) \\(", Pattern.CASE_INSENSITIVE);

    @Test
    void columnsMatchSchemaSql() throws IOException {
        String schema = Files.readString(Path.of("sql", "schema.sql"), StandardCharsets.UTF_8)
                .replaceAll("--[^\\n]*", "");
        Map<String, Map<String, String>> fromSql = tables(schema.replaceAll("\\s+", " "));
        Map<String, Map<String, String>> fromCode = tables(String.join(" ", DatabaseManager.cosmeticTables()));
        for (String t : List.of(
                "player_cosmetics", "player_equipment", "shop_items", "operation_logs", "donation_transactions",
                "player_mastery", "case_openings", "skin_serials")) {
            assertTrue(fromCode.containsKey(t), "core не создаёт " + t);
            assertTrue(fromSql.containsKey(t), "schema.sql без " + t);
            assertEquals(fromSql.get(t), fromCode.get(t), t);
        }
    }

    @Test
    void paymentIdUnique() throws IOException {
        String schema = Files.readString(Path.of("sql", "schema.sql"), StandardCharsets.UTF_8);
        assertTrue(schema.contains("payment_id VARCHAR(128) UNIQUE"));
        String ddl = String.join(" ", DatabaseManager.cosmeticTables());
        assertTrue(ddl.contains("UNIQUE KEY uq_donation_payment (payment_id)"));
    }

    @Test
    void createIsIdempotent() {
        for (String sql : DatabaseManager.cosmeticTables()) assertTrue(sql.startsWith("CREATE TABLE IF NOT EXISTS "), sql);
    }

    /** таблица → (колонка → тип в верхнем регистре). */
    private static Map<String, Map<String, String>> tables(String sql) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        Matcher m = NAME.matcher(sql);
        while (m.find()) {
            int start = m.end();
            int depth = 1, i = start;
            while (i < sql.length() && depth > 0) {
                char c = sql.charAt(i++);
                if (c == '(') depth++;
                else if (c == ')') depth--;
            }
            Map<String, String> cols = new LinkedHashMap<>();
            for (String part : splitTop(sql.substring(start, i - 1))) {
                String[] tok = part.trim().split(" ");
                if (tok.length < 2 || KEYWORDS.contains(tok[0].toUpperCase(Locale.ROOT))) continue;
                cols.put(tok[0], tok[1].toUpperCase(Locale.ROOT));
            }
            out.put(m.group(1), cols);
        }
        return out;
    }

    private static List<String> splitTop(String body) {
        List<String> parts = new ArrayList<>();
        int depth = 0, from = 0;
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (c == ',' && depth == 0) {
                parts.add(body.substring(from, i));
                from = i + 1;
            }
        }
        parts.add(body.substring(from));
        return parts;
    }
}
