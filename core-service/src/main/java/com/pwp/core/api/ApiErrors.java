package com.pwp.core.api;

import com.pwp.core.model.ApiResponse;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;

/**
 * Один формат ошибки для всего {@code /api/*}: {@code {"success":false,"error":"…"}} с настоящим HTTP-статусом.
 * Раньше брошенные исключения Javalin ({@code UnauthorizedResponse}, {@code NotFoundResponse}, 429) отдавали своё тело
 * («title/status» или голый текст), а непойманное исключение — «Server Error». Текст HTTP-исключения сохраняется
 * (лаунчер ищет в нём «expired request»), непойманное — «internal error», подробности — в лог. Вне {@code /api}
 * (сайт, authlib) — как было. Тест — {@code ApiErrorsTest}.
 */
public final class ApiErrors {
    private ApiErrors() {}

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ApiErrors.class);

    public static void install(Javalin app) {
        app.exception(HttpResponseException.class, (e, ctx) -> {
            if (api(ctx)) ctx.status(e.getStatus()).json(ApiResponse.error(e.getMessage()));
            else ctx.status(e.getStatus()).result(e.getMessage() == null ? "" : e.getMessage());
        });
        // тело не JSON нужного вида (ctx.bodyAsClass) — ошибка запроса (400), не сбой core: раньше 500, и мод
        // повторял заведомо битую запись до конца бюджета (5xx он считает «core недоступен»). Все клиенты core
        // (мод, сайт, боты, лаунчер) отличают успех по success/2xx, а не по конкретному коду ошибки
        app.exception(com.google.gson.JsonParseException.class, (e, ctx) -> {
            LOG.warn("{} {}: тело запроса не разобрано: {}", ctx.method(), ctx.path(), e.toString());
            if (api(ctx)) ctx.status(400).json(ApiResponse.error("bad json"));
            else ctx.status(400).result("bad json");
        });
        app.exception(Exception.class, (e, ctx) -> {
            ApiResponse r = ApiResponse.internal(ctx.method() + " " + ctx.path(), e);
            if (api(ctx)) ctx.status(500).json(r);
            else ctx.status(500).result("internal error");
        });
    }

    private static boolean api(Context ctx) {
        return ctx.path().startsWith("/api/");
    }
}
