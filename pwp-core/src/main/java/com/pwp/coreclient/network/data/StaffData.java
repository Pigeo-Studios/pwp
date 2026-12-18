package com.pwp.coreclient.network.data;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.core.CoreApi;
import com.pwp.api.moderation.PunishTemplates;
import com.pwp.api.net.Net;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import com.pwp.api.staff.StaffActions;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Сеть панели F6 «Персонал» (docs/STAFF_PLAN.md §5, §8): типы данных {@link #ACTIONS} (роль, права, действия из
 * реестра, шаблоны), {@link #CARD} (карточка игрока: core-карточка + история наказаний + заметки + в сети ли),
 * {@link #SUMMARY} (итог смены), {@link #AUDIT} (журнал персонала), {@link #CATALOG} (каталог выдачи) и пакет
 * {@link Run} — одно действие реестра. Право проверяет сервер в каждом запросе; клиент получает только то, что роли
 * можно видеть.
 */
public final class StaffData {
    public static final String ACTIONS = "staffActions";
    public static final String CARD = "staffCard";
    public static final String SUMMARY = "staffSummary";
    public static final String AUDIT = "staffAudit";
    public static final String CATALOG = "staffGrantCatalog";
    /** Префикс действия в {@code actionResult}: {@code staff.<id>}. */
    public static final String ACTION_PREFIX = "staff.";

    public static final int ARGS_MAX = 2048;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

    /** Поля карточки core, которые видит только персонал с {@code PLAYER_PRIVATE} (как {@code PersonalFields} в core + логин). */
    private static final java.util.List<String> PRIVATE_CARD_KEYS =
            java.util.List.of("hwid", "last_ip", "ip", "email", "telegram_id", "discord_id", "login");

    private StaffData() {}

    private static CompletableFuture<JsonObject> done(JsonObject o) {
        return CompletableFuture.completedFuture(o);
    }

    private static String dataOrError(JsonObject r) {
        if (r == null) return "{\"error\":\"" + "pwp_core.admin.error.core_down" + "\"}";
        return r.toString();
    }

    public static void registerData() {
        DataRequests.register(ACTIONS, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                AccessLevel level = PwpPermissions.level(p);
                JsonObject o = new JsonObject();
                o.addProperty("role", level.name());
                JsonArray perms = new JsonArray();
                for (StaffPerm perm : StaffPermTable.current().granted(level)) perms.add(perm.id);
                o.add("perms", perms);
                o.add("actions", level.isStaff() ? StaffActions.spec(level) : new JsonArray());
                // таблица «право → с какой роли» — тому, кто может её менять
                if (StaffPermTable.current().allows(level, StaffPerm.STAFF_PERMS)) {
                    JsonObject table = new JsonObject();
                    for (StaffPerm perm : StaffPerm.values()) {
                        table.addProperty(
                                perm.id, StaffPermTable.current().minRole(perm).name());
                    }
                    o.add("table", table);
                }
                JsonArray tpls = new JsonArray();
                for (PunishTemplates.Template t : PunishTemplates.ALL) {
                    JsonObject to = new JsonObject();
                    to.addProperty("id", t.id());
                    JsonArray steps = new JsonArray();
                    for (PunishTemplates.Step s : t.ladder()) {
                        JsonObject so = new JsonObject();
                        so.addProperty("kind", s.kind().name());
                        so.addProperty("minutes", s.minutes());
                        steps.add(so);
                    }
                    to.add("ladder", steps);
                    tpls.add(to);
                }
                o.add("templates", tpls);
                return done(o);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return r.toString();
            }
        });

        DataRequests.register(CARD, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.PLAYER_CARD)) return done(null);
                String name = DataRequests.str(q, "name", "").trim();
                if (!NAME.matcher(name).matches()) return done(null);
                ServerPlayer online = p.server.getPlayerList().getPlayerByName(name);
                CompletableFuture<String> uuidF = online != null
                        ? CompletableFuture.completedFuture(online.getStringUUID())
                        : CoreApi.staffFindUser(name).thenApply(r -> {
                            JsonObject d = CoreApi.dataObject(r);
                            return d != null && d.has("uuid") ? d.get("uuid").getAsString() : null;
                        });
                boolean seeNotes = PwpPermissions.has(p, StaffPerm.PLAYER_CARD);
                // права и ник — здесь, на серверном потоке: колбэки ниже идут на потоке HTTP, игрока там не трогаем
                boolean canAc = PwpPermissions.has(p, StaffPerm.ANTICHEAT_VIEW);
                boolean canPriv = PwpPermissions.has(p, StaffPerm.PLAYER_PRIVATE);
                boolean here = online != null;
                String shownName = here ? online.getGameProfile().getName() : name;
                // «на этом сервере»: что персонал уже сделал с ним здесь (журнал в памяти) — тем, кому виден журнал
                JsonArray local = PwpPermissions.has(p, StaffPerm.STAFF_AUDIT) ? localAbout(shownName) : null;
                return uuidF.thenCompose(uuid -> {
                    if (uuid == null) {
                        JsonObject nf = new JsonObject();
                        nf.addProperty("error", "pwp_core.staff.error.player");
                        return done(nf);
                    }
                    CompletableFuture<JsonObject> card = CoreApi.staffPlayerCard(uuid);
                    CompletableFuture<JsonObject> pun = CoreApi.getPunishments(uuid);
                    CompletableFuture<JsonObject> notes =
                            seeNotes ? CoreApi.staffNotes(uuid) : CompletableFuture.completedFuture(null);
                    return CompletableFuture.allOf(card, pun, notes).thenApply(v -> {
                        JsonObject o = new JsonObject();
                        o.addProperty("uuid", uuid);
                        o.addProperty("name", shownName);
                        o.addProperty("here", here);
                        JsonObject c = CoreApi.dataObject(card.join());
                        // core отвечает серверу по ключу (всё); игроку-персоналу — только по его правам
                        if (c != null && !canAc) c.remove("linked_accounts");
                        if (c != null && !canPriv) {
                            // core отвечает серверу как владельцу — все личные поля и логин (половина учётных данных)
                            // вырезаются здесь списком, а не поштучно: помощник без player.private их не получает
                            for (String k : PRIVATE_CARD_KEYS) c.remove(k);
                        }
                        o.add("card", c == null ? new JsonObject() : c);
                        o.add("punishments", arrayOf(pun.join()));
                        o.add("notes", arrayOf(notes.join()));
                        if (local != null) o.add("local", local);
                        if (card.join() == null) o.addProperty("coreDown", true);
                        return o;
                    });
                });
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return r == null ? "{\"error\":\"pwp_core.staff.error.player\"}" : r.toString();
            }
        });

        DataRequests.register(SUMMARY, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.level(p).isStaff()) return done(null);
                return CoreApi.staffSummary(p.getStringUUID());
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return dataOrError(r);
            }
        });

        DataRequests.register(AUDIT, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.STAFF_AUDIT)) return done(null);
                String actor = DataRequests.str(q, "actor", "");
                String target = DataRequests.str(q, "target", "");
                return CoreApi.staffAuditList(clip(actor, 36), clip(target, 36), 100);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return dataOrError(r);
            }
        });

        DataRequests.register(CATALOG, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.GRANT_COSMETIC)) return done(null);
                return CoreApi.staffGrantCatalog();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return dataOrError(r);
            }
        });
    }

    /** Последних записей журнала сервера об игроке в карточке. */
    private static final int LOCAL_MAX = 6;

    /** Удачные действия персонала над {@code name} на этом сервере, новые первыми ({@code AuditTrail.about}). */
    private static JsonArray localAbout(String name) {
        JsonArray out = new JsonArray();
        for (com.pwp.api.admin.AuditTrail.Entry e :
                com.pwp.api.admin.AuditTrail.about(AdminAudit.recent(AdminAudit.KEEP), name, LOCAL_MAX)) {
            JsonObject o = new JsonObject();
            o.addProperty("at", e.epochMs());
            o.addProperty("actor", e.actor());
            o.addProperty("action", e.action());
            o.addProperty("details", e.details());
            out.add(o);
        }
        return out;
    }

    private static String clip(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }

    private static JsonArray arrayOf(JsonObject r) {
        if (r != null && r.has("data") && r.get("data").isJsonArray()) return r.getAsJsonArray("data");
        return new JsonArray();
    }

    /** Аргументы {@code {"поле":"значение"}} → карта; не объект, не строки, лишняя длина — null. */
    static Map<String, String> parseArgs(String json) {
        try {
            JsonElement e = JsonParser.parseString(json.isEmpty() ? "{}" : json);
            if (!e.isJsonObject()) return null;
            Map<String, String> out = new LinkedHashMap<>();
            for (var en : e.getAsJsonObject().entrySet()) {
                if (en.getKey().length() > 32 || !en.getValue().isJsonPrimitive()) return null;
                out.put(en.getKey(), en.getValue().getAsString());
            }
            return out.size() > 16 ? null : out;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Одно действие реестра: {@code id} и аргументы JSON-объектом строк. Право, поля и журнал — на сервере. */
    public record Run(String id, String args) implements Net.C2S {
        public static void encode(Run m, FriendlyByteBuf b) {
            b.writeUtf(m.id, 32);
            b.writeUtf(m.args, ARGS_MAX);
        }

        public static Run decode(FriendlyByteBuf b) {
            return new Run(b.readUtf(32), b.readUtf(ARGS_MAX));
        }

        @Override
        public String validate() {
            if (!id.matches("[a-z_]{2,32}")) return "id: не действие";
            return parseArgs(args) == null ? "args: не объект строк" : null;
        }

        @Override
        public void handle(ServerPlayer sender) {
            Map<String, String> map = parseArgs(args);
            String action = ACTION_PREFIX + id;
            StaffActions.execute(sender.createCommandSourceStack(), id, map, (error, details) -> {
                ServerPlayer online = sender.server.getPlayerList().getPlayer(sender.getUUID());
                if (online == null) return;
                AdminAction.reply(online, action, error == null, error, StaffActions.errorArgs(error, details));
                String target = map.get("target");
                if (target != null && !target.isEmpty()) {
                    JsonObject q = new JsonObject();
                    q.addProperty("name", target);
                    DataRequests.refresh(online, CARD, q);
                }
            });
        }
    }
}
