package com.pwp.core.staff;

import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;

/**
 * Роль исполнителя запроса {@code /api/v1/admin/*} и проверка права внутри хэндлера. Роль ставит
 * {@code AdminController.verifyAdmin}: сессия персонала — её роль из {@code players.role}, ключ API (игровой
 * сервер, бот, пульт) — {@link AccessLevel#OWNER}: право человека там уже проверил сервер.
 */
public final class StaffAccess {
    /** Атрибут запроса с ролью исполнителя. */
    public static final String ROLE_ATTR = "staffRole";

    private StaffAccess() {}

    public static AccessLevel role(Context ctx) {
        Object r = ctx.attribute(ROLE_ATTR);
        return r instanceof AccessLevel l ? l : AccessLevel.PLAYER;
    }

    /** Запрос по ключу API (не сессия человека). */
    public static boolean byKey(Context ctx) {
        return ctx.attribute("adminUuid") == null && role(ctx) == AccessLevel.OWNER;
    }

    public static boolean has(Context ctx, StaffPerm perm) {
        return StaffPermTable.current().allows(role(ctx), perm);
    }

    /** Нет права — 403 с id права (сайт показывает «нет права: …»). */
    public static void require(Context ctx, StaffPerm perm) {
        if (!has(ctx, perm)) throw new ForbiddenResponse("forbidden: " + perm.id);
    }

    /** Цель — старше или равна исполнителю (кроме владельца): наказать нельзя. */
    public static void requireOutranks(Context ctx, String targetRole) {
        if (byKey(ctx)) return;
        if (!role(ctx).outranks(AccessLevel.fromRole(targetRole))) throw new ForbiddenResponse("forbidden: rank");
    }
}
