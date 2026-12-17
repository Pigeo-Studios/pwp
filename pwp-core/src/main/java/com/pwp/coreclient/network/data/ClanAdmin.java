package com.pwp.coreclient.network.data;

import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.social.ClanAdminRules;
import com.pwp.api.social.ClanRules;
import com.pwp.api.staff.TargetRank;
import com.pwp.coreserver.social.ClanService;
import java.util.concurrent.CompletableFuture;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Модерация кланов в игре («Меню PWP» → Админ → «Кланы», {@code docs/CLAN_ROLES_PLAN.md} §3): типы данных
 * {@link #SEARCH} (поиск по тегу/имени) и {@link #CARD} (карточка клана: состав, журнал, тексты, заморозка) —
 * по праву {@link StaffPerm#CLANS_MODERATE}, и {@link Act} — одно действие {@link ClanAdminRules.Op}: право {@link
 * StaffPerm#CLANS_MODERATE}, для действий старше модератора ещё и уровень {@link ClanAdminRules#required}; над бойцом
 * (исключение, мут, роль) — только младшим исполнителя ({@link TargetRank}). Аудит — {@link AdminAction#run}; core
 * проверяет уровень и причину ещё раз.
 */
public final class ClanAdmin {
    public static final String SEARCH = "adminClanSearch";
    public static final String CARD = "adminClanCard";
    /** Имя действия в аудите и {@code actionResult}: {@code clan.admin.<op>}. */
    public static final String ACTION_PREFIX = "clan.admin.";

    private ClanAdmin() {}

    public static void registerData() {
        DataRequests.register(SEARCH, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.CLANS_MODERATE)) return CompletableFuture.completedFuture(null);
                String s = DataRequests.str(q, "q", "");
                return CoreApi.adminClanSearch(s.length() > 24 ? s.substring(0, 24) : s);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return r != null && CoreApi.isSuccess(r) ? r.toString() : "{\"data\":[],\"error\":true}";
            }
        });
        DataRequests.register(CARD, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                if (!PwpPermissions.has(p, StaffPerm.CLANS_MODERATE)) return CompletableFuture.completedFuture(null);
                long id = q != null && q.has("id") && q.get("id").isJsonPrimitive()
                        ? q.get("id").getAsLong()
                        : 0;
                return id <= 0 ? CompletableFuture.completedFuture(null) : CoreApi.adminClanCard(id);
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                JsonObject d = r != null && CoreApi.isSuccess(r) ? CoreApi.dataObject(r) : null;
                return d != null ? d.toString() : "{\"error\":true}";
            }
        });
    }

    /** Действия над бойцом клана, где он — наказываемый: цель должна быть младше исполнителя. */
    static boolean punishesMember(ClanAdminRules.Op op) {
        return op == ClanAdminRules.Op.KICK || op == ClanAdminRules.Op.MUTE || op == ClanAdminRules.Op.SET_ROLE;
    }

    /**
     * Уровень правил кланов для исполнителя: право {@link StaffPerm#CLANS_MODERATE} — не ниже модератора (владелец мог
     * опустить право ниже роли), старше — по роли; без права — null.
     */
    static ClanAdminRules.Level levelFor(ServerPlayer p) {
        if (!PwpPermissions.has(p, StaffPerm.CLANS_MODERATE)) return null;
        ClanAdminRules.Level l = levelOf(PwpPermissions.level(p));
        return l == null ? ClanAdminRules.Level.MODERATOR : l;
    }

    /** {@code AccessLevel} модератора → уровень правил кланов (null — не модератор). */
    public static ClanAdminRules.Level levelOf(AccessLevel l) {
        return switch (l) {
            case OWNER -> ClanAdminRules.Level.OWNER;
            case ADMIN -> ClanAdminRules.Level.ADMIN;
            case MODERATOR -> ClanAdminRules.Level.MODERATOR;
            default -> null;
        };
    }

    /** Нужный {@code AccessLevel} для действия. */
    public static AccessLevel required(ClanAdminRules.Op op) {
        return switch (ClanAdminRules.required(op)) {
            case OWNER -> AccessLevel.OWNER;
            case ADMIN -> AccessLevel.ADMIN;
            case MODERATOR -> AccessLevel.MODERATOR;
        };
    }

    /**
     * Действие модерации над кланом {@code id}: {@code op} — {@link ClanAdminRules.Op#id()}, {@code target} — uuid бойца
     * (пусто — над кланом), {@code role} — новая роль, {@code minutes} — мут (0 — снять), {@code tag}/{@code name} —
     * новое имя или ник нового главы при восстановлении, {@code on} — заморозить / принять переименование.
     */
    public record Act(
            long id,
            String op,
            String target,
            String role,
            int minutes,
            String tag,
            String name,
            boolean on,
            String reason)
            implements Net.C2S {
        public static void encode(Act m, FriendlyByteBuf b) {
            b.writeVarLong(m.id);
            b.writeUtf(m.op, 16);
            b.writeUtf(m.target, 36);
            b.writeUtf(m.role, 12);
            b.writeVarInt(m.minutes);
            b.writeUtf(m.tag, 16);
            b.writeUtf(m.name, 32);
            b.writeBoolean(m.on);
            b.writeUtf(m.reason, ClanAdminRules.REASON_MAX);
        }

        public static Act decode(FriendlyByteBuf b) {
            return new Act(
                    b.readVarLong(),
                    b.readUtf(16),
                    b.readUtf(36),
                    b.readUtf(12),
                    b.readVarInt(),
                    b.readUtf(16),
                    b.readUtf(32),
                    b.readBoolean(),
                    b.readUtf(ClanAdminRules.REASON_MAX));
        }

        @Override
        public String validate() {
            if (ClanAdminRules.Op.of(op) == null) return "op: неизвестное действие";
            if (!role.isEmpty() && ClanRules.Role.of(role) == null) return "role: неизвестная роль";
            if (!target.isEmpty()) {
                try {
                    java.util.UUID.fromString(target);
                } catch (IllegalArgumentException e) {
                    return "target: не uuid";
                }
            }
            return Validate.first(
                    Validate.range("id", id, 1, Long.MAX_VALUE),
                    Validate.range("minutes", minutes, 0, 1440),
                    Validate.optionalText("tag", tag, 16),
                    Validate.optionalText("name", name, 32),
                    Validate.optionalText("reason", reason, ClanAdminRules.REASON_MAX));
        }

        @Override
        public void handle(ServerPlayer sender) {
            ClanAdminRules.Op o = ClanAdminRules.Op.of(op);
            String action = ACTION_PREFIX + o.id();
            String details = "#" + id + (target.isEmpty() ? "" : " " + target) + (role.isEmpty() ? "" : " " + role)
                    + (tag.isEmpty() ? "" : " " + tag) + " — " + reason;
            // сервер сводит своё право и уровень к уровню правил; core проверит его и причину ещё раз
            ClanAdminRules.Level level = levelFor(sender);
            JsonObject body = new JsonObject();
            body.addProperty("id", id);
            body.addProperty("op", o.id());
            body.addProperty("target", target);
            body.addProperty("role", role);
            body.addProperty("minutes", minutes);
            body.addProperty("tag", tag);
            body.addProperty("name", name);
            body.addProperty("on", on);
            body.addProperty("reason", reason);
            if (o == ClanAdminRules.Op.RESTORE) body.addProperty("leaderName", name);
            body.addProperty("by", sender.getGameProfile().getName());
            body.addProperty("level", level == null ? "" : level.name());
            // цель-боец не старше исполнителя (вне сети — роль из core, при сомнении отказ); затем запрос
            java.util.function.Supplier<CompletableFuture<JsonObject>> call = () -> (punishesMember(o)
                            ? TargetRank.check(sender.createCommandSourceStack(), target, null)
                            : CompletableFuture.<String>completedFuture(null))
                    .thenCompose(deny -> deny == null ? CoreApi.adminClanAction(body) : refused(deny))
                    .whenComplete((r, e) -> sender.server.execute(() -> {
                        if (CoreApi.isSuccess(r)) ClanService.afterModeration(sender.server, id, target);
                        ServerPlayer online = sender.server.getPlayerList().getPlayer(sender.getUUID());
                        if (online != null) {
                            JsonObject q = new JsonObject();
                            q.addProperty("id", id);
                            DataRequests.refresh(online, CARD, q);
                        }
                    }));
            // базовое право — CLANS_MODERATE; действие старше модератора — ещё и уровень по лестнице правил кланов
            if (ClanAdminRules.required(o) == ClanAdminRules.Level.MODERATOR
                    || !PwpPermissions.has(sender, StaffPerm.CLANS_MODERATE)) {
                AdminAction.run(sender, action, details, StaffPerm.CLANS_MODERATE, call);
            } else {
                AdminAction.run(sender, action, details, required(o), call);
            }
        }
    }

    /** Отказ сервера в виде ответа core: аудит и ответ игроку — как у отказа core (ключ lang в {@code error}). */
    private static CompletableFuture<JsonObject> refused(String key) {
        JsonObject r = new JsonObject();
        r.addProperty("success", false);
        r.addProperty("error", key);
        return CompletableFuture.completedFuture(r);
    }
}
