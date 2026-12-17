package com.pwp.core.staff;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CatalogNames;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.support.SupportRules;
import com.pwp.core.db.CosmeticProgressRepository;
import com.pwp.core.db.CurrencyRepository;
import com.pwp.core.db.DatabaseManager;
import com.pwp.core.db.LogRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.SkinRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.model.SkinDefinition;
import com.pwp.core.progress.CosmeticAwards;
import com.pwp.core.support.SupportService;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Выдача без кода (docs/STAFF_PLAN.md §6): одна форма «Выдать» в игре и на сайте.
 *
 * <ul>
 *   <li>{@code GET /api/v1/admin/grant/catalog} — что можно выдать: предметы каталога с именами на языках;
 *   <li>{@code POST /api/v1/admin/grant} {kind cosmetic|coins|xp|support, target (uuid|ник), item?, amount?, reason,
 *       by?} — повтор с тем же {@code Idempotency-Key} не начисляет второй раз ({@code Idempotency.PATHS});
 *   <li>{@code POST /api/v1/admin/revoke} {kind cosmetic|support, target, item?, amount?, reason} — предмет уходит мягко
 *       ({@code salvaged_at}, история цела, надетое снимается); повторная выдача возвращает тот же экземпляр;
 *   <li>{@code POST /api/v1/admin/grant/item} {skinId, slotType, rarity, names {name:{ru,en,uk}, desc:{…}},
 *       modelPath?, priceCoins?} — «Создать»: предмет каталога с именами без ключей lang, сразу в выдаче.
 * </ul>
 *
 * Право — по виду: предмет — {@code grant.cosmetic}, Coins/XP — {@code grant.currency}, «Поддержка PWP» (item —
 * ступень 1…3, amount — месяцы, {@code docs/SUPPORT.md}) — {@code grant.support}, создание — {@code catalog.edit} (маршруты — {@link StaffRoutes}). Причина обязательна; она
 * пишется в журнал игрока ({@code LogRepository}), действие сессии — в журнал персонала фильтром
 * {@link StaffController#install}, действие сервера PWP — его копией журнала.
 */
public final class GrantController {
    private static final Pattern UUID_RE = Pattern.compile("[0-9a-fA-F-]{32,36}");
    public static final int REASON_MAX = 200;
    public static final long AMOUNT_MAX = 1_000_000L;
    private static final Gson GSON = new Gson();

    public GrantController(Javalin app) {
        app.get("/api/v1/admin/grant/catalog", ctx -> {
            List<Map<String, Object>> items = new ArrayList<>();
            for (SkinDefinition d : SkinRepository.getAllEnabled()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", d.skinId);
                m.put("slot", d.slotType);
                m.put("rarity", d.rarity);
                m.put("name", d.name);
                if (d.namesJson != null && !d.namesJson.isBlank()) {
                    m.put("names", GSON.fromJson(CatalogNames.parse(d.namesJson), Map.class));
                }
                items.add(m);
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("items", items);
            o.put("supportMaxMonths", SupportRules.MAX_GRANT_MONTHS);
            o.put("supportTiers", SupportRules.TIERS);
            o.put("kinds", List.of("cosmetic", "coins", "xp", "support"));
            ctx.json(ApiResponse.ok(o));
        });

        app.post("/api/v1/admin/grant", ctx -> {
            JsonObject b = body(ctx);
            String kind = str(b, "kind");
            StaffAccess.require(ctx, permFor(kind));
            String reason = reason(b);
            String uuid = target(str(b, "target"));
            if (uuid == null) {
                ctx.json(ApiResponse.error("pwp_core.staff.error.player"));
                return;
            }
            String by = StaffController.actorName(ctx, str(b, "by"));
            switch (kind) {
                case "cosmetic" -> {
                    String item = str(b, "item");
                    if (!CosmeticRules.validSkinId(item) || CosmeticAwards.slotRarity(item) == null) {
                        ctx.json(ApiResponse.error("pwp_core.staff.error.item"));
                        return;
                    }
                    boolean restored = restore(uuid, item);
                    boolean[] g = new boolean[1];
                    if (!restored) {
                        String err = CosmeticAwards.grant(uuid, item, CosmeticRules.SOURCE_ADMIN, g);
                        if (err != null) {
                            ctx.json(ApiResponse.error("pwp_core.staff.error.item"));
                            return;
                        }
                    }
                    log(uuid, "STAFF_GRANT", 0, kind, item, reason, by);
                    ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "granted", restored || g[0] ? 1 : 0)));
                }
                case "coins", "xp" -> {
                    long amount = amount(b);
                    if (kind.equals("coins")) {
                        if (amount < 0 && CurrencyRepository.getBalance(uuid) + amount < 0) {
                            ctx.json(ApiResponse.error("pwp_core.staff.error.amount"));
                            return;
                        }
                        CurrencyRepository.add(uuid, amount);
                    } else {
                        if (amount < 0) throw new BadRequestResponse("xp: только начисление");
                        XpRepository.addXp(uuid, amount);
                    }
                    log(uuid, "STAFF_GRANT", amount, kind, "", reason, by);
                    ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "amount", amount)));
                }
                case "support" -> {
                    int months = months(b);
                    int tier = tier(str(b, "item"));
                    if (months == 0 || tier == 0) {
                        ctx.json(ApiResponse.error(months == 0 ? "pwp_core.staff.error.amount" : "pwp_core.staff.error.item"));
                        return;
                    }
                    SupportRules.State s = SupportService.grant(uuid, tier, months, System.currentTimeMillis());
                    log(uuid, "STAFF_GRANT", months, kind, "tier" + tier, reason, by);
                    ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "until", s.untilMs(), "months", s.months())));
                }
                default -> throw new BadRequestResponse("kind: cosmetic|coins|xp|support");
            }
        });

        app.post("/api/v1/admin/revoke", ctx -> {
            JsonObject b = body(ctx);
            String kind = str(b, "kind");
            StaffAccess.require(ctx, permFor(kind));
            String reason = reason(b);
            String uuid = target(str(b, "target"));
            if (uuid == null) {
                ctx.json(ApiResponse.error("pwp_core.staff.error.player"));
                return;
            }
            String by = StaffController.actorName(ctx, str(b, "by"));
            switch (kind) {
                case "cosmetic" -> {
                    String item = str(b, "item");
                    if (!CosmeticRules.validSkinId(item)) {
                        ctx.json(ApiResponse.error("pwp_core.staff.error.item"));
                        return;
                    }
                    int n = takeAway(uuid, item);
                    if (n == 0) {
                        ctx.json(ApiResponse.error("pwp_core.staff.error.not_owned"));
                        return;
                    }
                    log(uuid, "STAFF_REVOKE", 0, kind, item, reason, by);
                    ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "revoked", n)));
                }
                case "support" -> {
                    int months = months(b);
                    int tier = tier(str(b, "item"));
                    if (months == 0 || tier == 0) {
                        ctx.json(ApiResponse.error(months == 0 ? "pwp_core.staff.error.amount" : "pwp_core.staff.error.item"));
                        return;
                    }
                    SupportRules.State s = SupportService.revoke(uuid, tier, months, System.currentTimeMillis());
                    log(uuid, "STAFF_REVOKE", months, kind, "tier" + tier, reason, by);
                    ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "until", s.untilMs(), "months", s.months())));
                }
                default -> throw new BadRequestResponse("kind: cosmetic|support");
            }
        });

        app.post("/api/v1/admin/grant/item", ctx -> {
            JsonObject b = body(ctx);
            JsonObject names = b.has("names") && b.get("names").isJsonObject() ? b.getAsJsonObject("names") : null;
            String err = CatalogNames.validate(names);
            if (err != null) {
                ctx.json(ApiResponse.error("pwp_core.staff.error.names." + err));
                return;
            }
            String ru = CatalogNames.pick(names, CatalogNames.NAME, "ru");
            int price = b.has("priceCoins") && b.get("priceCoins").isJsonPrimitive() ? b.get("priceCoins").getAsInt() : 0;
            CosmeticRules.Item it = new CosmeticRules.Item(
                    str(b, "skinId"),
                    ru,
                    str(b, "slotType").toUpperCase(Locale.ROOT),
                    str(b, "rarity").toUpperCase(Locale.ROOT),
                    str(b, "weaponTag"),
                    str(b, "modelPath"),
                    price);
            String bad = CosmeticRules.validate(it);
            if (bad != null) {
                ctx.json(ApiResponse.error(bad));
                return;
            }
            CosmeticProgressRepository.saveItem(it, CatalogNames.pick(names, CatalogNames.DESC, "ru"));
            try (Connection c = DatabaseManager.getConnection();
                    PreparedStatement ps =
                            c.prepareStatement("UPDATE skin_definitions SET names_json = ? WHERE skin_id = ?")) {
                ps.setString(1, names.toString());
                ps.setString(2, it.skinId());
                ps.executeUpdate();
            }
            ctx.json(ApiResponse.ok(Map.of("skinId", it.skinId())));
        });
    }

    /** Право на вид выдачи (сервер PWP проверяет то же у себя — {@code CoreStaffActions.grantPerm}). */
    static StaffPerm permFor(String kind) {
        return switch (kind == null ? "" : kind) {
            case "coins", "xp" -> StaffPerm.GRANT_CURRENCY;
            case "support" -> StaffPerm.GRANT_SUPPORT;
            case "cosmetic" -> StaffPerm.GRANT_COSMETIC;
            default -> throw new BadRequestResponse("kind");
        };
    }

    /** Вернуть ранее отозванный экземпляр (иначе «один раз на игрока» не дал бы выдать снова). */
    static boolean restore(String uuid, String skinId) throws Exception {
        try (Connection c = DatabaseManager.getConnection();
                PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_cosmetics SET salvaged_at = NULL WHERE player_uuid = ? AND skin_id = ? "
                                + "AND salvaged_at IS NOT NULL AND NOT EXISTS (SELECT 1 FROM (SELECT item_uuid FROM "
                                + "player_cosmetics WHERE player_uuid = ? AND skin_id = ? AND salvaged_at IS NULL) x) "
                                + "ORDER BY obtained_at DESC LIMIT 1")) {
            ps.setString(1, uuid);
            ps.setString(2, skinId);
            ps.setString(3, uuid);
            ps.setString(4, skinId);
            return ps.executeUpdate() > 0;
        }
    }

    /** Отозвать: снять с экипировки и спрятать ({@code salvaged_at}); история и номер остаются. */
    static int takeAway(String uuid, String skinId) throws Exception {
        List<String> items = new ArrayList<>();
        try (Connection c = DatabaseManager.getConnection()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT item_uuid FROM player_cosmetics WHERE player_uuid = ? AND skin_id = ? AND salvaged_at IS NULL")) {
                ps.setString(1, uuid);
                ps.setString(2, skinId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) items.add(rs.getString(1));
                }
            }
            for (String item : items) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM player_equipment WHERE uuid = ? AND item_uuid = ?")) {
                    ps.setString(1, uuid);
                    ps.setString(2, item);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE player_cosmetics SET salvaged_at = NOW() WHERE item_uuid = ? AND salvaged_at IS NULL")) {
                    ps.setString(1, item);
                    ps.executeUpdate();
                }
            }
        }
        return items.size();
    }

    /** Ступень поддержки из {@code item} («1»…«3»); иное — 0 (ошибка ввода). */
    static int tier(String item) {
        try {
            int t = Integer.parseInt(item == null ? "" : item.trim());
            return SupportRules.validTier(t) ? t : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Месяцы поддержки из {@code amount}: 1…{@link SupportRules#MAX_GRANT_MONTHS}, иначе 0 (ошибка ввода). */
    static int months(JsonObject b) {
        long a;
        try {
            a = b.has("amount") && b.get("amount").isJsonPrimitive() ? b.get("amount").getAsLong() : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
        return SupportRules.validMonths((int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, a))) ? (int) a : 0;
    }

    private static void log(String uuid, String op, long amount, String kind, String item, String reason, String by) {
        JsonObject d = new JsonObject();
        d.addProperty("kind", kind);
        if (!item.isEmpty()) d.addProperty("item", item);
        d.addProperty("reason", reason);
        d.addProperty("by", by == null ? "" : by);
        LogRepository.log(uuid, op, amount, d.toString());
    }

    private static String reason(JsonObject b) {
        String r = str(b, "reason").trim();
        if (r.isEmpty()) throw new BadRequestResponse("reason required");
        for (int i = 0; i < r.length(); i++) {
            char ch = r.charAt(i);
            if (ch == '§' || Character.isISOControl(ch)) throw new BadRequestResponse("reason: bad characters");
        }
        return r.length() > REASON_MAX ? r.substring(0, REASON_MAX) : r;
    }

    private static long amount(JsonObject b) {
        long a;
        try {
            a = b.has("amount") && b.get("amount").isJsonPrimitive() ? b.get("amount").getAsLong() : 0;
        } catch (NumberFormatException e) {
            throw new BadRequestResponse("amount");
        }
        if (a == 0 || Math.abs(a) > AMOUNT_MAX) throw new BadRequestResponse("amount: 1.." + AMOUNT_MAX);
        return a;
    }

    /** Цель: uuid как есть, иначе ник/логин из базы. */
    static String target(String raw) throws Exception {
        String t = raw == null ? "" : raw.trim();
        if (t.isEmpty()) return null;
        if (UUID_RE.matcher(t).matches()) return PlayerRepository.findByUuid(t) == null ? null : t;
        Player p = PlayerRepository.findAny(t);
        return p == null ? null : p.uuid;
    }

    private static JsonObject body(Context ctx) {
        try {
            JsonElement e = JsonParser.parseString(ctx.body());
            if (!e.isJsonObject()) throw new BadRequestResponse("json object expected");
            return e.getAsJsonObject();
        } catch (RuntimeException e) {
            if (e instanceof BadRequestResponse r) throw r;
            throw new BadRequestResponse("bad json");
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
