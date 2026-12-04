package com.pwp.core.api;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.core.cases.CaseService;
import com.pwp.core.db.CaseRepository;
import com.pwp.core.model.*;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Кейсы за заработанные Coins (docs/SKINS_CASES_PLAN.md). Шансы открыты: {@code GET} отдаёт проценты по той же формуле,
 * по которой {@link CaseService} выбирает выпадение ({@code CaseOdds}, pwp-logic). За деньги кейсов нет и не будет.
 *
 * <ul>
 *   <li>{@code GET  /api/v1/cases}, {@code /api/v1/public/cases} — включённые кейсы, предметы, проценты
 *   <li>{@code GET  /api/v1/cases/{caseId}} — один кейс
 *   <li>{@code POST /api/v1/cases/open} {uuid, caseId, requestId} — только игровой сервер (SERVER_ONLY)
 *   <li>{@code POST /api/v1/cosmetics/salvage} {uuid, itemUuid} — распылить экземпляр (SERVER_ONLY)
 *   <li>{@code POST /api/v1/cases/save} — старое сохранение кейса (SERVER_ONLY; админ-форма — позже)
 * </ul>
 */
public class CaseController {
    private static final Logger LOG = LoggerFactory.getLogger(CaseController.class);
    private static final int MAX_BODY = 4 * 1024;

    public CaseController(Javalin app) {
        app.get("/api/v1/cases", ctx -> ctx.json(ApiResponse.ok(enabledViews())));
        app.get("/api/v1/public/cases", ctx -> ctx.json(ApiResponse.ok(enabledViews())));

        app.get("/api/v1/cases/{caseId}", ctx -> {
            CaseDefinition cd = CaseRepository.findById(ctx.pathParam("caseId"));
            if (cd == null) {
                ctx.json(ApiResponse.error("pwp_cosmetics.case.error.not_found"));
                return;
            }
            ctx.json(ApiResponse.ok(CaseService.view(cd)));
        });

        app.post("/api/v1/cases/save", ctx -> {
            CaseDefinition cd = ctx.bodyAsClass(CaseDefinition.class);
            CaseRepository.saveCase(cd);
            ctx.json(ApiResponse.ok("saved"));
        });

        app.post("/api/v1/cases/open", ctx -> {
            JsonObject b = body(ctx.body());
            String uuid = str(b, "uuid"), caseId = str(b, "caseId"), requestId = str(b, "requestId");
            String bad = CaseService.badInput(uuid, caseId, requestId);
            if (bad != null) throw new BadRequestResponse(bad);
            try {
                CaseService.Opened r = CaseService.open(uuid, caseId, requestId);
                if (!r.repeat()) LOG.info("Кейс {}: {} → {} ({}, #{})", caseId, uuid, r.skinId(), r.grade(), r.serial());
                ctx.json(ApiResponse.ok(r));
            } catch (CaseService.Refusal no) {
                ctx.json(ApiResponse.error(no.key));
            }
        });

        // админ-форма кейсов (verifyAdmin на /api/v1/admin/*; сохранение — только игровой сервер после AdminAction)
        app.get("/api/v1/admin/cases", ctx -> {
            Map<String, Object> o = new java.util.LinkedHashMap<>();
            List<Map<String, Object>> all = new ArrayList<>();
            for (CaseDefinition cd : CaseRepository.getAll()) all.add(CaseService.view(cd));
            o.put("cases", all);
            o.put("catalog", CaseService.candidates());
            ctx.json(ApiResponse.ok(o));
        });

        app.post("/api/v1/admin/cases/save", ctx -> {
            JsonObject b = body(ctx.body(), 32 * 1024);
            List<CaseService.AdminItem> items = new ArrayList<>();
            if (b.has("items") && b.get("items").isJsonArray()) {
                for (var e : b.getAsJsonArray("items")) {
                    if (!e.isJsonObject()) throw new BadRequestResponse("bad item");
                    JsonObject it = e.getAsJsonObject();
                    int w = it.has("weight") && it.get("weight").isJsonPrimitive() ? it.get("weight").getAsInt() : 0;
                    items.add(new CaseService.AdminItem(str(it, "skinId"), str(it, "grade"), w));
                }
            }
            int price = b.has("price") && b.get("price").isJsonPrimitive() ? b.get("price").getAsInt() : 0;
            boolean enabled = b.has("enabled") && b.get("enabled").getAsBoolean();
            try {
                CaseService.adminSave(str(b, "caseId"), str(b, "name"), str(b, "description"), price, enabled, items);
                LOG.info("Кейс {} сохранён: цена {}, предметов {}, включён {}", str(b, "caseId"), price, items.size(), enabled);
                ctx.json(ApiResponse.ok(Map.of("caseId", str(b, "caseId"))));
            } catch (CaseService.Refusal no) {
                ctx.json(ApiResponse.error(no.key));
            }
        });

        app.post("/api/v1/cosmetics/salvage", ctx -> {
            JsonObject b = body(ctx.body());
            try {
                ctx.json(ApiResponse.ok(CaseService.salvage(str(b, "uuid"), str(b, "itemUuid"))));
            } catch (CaseService.Refusal no) {
                ctx.json(ApiResponse.error(no.key));
            }
        });
    }

    private static List<Map<String, Object>> enabledViews() throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        for (CaseDefinition cd : CaseRepository.getAllEnabled()) out.add(CaseService.view(cd));
        return out;
    }

    private static JsonObject body(String raw) {
        return body(raw, MAX_BODY);
    }

    private static JsonObject body(String raw, int max) {
        if (raw == null || raw.length() > max) throw new BadRequestResponse("bad body");
        try {
            return JsonParser.parseString(raw).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new BadRequestResponse("bad json");
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }
}
