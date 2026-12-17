package com.pwp.api.staff;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.TargetRankRules;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Цель наказания не старше исполнителя — для всех путей персонала (действия F6 и {@code /pwp staff}, {@code /pwpban},
 * {@code /pwpwarfare voicemute|warn|teamjoin}, модерация кланов). Себя — можно, консоль — всё. Цель в сети — по её
 * уровню; вне сети — op по профилю и роль из core (правила — {@link TargetRankRules}, отказ при сомнении).
 *
 * <p>Вызывать на серверном потоке; ответ ({@code null} — можно, иначе ключ lang отказа) — тоже на серверном потоке.
 */
public final class TargetRank {
    public static final String ERR_RANK = "pwp_core.admin.mod.error.rank";
    public static final String ERR_CORE = "pwp_core.admin.error.core_down";
    public static final String ERR_PLAYER = "pwp_core.staff.error.player";

    private TargetRank() {}

    private static CompletableFuture<String> done(String v) {
        return CompletableFuture.completedFuture(v);
    }

    /** Цель в сети: исполнитель старше (консоль, сам себя — да; цели нет — нет). */
    public static boolean outranks(CommandSourceStack source, ServerPlayer target) {
        ServerPlayer actor = source.getPlayer();
        if (actor == null) return true;
        if (target == null) return false;
        if (target.getUUID().equals(actor.getUUID())) return true;
        return PwpPermissions.level(source).outranks(PwpPermissions.level(target));
    }

    /**
     * uuid по нику без учёта регистра: в сети → кэш профилей сервера → core (поиск аккаунта). Не найден — null.
     * Вызов — на серверном потоке; ответ из core приходит на потоке HTTP.
     */
    public static CompletableFuture<String> uuidOf(MinecraftServer server, String name) {
        if (name == null || name.isEmpty()) return done(null);
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        if (p != null) return done(p.getStringUUID());
        var cache = server.getProfileCache();
        if (cache != null) {
            Optional<GameProfile> gp = cache.get(name);
            if (gp.isPresent() && gp.get().getId() != null)
                return done(gp.get().getId().toString());
        }
        if (!CoreApi.isConfigured()) return done(null);
        return CoreApi.staffFindUser(name).thenApply(r -> {
            JsonObject d = CoreApi.dataObject(r);
            return CoreApi.isSuccess(r)
                            && d != null
                            && d.has("uuid")
                            && d.get("uuid").isJsonPrimitive()
                    ? d.get("uuid").getAsString()
                    : null;
        });
    }

    /** Цель по нику: uuid (без учёта регистра) → {@link #check(CommandSourceStack, String, String)}. */
    public static CompletableFuture<String> checkName(CommandSourceStack source, String name) {
        if (source.getPlayer() == null) return done(null);
        if (PwpPermissions.level(source) == AccessLevel.OWNER) return done(null);
        MinecraftServer server = source.getServer();
        return uuidOf(server, name)
                .thenComposeAsync(uuid -> uuid == null ? done(ERR_PLAYER) : check(source, uuid, name), server);
    }

    /** Цель по uuid ({@code name} — для профиля op, может быть null). */
    public static CompletableFuture<String> check(CommandSourceStack source, String uuid, String name) {
        ServerPlayer actor = source.getPlayer();
        if (actor == null) return done(null);
        AccessLevel mine = PwpPermissions.level(source);
        if (mine == AccessLevel.OWNER) return done(null);
        UUID id;
        try {
            id = UUID.fromString(uuid);
        } catch (IllegalArgumentException | NullPointerException e) {
            return done(ERR_PLAYER);
        }
        if (id.equals(actor.getUUID())) return done(null);
        MinecraftServer server = source.getServer();
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return done(mine.outranks(PwpPermissions.level(online)) ? null : ERR_RANK);
        // список op хранит uuid — op офлайн-цели известен без core
        int op = Math.max(0, Math.min(4, server.getProfilePermissions(new GameProfile(id, name == null ? "" : name))));
        if (TargetRankRules.offline(mine, op, true, false, null) == TargetRankRules.Verdict.RANK) return done(ERR_RANK);
        if (!CoreApi.isConfigured()) return done(ERR_CORE);
        return CoreApi.staffPlayerCard(id.toString()).thenApplyAsync(card -> verdict(mine, op, card), server);
    }

    /** Ответ карточки core → отказ или null. 404 — записи в базе нет (роли нет); прочее без данных — core лёг. */
    static String verdict(AccessLevel mine, int op, JsonObject card) {
        boolean notFound = card != null
                && !CoreApi.isSuccess(card)
                && card.has("httpStatus")
                && card.get("httpStatus").isJsonPrimitive()
                && card.get("httpStatus").getAsInt() == 404;
        JsonObject d = CoreApi.dataObject(card);
        boolean answered = notFound || (CoreApi.isSuccess(card) && d != null);
        String role = null;
        if (d != null && d.has("role")) {
            JsonElement r = d.get("role");
            role = r.isJsonPrimitive() ? r.getAsString() : null;
        }
        return switch (TargetRankRules.offline(mine, op, answered, !notFound, role)) {
            case ALLOW -> null;
            case RANK -> ERR_RANK;
            case UNKNOWN -> ERR_CORE;
        };
    }
}
