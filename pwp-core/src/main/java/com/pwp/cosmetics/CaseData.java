package com.pwp.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.ServerRole;
import com.pwp.api.core.CoreApi;
import com.pwp.api.cosmetics.CaseGrade;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.RequestGuard;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Кейсы за заработанные Coins (docs/SKINS_CASES_PLAN.md). Тип данных {@code cases}: кейсы, предметы и проценты (та же
 * формула {@code CaseOdds}, по которой core выбирает выпадение) + баланс. Действия — только намерение игрока:
 * {@link Open} «открыть кейс X», {@link Salvage} «распылить мой экземпляр Y». uuid подставляет сервер, номер запроса —
 * новый UUID на нажатие (повтор HTTP не даёт второго дропа), выпадение и списание — одной транзакцией в core.
 *
 * <p>Что выпало, уходит игроку типом {@link #OPENED} (лента на экране кейса). Редкий дроп ({@link CaseGrade#announced()})
 * слышат другие: в лобби — все на сервере, в матче — {@link #matchAnnouncer} (pwp-game ставит «только своей команде»).
 */
public final class CaseData {
    private static final Logger LOG = LoggerFactory.getLogger(CaseData.class);
    public static final String TYPE = "cases";
    public static final String OPENED = "caseOpened";
    public static final String ACTION_OPEN = "case.open";
    public static final String ACTION_SALVAGE = "item.salvage";
    private static final RequestGuard GUARD = new RequestGuard(1500);

    /** Строка о редком дропе в матче: pwp-game ставит своё (своей команде через tellTeam); по умолчанию — только себе. */
    public static volatile BiConsumer<ServerPlayer, Component> matchAnnouncer = (p, msg) -> p.sendSystemMessage(msg);

    private CaseData() {}

    public static void registerData() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                CompletableFuture<JsonObject> cases = CoreApi.getCases();
                CompletableFuture<JsonObject> balance = CoreApi.getBalance(p.getStringUUID());
                return CompletableFuture.allOf(cases, balance).handle((v, e) -> {
                    JsonObject combined = new JsonObject();
                    combined.add("cases", cases.getNow(null));
                    combined.add("balance", balance.getNow(null));
                    return combined;
                });
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return build(r).toString();
            }
        });
    }

    /** {@code {ok, coins, cases: [{caseId, name, description, price, items: [{skinId, name, grade, modelPath, chance}]}]}}. */
    static JsonObject build(JsonObject r) {
        JsonObject out = new JsonObject();
        JsonObject cases =
                r == null || !r.has("cases") || !r.get("cases").isJsonObject() ? null : r.getAsJsonObject("cases");
        JsonArray arr = cases != null && CoreApi.isSuccess(cases) ? CoreApi.dataArray(cases) : null;
        out.addProperty("ok", arr != null);
        long coins = -1;
        JsonObject bal = r == null || !r.has("balance") || !r.get("balance").isJsonObject()
                ? null
                : r.getAsJsonObject("balance");
        JsonObject bd = bal == null ? null : CoreApi.dataObject(bal);
        if (bd != null && bd.has("coins")) coins = num(bd, "coins", -1);
        else if (bd != null && bd.has("balance")) coins = num(bd, "balance", -1);
        out.addProperty("coins", coins);
        JsonArray list = new JsonArray();
        if (arr != null) {
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject c = e.getAsJsonObject();
                // битый кейс не показываем (и «valid» не булево — тоже битый)
                if (c.has("valid")
                        && !(c.get("valid").isJsonPrimitive() && c.get("valid").getAsBoolean())) continue;
                list.add(c);
            }
        }
        out.add("cases", list);
        return out;
    }

    /** «Открыть кейс»: от клиента только id кейса. */
    public record Open(String caseId) implements Net.C2S {
        public static void encode(Open m, FriendlyByteBuf b) {
            b.writeUtf(m.caseId, 64);
        }

        public static Open decode(FriendlyByteBuf b) {
            return new Open(b.readUtf(64));
        }

        @Override
        public String validate() {
            return Validate.id("caseId", caseId, 64);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String uuid = sender.getStringUUID();
            String requestId = UUID.randomUUID().toString();
            boolean started = ServerThread.guardedForPlayer(
                    GUARD,
                    ACTION_OPEN,
                    sender,
                    // core идемпотентен по requestId: при обрыве повторяем ТЕМ ЖЕ id (ответ потерян после оплаты —
                    // повтор вернёт уже выпавшее, а не откроет и не спишет второй раз)
                    () -> java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> new CoreApi.Retry(12_000).await(() -> CoreApi.openCase(uuid, caseId, requestId))),
                    (online, resp) -> {
                        JsonObject data = CoreApi.isSuccess(resp) ? CoreApi.dataObject(resp) : null;
                        if (data == null) {
                            AdminAction.reply(
                                    online, ACTION_OPEN, false, error(resp, "pwp_cosmetics.case.error.unknown"));
                            return;
                        }
                        DataRequests.send(online, OPENED, data.toString());
                        AdminAction.reply(online, ACTION_OPEN, true, "");
                        // выпавшее сразу можно надеть; витрина и кейсы — с новым балансом
                        CosmeticService.loadForPlayer(online);
                        DataRequests.refresh(online, TYPE);
                        DataRequests.refresh(online, ArsenalData.TYPE);
                        announce(online, data);
                    });
            if (!started) AdminAction.reply(sender, ACTION_OPEN, false, AdminAction.ERR_BUSY);
        }
    }

    /** «Распылить»: от клиента только id своего экземпляра; цена — ступень в core. */
    public record Salvage(String itemUuid) implements Net.C2S {
        public static void encode(Salvage m, FriendlyByteBuf b) {
            b.writeUtf(m.itemUuid, 36);
        }

        public static Salvage decode(FriendlyByteBuf b) {
            return new Salvage(b.readUtf(36));
        }

        @Override
        public String validate() {
            return Validate.id("itemUuid", itemUuid, 36);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String uuid = sender.getStringUUID();
            boolean started = ServerThread.guardedForPlayer(
                    GUARD, ACTION_SALVAGE, sender, () -> CoreApi.salvageItem(uuid, itemUuid), (online, resp) -> {
                        boolean ok = CoreApi.isSuccess(resp);
                        AdminAction.reply(
                                online,
                                ACTION_SALVAGE,
                                ok,
                                ok ? "" : error(resp, "pwp_cosmetics.salvage.error.unknown"));
                        if (ok) {
                            CosmeticService.loadForPlayer(online); // распылённый нож снимается с руки
                            DataRequests.refresh(online, ArsenalData.TYPE);
                            DataRequests.refresh(online, TYPE);
                        }
                    });
            if (!started) AdminAction.reply(sender, ACTION_SALVAGE, false, AdminAction.ERR_BUSY);
        }
    }

    /** Число поля (число или строка с числом); иначе (объект, null, мусор) — {@code def}. */
    private static long num(JsonObject o, String k, long def) {
        JsonElement e = o.get(k);
        if (e == null || !e.isJsonPrimitive()) return def;
        try {
            return e.getAsLong();
        } catch (NumberFormatException ex) {
            return def; // заведомо битый ответ core: поле как отсутствующее
        }
    }

    /** Ключ lang ошибки core ({@code pwp_cosmetics.*}) или запасной; core не ответил — «нет связи». */
    static String error(JsonObject resp, String fallback) {
        if (resp == null) return AdminAction.ERR_CORE_DOWN;
        if (resp.has("error") && resp.get("error").isJsonPrimitive()) {
            String e = resp.get("error").getAsString();
            return e.startsWith("pwp_cosmetics.") ? e : fallback;
        }
        return fallback;
    }

    /** Строка о редком дропе (ник, предмет цветом ступени, номер). */
    static void announce(ServerPlayer opener, JsonObject data) {
        CaseGrade grade = CaseGrade.of(DataRequests.str(data, "grade", ""));
        if (grade == null || !grade.announced()) return;
        String skinId = DataRequests.str(data, "skinId", "");
        Component item = Component.translatableWithFallback(
                        "pwp.melee." + skinId, DataRequests.str(data, "name", skinId))
                .withStyle(s -> s.withColor(grade.color & 0xFFFFFF).withBold(grade.star()));
        int serial = (int) num(data, "serial", 0);
        Component msg = Component.translatable(
                "pwp_cosmetics.case.announce", opener.getDisplayName(), item, serial > 0 ? "#" + serial : "");
        if (ServerRole.isMatchServer()) {
            matchAnnouncer.accept(opener, msg);
            return;
        }
        // лобби: кик/выход во время рассылки не страшен — шлём по копии списка
        List<ServerPlayer> all = new ArrayList<>(opener.server.getPlayerList().getPlayers());
        for (ServerPlayer p : all) p.sendSystemMessage(msg);
        LOG.info("Редкий дроп: {} → {} ({})", opener.getGameProfile().getName(), skinId, grade);
    }
}
