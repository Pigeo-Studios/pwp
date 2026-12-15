package com.pwp.api.staff;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pwp.api.admin.AuditTrail;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.api.security.StaffPermTable;
import com.pwp.api.util.RateLimiter;
import com.pwp.coreclient.network.data.AdminAudit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import net.minecraft.commands.CommandSourceStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Реестр действий персонала (docs/STAFF_PLAN.md §5). Модули регистрируют действия при старте ({@code
 * CoreStaffActions}, warfare — свои); панель F6 «Персонал» получает список доступных игроку действий (тип данных
 * {@code staffActions}), команда {@code /pwp staff} строится из того же списка. Исполнение одно для пакета и
 * команды: {@link #execute} — право (с учётом полей) → поля → антиспам → обработчик → журнал → ответ.
 */
public final class StaffActions {
    private static final Logger LOG = LoggerFactory.getLogger(StaffActions.class);
    private static final Map<String, StaffAction> ACTIONS = new LinkedHashMap<>();
    /** Не чаще раза в 400 мс на исполнителя и действие (двойной клик, автоповтор команды). */
    private static final RateLimiter GUARD = new RateLimiter(400);

    public static final String ERR_UNKNOWN = "pwp_core.staff.error.unknown";
    public static final String ERR_FIELD = "pwp_core.staff.error.field";
    public static final String ERR_BUSY = "pwp_core.admin.error.busy";
    public static final String ERR_NO_PERMISSION = "pwp_core.admin.error.no_permission";
    /** Отказ по праву с причиной: {@code details} = «id права|роль», текст — «нет права … — с роли …». */
    public static final String ERR_DENIED = "pwp_core.staff.error.denied";

    public static final String ERR_INTERNAL = "pwp_core.admin.error.internal";

    private StaffActions() {}

    /** Зарегистрировать (повтор id — замена: модуль перезагрузился). */
    public static synchronized void register(StaffAction action) {
        ACTIONS.put(action.id, action);
    }

    public static synchronized StaffAction get(String id) {
        return id == null ? null : ACTIONS.get(id);
    }

    public static synchronized List<StaffAction> all() {
        return new ArrayList<>(ACTIONS.values());
    }

    /** Действия, на которые у роли есть базовое право (итоговое по полям проверит {@link #execute}). */
    public static List<StaffAction> visibleTo(AccessLevel level) {
        StaffPermTable t = StaffPermTable.current();
        List<StaffAction> out = new ArrayList<>();
        for (StaffAction a : all()) if (t.allows(level, a.perm)) out.add(a);
        return out;
    }

    /**
     * Исполнить. {@code reply(error, details)}: error — null при успехе, иначе ключ lang/текст; вызывается на
     * главном потоке сервера.
     */
    public static void execute(
            CommandSourceStack source, String id, Map<String, String> args, BiConsumer<String, String> reply) {
        StaffAction a = get(id);
        String action = "staff." + id;
        String details = details(a, args);
        if (a == null) {
            reply.accept(ERR_UNKNOWN, details);
            return;
        }
        StaffPerm need = a.permFor(args);
        if (!PwpPermissions.has(source, need)) {
            if (AdminAudit.recordSource(source, action, details, AuditTrail.Result.DENIED, need.id)) {
                LOG.warn("Персонал: {} без права {} — {}", source.getTextName(), need.id, action);
            }
            reply.accept(
                    ERR_DENIED,
                    need.id + "|"
                            + com.pwp.api.security.StaffPermTable.current()
                                    .minRole(need)
                                    .name()
                                    .toLowerCase(java.util.Locale.ROOT));
            return;
        }
        for (StaffField f : a.fields) {
            String err = f.check(args.get(f.name()));
            if (err != null) {
                reply.accept(ERR_FIELD + "." + err, f.name());
                return;
            }
        }
        if (!GUARD.tryAcquire(source.getTextName() + "|" + id)) {
            reply.accept(ERR_BUSY, "");
            return;
        }
        CompletableFuture<String> result;
        try {
            result = a.handler.run(new StaffContext(source, Map.copyOf(args)));
        } catch (RuntimeException e) {
            LOG.warn("Персонал: действие {} от {} упало", id, source.getTextName(), e);
            result = CompletableFuture.completedFuture(ERR_INTERNAL);
        }
        result.exceptionally(e -> {
                    LOG.warn("Персонал: действие {} от {} упало", id, source.getTextName(), e);
                    return ERR_INTERNAL;
                })
                .thenAccept(error -> source.getServer().execute(() -> {
                    AdminAudit.recordSource(
                            source,
                            action,
                            details,
                            error == null ? AuditTrail.Result.OK : AuditTrail.Result.FAILED,
                            error);
                    reply.accept(error, details);
                }));
    }

    /** Строка для журнала: цель первой, затем остальные поля «имя=значение». */
    /**
     * Аргументы текста ошибки — ключи lang (клиент переводит каждый): отказ по праву — право и роль, ошибка поля —
     * имя поля; у прочих ошибок аргументов нет.
     */
    public static java.util.List<String> errorArgs(String error, String details) {
        if (error == null || details == null || details.isEmpty()) return java.util.List.of();
        if (error.equals(ERR_DENIED)) {
            int bar = details.indexOf('|');
            if (bar < 0) return java.util.List.of("pwp_core.staff.perm." + details);
            return java.util.List.of(
                    "pwp_core.staff.perm." + details.substring(0, bar),
                    "pwp_core.staff.role." + details.substring(bar + 1));
        }
        if (error.startsWith(ERR_FIELD)) return java.util.List.of("pwp_core.staff.field." + details);
        return java.util.List.of();
    }

    static String details(StaffAction a, Map<String, String> args) {
        if (args == null || args.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        String target = args.get("target");
        if (target != null) sb.append(target);
        Collection<String> order = a == null
                ? args.keySet()
                : a.fields.stream().map(StaffField::name).toList();
        for (String k : order) {
            if (k.equals("target")) continue;
            String v = args.get(k);
            if (v == null || v.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(k).append('=').append(v.length() > 80 ? v.substring(0, 80) : v);
        }
        return sb.toString();
    }

    /** Описание действий для клиента (панель): только доступные роли. */
    public static JsonArray spec(AccessLevel level) {
        JsonArray arr = new JsonArray();
        StaffPermTable t = StaffPermTable.current();
        for (StaffAction a : visibleTo(level)) {
            JsonObject o = new JsonObject();
            o.addProperty("id", a.id);
            o.addProperty("perm", a.perm.id);
            o.addProperty("group", a.perm.group.name());
            o.addProperty("dangerous", a.dangerous);
            o.addProperty("online", a.needsOnline);
            o.addProperty("player", a.targetsPlayer());
            JsonArray fs = new JsonArray();
            for (StaffField f : a.fields) {
                JsonObject fo = new JsonObject();
                fo.addProperty("name", f.name());
                fo.addProperty("type", f.type().name());
                fo.addProperty("min", f.min());
                fo.addProperty("max", f.max());
                fo.addProperty("optional", f.optional());
                JsonArray opts = new JsonArray();
                f.options().forEach(opts::add);
                fo.add("options", opts);
                fs.add(fo);
            }
            o.add("fields", fs);
            // варианты, недоступные роли (бан навсегда у модератора), панель покажет «Передать старшему»
            o.addProperty("full", t.allows(level, a.perm));
            arr.add(o);
        }
        return arr;
    }
}
