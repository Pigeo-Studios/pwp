package com.pwp.api.staff;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.ModerationInput;
import com.pwp.api.security.PwpPermissions;
import java.util.Map;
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
     * uuid по нику без учёта регистра: в сети → кэш профилей сервера → core (поиск аккаунта). Не найден — null в
     * ответе. Колбэк обработчика — уже не на главном потоке, если пошёл в core: игровой мир из него не трогать.
     */
    public CompletableFuture<String> uuidOf(String name) {
        return TargetRank.uuidOf(server(), name);
    }

    /**
     * Цель по uuid не старше исполнителя (вне сети — роль из core, при сомнении отказ): null — можно, иначе ключ
     * отказа. Вызов и ответ — на серверном потоке.
     */
    public CompletableFuture<String> rankError(String uuid) {
        return TargetRank.check(source, uuid, target());
    }

    /**
     * Цель в сети младше исполнителя (консоль — всегда, сам себя — да, цели нет — нет). Офлайн-цель — только
     * {@link #rankError(String)}.
     */
    public boolean outranks(ServerPlayer target) {
        return TargetRank.outranks(source, target);
    }
}
