package com.pwp.coreclient.network.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.core.CoreApi;
import com.pwp.api.cosmetics.CaseAdminRules;
import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.cosmetics.CaseOdds;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Админ-форма кейсов («Меню PWP» → Админ → «Кейсы»): тип данных {@code adminCases} (все кейсы + каталог-кандидаты,
 * только ADMIN+) и {@link Save}. Проверка — {@link CaseAdminRules} (сервер сам, до HTTP), права и аудит —
 * {@link AdminAction#run}, запись — {@code /api/v1/admin/cases/save} одной транзакцией в core.
 */
public final class CaseAdmin {
    public static final String TYPE = "adminCases";
    public static final String SAVE = "cases.save";
    static final int MAX_JSON = 16_000;

    private CaseAdmin() {}

    public static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.CATALOG_EDIT)) return CompletableFuture.completedFuture(null);
                return CoreApi.adminCases();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject data = CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
                JsonObject out = data == null ? new JsonObject() : data.deepCopy();
                out.addProperty("ok", data != null);
                return out.toString();
            }
        });
    }

    /** Сохранить кейс: JSON формы (id, название, цена, включён, предметы со ступенью и весом). */
    public record Save(String json) implements Net.C2S {
        public static void encode(Save m, FriendlyByteBuf b) {
            b.writeUtf(m.json, MAX_JSON);
        }

        public static Save decode(FriendlyByteBuf b) {
            return new Save(b.readUtf(MAX_JSON));
        }

        @Override
        public String validate() {
            return Validate.text("json", json, MAX_JSON);
        }

        @Override
        public void handle(ServerPlayer sender) {
            JsonObject in;
            try {
                in = JsonParser.parseString(json).getAsJsonObject();
            } catch (RuntimeException e) {
                AdminAction.run(
                        sender,
                        SAVE,
                        "bad json",
                        StaffPerm.CATALOG_EDIT,
                        () -> CompletableFuture.completedFuture(error("pwp_cosmetics.case.error.item")));
                return;
            }
            String caseId = str(in, "caseId");
            String name = str(in, "name");
            int price = num(in, "price");
            JsonArray items = new JsonArray();
            List<CaseOdds.Entry> entries = new ArrayList<>();
            if (in.has("items") && in.get("items").isJsonArray()) {
                for (JsonElement e : in.getAsJsonArray("items")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject it = e.getAsJsonObject();
                    String skinId = str(it, "skinId");
                    CaseGrade g = CaseGrade.of(str(it, "grade"));
                    int w = num(it, "weight");
                    entries.add(new CaseOdds.Entry(skinId, g, w));
                    JsonObject o = new JsonObject();
                    o.addProperty("skinId", skinId);
                    o.addProperty("grade", g == null ? "" : g.name());
                    o.addProperty("weight", w);
                    items.add(o);
                }
            }
            String details = caseId + " price=" + price + " items=" + entries.size();
            String bad = CaseAdminRules.validate(caseId, name, price, entries);
            if (bad != null) {
                AdminAction.run(
                        sender,
                        SAVE,
                        details,
                        StaffPerm.CATALOG_EDIT,
                        () -> CompletableFuture.completedFuture(error(bad)));
                return;
            }
            JsonObject body = new JsonObject();
            body.addProperty("caseId", caseId);
            body.addProperty("name", name.strip());
            String desc = str(in, "description");
            body.addProperty(
                    "description",
                    desc.length() > CaseAdminRules.MAX_DESCRIPTION
                            ? desc.substring(0, CaseAdminRules.MAX_DESCRIPTION)
                            : desc);
            body.addProperty("price", price);
            body.addProperty("enabled", in.has("enabled") && in.get("enabled").getAsBoolean());
            body.add("items", items);
            AdminAction.run(sender, SAVE, details, StaffPerm.CATALOG_EDIT, () -> CoreApi.adminSaveCase(body)
                    .whenComplete((r, e) -> {
                        // новые ступени предметов — в каталог сервера; формы и кейсы перечитают с новыми процентами
                        com.pwp.cosmetics.SkinCatalog.invalidate();
                        sender.server.execute(() -> {
                            if (!sender.hasDisconnected()) DataRequests.refresh(sender, TYPE);
                        });
                    }));
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int num(JsonObject o, String k) {
        try {
            return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static JsonObject error(String key) {
        JsonObject o = new JsonObject();
        o.addProperty("success", false);
        o.addProperty("error", key);
        return o;
    }
}
