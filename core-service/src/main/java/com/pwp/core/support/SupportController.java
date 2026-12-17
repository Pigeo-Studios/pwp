package com.pwp.core.support;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.support.SupportRules;
import com.pwp.core.model.ApiResponse;
import com.pwp.core.staff.StaffAccess;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * «Поддержка PWP» ({@code docs/SUPPORT.md}).
 *
 * <ul>
 *   <li>{@code GET /api/v1/public/support} — цель месяца («€32 из €50»), сколько поддерживают, стена благодарности
 *       (ники только с согласия игрока, без uuid); сайт, лаунчер, лобби;
 *   <li>{@code GET /api/v1/admin/support} — цель и все, кто поддерживал (срок, стаж), право {@code grant.support};
 *   <li>{@code POST /api/v1/admin/support/goal} {month?, targetCents?, raisedCents?, addCents?, reward?} — цель
 *       месяца; закрылась сейчас — награда всем сыгравшим в месяце;
 *   <li>{@code POST /api/v1/admin/support/free} {tier, by?} — «Всем всё»: ступень эффектов лобби для каждого (0 —
 *       выключить); лобби узнаёт за ≤ 2 мин (ответ роли, {@code supportFree}).
 * </ul>
 *
 * Статус игроку выдаёт и забирает «Выдать» ({@code GrantController}, вид {@code support}, число — месяцы).
 */
public final class SupportController {

    public SupportController(Javalin app) {
        app.get("/api/v1/public/support", ctx -> {
            try {
                ctx.json(ApiResponse.ok(SupportService.publicView(System.currentTimeMillis())));
            } catch (Exception e) {
                ctx.status(500).json(ApiResponse.internal("public/support", e));
            }
        });

        app.get("/api/v1/admin/support", ctx -> {
            StaffAccess.require(ctx, StaffPerm.GRANT_SUPPORT);
            long now = System.currentTimeMillis();
            List<Map<String, Object>> list = new ArrayList<>();
            for (SupportRepository.Row r : SupportRepository.supporters(500)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("uuid", r.uuid());
                m.put("name", r.nickname());
                SupportRules.State st = r.state();
                m.put("until", st.untilMs());
                m.put("untils", new long[] {st.until1(), st.until2(), st.until3()});
                m.put("tier", st.tier(now));
                m.put("active", st.active(now));
                m.put("daysLeft", SupportRules.daysLeft(st.untilMs(), now));
                m.put("months", st.months());
                m.put("onWall", r.onWall());
                list.add(m);
            }
            Map<String, Object> out = new LinkedHashMap<>(SupportService.publicView(now));
            out.put("list", list);
            out.put("maxMonths", SupportRules.MAX_GRANT_MONTHS);
            out.put("tiers", SupportRules.TIERS);
            out.put("freeTier", SupportService.freeTier());
            ctx.json(ApiResponse.ok(out));
        });

        app.post("/api/v1/admin/support/free", ctx -> {
            StaffAccess.require(ctx, StaffPerm.GRANT_SUPPORT);
            JsonObject b = body(ctx);
            Long t = cents(b, "tier");
            int tier = t == null ? -1 : (int) Math.max(-1, Math.min(99, t));
            if (tier != 0 && !SupportRules.validTier(tier)) throw new BadRequestResponse("tier");
            String by = com.pwp.core.staff.StaffController.actorName(ctx, str(b, "by"));
            try {
                SupportService.setFreeTier(tier, by, System.currentTimeMillis());
            } catch (Exception e) {
                ctx.status(500).json(ApiResponse.internal("admin/support/free", e));
                return;
            }
            JsonObject d = new JsonObject();
            d.addProperty("kind", "support_free");
            d.addProperty("by", by == null ? "" : by);
            com.pwp.core.db.LogRepository.log("", "SUPPORT_FREE", tier, d.toString());
            ctx.json(ApiResponse.ok(Map.of("freeTier", tier)));
        });

        app.post("/api/v1/admin/support/goal", ctx -> {
            StaffAccess.require(ctx, StaffPerm.GRANT_SUPPORT);
            JsonObject b = body(ctx);
            long now = System.currentTimeMillis();
            String month = str(b, "month").isEmpty() ? SupportRules.monthKey(now) : str(b, "month");
            try {
                SupportService.GoalUpdate u = SupportService.updateGoal(
                        month,
                        cents(b, "targetCents"),
                        cents(b, "raisedCents"),
                        b.has("addCents") ? cents(b, "addCents") : 0,
                        b.has("reward") ? str(b, "reward") : null,
                        now);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("month", u.goal().month());
                m.put("targetCents", u.goal().targetCents());
                m.put("raisedCents", u.goal().raisedCents());
                m.put("reached", u.goal().reached());
                m.put("reward", u.goal().rewardOrDefault());
                m.put("rewarded", u.rewarded());
                ctx.json(ApiResponse.ok(m));
            } catch (IllegalArgumentException e) {
                ctx.json(ApiResponse.error("pwp_core.support.error." + e.getMessage()));
            }
        });
    }

    /** Число центов из тела (нет поля — null); дробь/мусор — 400. */
    private static Long cents(JsonObject b, String k) {
        if (!b.has(k) || b.get(k).isJsonNull()) return null;
        try {
            return b.get(k).getAsLong();
        } catch (RuntimeException e) {
            throw new BadRequestResponse(k);
        }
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
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }
}
