package com.pwp.core.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.core.db.CosmeticProgressRepository;
import com.pwp.core.db.CosmeticsRepository;
import com.pwp.core.db.CurrencyRepository;
import com.pwp.core.db.PlayerRepository;
import com.pwp.core.db.SkinRepository;
import com.pwp.core.db.XpRepository;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.model.Player;
import com.pwp.core.progress.CosmeticAwards;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Косметика этапа 8 беты (приём денег не подключён — только Coins, уровень, мастерство, бета, задания).
 *
 * <ul>
 *   <li>{@code GET  /api/v1/cosmetics/arsenal/{uuid}} — сетка Арсенала: предметы с «как получить», своё/надетое,
 *       Coins, уровень, счётчики мастерства (чтение, как профиль)
 *   <li>{@code POST /api/v1/admin/cosmetics/item} {skinId, name, description, slotType, weaponTag, rarity,
 *       modelPath, priceCoins} — завести/изменить предмет (каталог + цена в магазине; 0 — не продаётся)
 *   <li>{@code POST /api/v1/admin/cosmetics/grant} {skinId, target (uuid|ник), source ADMIN|BETA|EVENT}
 *   <li>{@code POST /api/v1/admin/cosmetics/grant-beta} {skinId} — всем, у кого есть «Основатель» (source BETA)
 * </ul>
 *
 * Права {@code /api/v1/admin/*} проверяет общий {@code verifyAdmin} (сессия admin/owner или API-ключ сервера) —
 * {@code CoreApplication}; игровой сервер шлёт запрос только после проверки ADMIN+ и записи в аудит
 * ({@code AdminAction.run}).
 */
public class CosmeticAdminController {
    private static final int MAX_BODY = 8 * 1024;

    public CosmeticAdminController(Javalin app) {
        app.get("/api/v1/cosmetics/arsenal/{uuid}", ctx -> {
            String uuid = ctx.pathParam("uuid");
            if (CosmeticRules.target(uuid) != CosmeticRules.TargetKind.UUID) throw new BadRequestResponse("bad uuid");
            ctx.json(ApiResponse.ok(arsenal(uuid)));
        });


        app.post("/api/v1/admin/cosmetics/item", ctx -> {
            JsonObject b = body(ctx.body());
            CosmeticRules.Item it = parseItem(b);
            String err = CosmeticRules.validate(it);
            if (err != null) {
                ctx.json(ApiResponse.error(err));
                return;
            }
            CosmeticProgressRepository.saveItem(it, clip(str(b, "description"), 500));
            ctx.json(ApiResponse.ok(Map.of("skinId", it.skinId(), "price", it.priceCoins())));
        });

        app.post("/api/v1/admin/cosmetics/grant", ctx -> {
            JsonObject b = body(ctx.body());
            String skinId = str(b, "skinId");
            String source = str(b, "source").toUpperCase(Locale.ROOT);
            if (source.isEmpty()) source = CosmeticRules.SOURCE_ADMIN;
            if (!CosmeticRules.ADMIN_SOURCES.contains(source)) throw new BadRequestResponse("bad source");
            String uuid = resolve(str(b, "target"));
            if (uuid == null) {
                ctx.json(ApiResponse.error("pwp_cosmetics.admin.error.target"));
                return;
            }
            boolean[] g = new boolean[1];
            String err = CosmeticAwards.grant(uuid, skinId, source, g);
            if (err != null) {
                ctx.json(ApiResponse.error("pwp_cosmetics.admin.error.skin"));
                return;
            }
            ctx.json(ApiResponse.ok(Map.of("uuid", uuid, "granted", g[0] ? 1 : 0)));
        });

        app.post("/api/v1/admin/cosmetics/grant-beta", ctx -> {
            JsonObject b = body(ctx.body());
            String skinId = str(b, "skinId");
            if (CosmeticAwards.slotRarity(skinId) == null || !CosmeticRules.validSkinId(skinId)) {
                ctx.json(ApiResponse.error("pwp_cosmetics.admin.error.skin"));
                return;
            }
            int granted = 0;
            List<String> beta = CosmeticProgressRepository.betaParticipants();
            for (String uuid : beta) {
                boolean[] g = new boolean[1];
                if (CosmeticAwards.grant(uuid, skinId, CosmeticRules.SOURCE_BETA, g) == null && g[0]) granted++;
            }
            ctx.json(ApiResponse.ok(Map.of("participants", beta.size(), "granted", granted)));
        });
    }

    /** Цель выдачи: uuid как есть (игрок заводится при выдаче), ник — из базы игроков. */
    static String resolve(String target) throws Exception {
        return switch (CosmeticRules.target(target)) {
            case UUID -> dashed(target.trim());
            case NICK -> {
                Player p = PlayerRepository.findByNickname(target.trim());
                yield p == null ? null : p.uuid;
            }
            case BAD -> null;
        };
    }

    /** uuid без дефисов → с дефисами (в БД — с дефисами). */
    static String dashed(String u) {
        String s = u.replace("-", "").toLowerCase(Locale.ROOT);
        return s.substring(0, 8) + "-" + s.substring(8, 12) + "-" + s.substring(12, 16) + "-" + s.substring(16, 20)
                + "-" + s.substring(20);
    }

    static CosmeticRules.Item parseItem(JsonObject b) {
        int price;
        try {
            price = b.has("priceCoins") && b.get("priceCoins").isJsonPrimitive() ? b.get("priceCoins").getAsInt() : 0;
        } catch (NumberFormatException e) {
            throw new BadRequestResponse("bad price");
        }
        return new CosmeticRules.Item(
                str(b, "skinId"),
                str(b, "name"),
                str(b, "slotType").toUpperCase(Locale.ROOT),
                str(b, "rarity").toUpperCase(Locale.ROOT),
                str(b, "weaponTag"),
                str(b, "modelPath"),
                price);
    }

    static JsonObject body(String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_BODY) throw new BadRequestResponse("bad body");
        try {
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new BadRequestResponse("bad json");
        }
    }

    static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }

    private static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    /** Сетка Арсенала игрока: предметы, Coins, уровень, мастерство, время ролей — общий вид для игры и кабинета. */
    static Map<String, Object> arsenal(String uuid) throws Exception {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("items", CosmeticAwards.arsenalFor(uuid));
        o.put("coins", CurrencyRepository.getBalance(uuid));
        XpRepository.XpData xp = XpRepository.get(uuid);
        o.put("level", xp == null ? 1 : xp.level);
        CosmeticRules.Mastery m = CosmeticProgressRepository.mastery(uuid);
        o.put("revives", m.revives());
        o.put("supplies", m.supplies());
        o.put("squadWins", m.squadWins());
        // ранги ролей (фича 9 AAS): роль → секунды; уровень считает клиент по RoleRank
        o.put("roleTime", com.pwp.core.db.RoleTimeRepository.byPlayer(uuid));
        return o;
    }
}
