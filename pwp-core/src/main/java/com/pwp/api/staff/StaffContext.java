package com.pwp.api.staff;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.ModerationInput;
import com.pwp.api.security.PwpPermissions;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Что знает обработчик действия: кто (игрок или консоль), значения полей (уже проверены по типам), сервер.
 * Помощники — поиск цели онлайн и uuid офлайн-игрока (кэш профилей сервера, затем core).
 */
public final class StaffContext {
    private final CommandSourceStack source;
    private final Map<String, String> args;

    StaffContext(CommandSourceStack source, Map<String, String> args) {
        this.source = source;
        this.args = args;
    }

    public CommandSourceStack source() {
        return source;
    }

    public MinecraftServer server() {
        return source.getServer();
    }

    /** Игрок-исполнитель или null (консоль, RCON). */
    public ServerPlayer actor() {
        return source.getPlayer();
    }

    public String actorUuid() {
        ServerPlayer p = actor();
        return p == null ? null : p.getStringUUID();
    }

    public String actorName() {
        return source.getTextName();
    }

    public AccessLevel actorLevel() {
        return PwpPermissions.level(source);
    }

    public String str(String field) {
        String v = args.get(field);
        return v == null ? "" : v.trim();
    }

    /** Текст поля, очищенный ({@link ModerationInput#cleanText}); пусто → {@code fallback}. */
    public String text(String field, String fallback) {
        return ModerationInput.cleanText(str(field), fallback);
    }

    public long number(String field) {
        try {
            return Long.parseLong(str(field));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public String target() {
        return str("target");
    }

    /** Цель в сети. */
    public ServerPlayer online(String name) {
        return name == null || name.isEmpty() ? null : server().getPlayerList().getPlayerByName(name);
    }

    /** Цель-игрок в сети или null. */
    public ServerPlayer targetOnline() {
        return online(target());
    }

    /**
     * uuid по нику: в сети → кэш профилей сервера → core (поиск аккаунта). Не найден — null в ответе. Колбэк
     * обработчика — уже не на главном потоке, если пошёл в core: игровой мир из него не трогать.
     */
    public CompletableFuture<String> uuidOf(String name) {
        ServerPlayer p = online(name);
        if (p != null) return CompletableFuture.completedFuture(p.getStringUUID());
        var cache = server().getProfileCache();
        if (cache != null) {
            Optional<GameProfile> gp = cache.get(name);
            if (gp.isPresent() && gp.get().getId() != null) {
                return CompletableFuture.completedFuture(gp.get().getId().toString());
            }
        }
        if (!CoreApi.isConfigured()) return CompletableFuture.completedFuture(null);
        return CoreApi.staffFindUser(name).thenApply(r -> {
            if (!CoreApi.isSuccess(r) || !r.has("data") || !r.get("data").isJsonObject()) return null;
            JsonObject d = r.getAsJsonObject("data");
            return d.has("uuid") && d.get("uuid").isJsonPrimitive()
                    ? d.get("uuid").getAsString()
                    : null;
        });
    }

    /** Наказать цель можно, если исполнитель старше (консоль — всегда); офлайн-цель — по роли из кэша сервера. */
    public boolean outranks(ServerPlayer target) {
        if (target == null || actor() == null) return true;
        if (target.getUUID().equals(actor().getUUID())) return true;
        return actorLevel().outranks(PwpPermissions.level(target));
    }
}
