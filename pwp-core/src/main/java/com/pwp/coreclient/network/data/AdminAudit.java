package com.pwp.coreclient.network.data;

import com.pwp.api.admin.AuditTrail;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.util.LogOnce;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Аудит-лог админ-действий сервера: кто (ник + уровень), что, над кем, когда, итог. Пишется из единых
 * точек {@link AdminAction#runLocal} / {@code AdminAction.run} (все вкладки панели F6 и пакеты warfare идут
 * через них), отказы по правам — тоже. Файл {@code logs/pwp-admin-audit.log} дописывается в фоновом потоке
 * (главный поток не ждёт диск); последние {@value #KEEP} записей — в памяти для вкладки «Сервер».
 */
public final class AdminAudit {
    private static final Logger LOG = LoggerFactory.getLogger(AdminAudit.class);
    public static final int KEEP = 200;
    static final Path FILE = Path.of("logs", "pwp-admin-audit.log");

    private static final AuditTrail TRAIL = new AuditTrail(KEEP);
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PWP-AdminAudit");
        t.setDaemon(true);
        return t;
    });

    /**
     * Отказ по правам одного актёра на одно действие — в журнал не чаще раза в 10 с: игрок без прав, слающий
     * админ-пакет в цикле, иначе засыпал core запросами, лог — строками и вытеснял настоящие записи из кольца
     * (проверка безопасности 13.12). Успехи и ошибки пишутся всегда.
     */
    private static final com.pwp.api.util.RateLimiter DENIED = new com.pwp.api.util.RateLimiter(10_000);

    /** Идёт внутренний вызов команды, уже записанный своим действием (панель F6, {@code /pwp staff}). */
    private static final ThreadLocal<Boolean> INTERNAL_COMMAND = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private AdminAudit() {}

    /**
     * Выполнить команду от имени персонала без второй записи аудитом прямых команд: действие уже пишет журнал само
     * ({@link AdminAction#runLocal}, {@code StaffActions.execute}).
     */
    public static <T> T withoutCommandAudit(java.util.function.Supplier<T> body) {
        boolean was = INTERNAL_COMMAND.get();
        INTERNAL_COMMAND.set(Boolean.TRUE);
        try {
            return body.get();
        } finally {
            INTERNAL_COMMAND.set(was);
        }
    }

    /** true — команда запущена изнутри записанного действия ({@link #withoutCommandAudit}), аудит команд её пропускает. */
    public static boolean commandAuditMuted() {
        return INTERNAL_COMMAND.get();
    }

    /**
     * Записать действие {@code actor}. {@code error} — ключ/текст ошибки или null/"" при успехе. false — повторный отказ
     * подавлен (вызывающему не нужно и логировать его).
     */
    public static boolean record(
            ServerPlayer actor, String action, String details, AuditTrail.Result result, String error) {
        return write(
                actor.getStringUUID(),
                actor.getGameProfile().getName(),
                PwpPermissions.level(actor).name(),
                action,
                details,
                result,
                error);
    }

    /**
     * Действие из команды (консоль, RCON, op-команда, лестница тимкиллов от имени сервера): актёр — имя
     * источника, уровень — игрока или {@code CONSOLE}.
     */
    public static boolean recordSource(
            net.minecraft.commands.CommandSourceStack src,
            String action,
            String details,
            AuditTrail.Result result,
            String error) {
        ServerPlayer p = src.getPlayer();
        return write(
                p != null ? p.getStringUUID() : "console",
                src.getTextName(),
                p != null ? PwpPermissions.level(p).name() : "CONSOLE",
                action,
                details,
                result,
                error);
    }

    private static boolean write(
            String actorId,
            String actor,
            String level,
            String action,
            String details,
            AuditTrail.Result result,
            String error) {
        if (result == AuditTrail.Result.DENIED && !DENIED.tryAcquire(actorId + "|" + action)) return false;
        forward(actorId, actor, action, details, result, error);
        AuditTrail.Entry e =
                TRAIL.add(com.pwp.api.time.GameClock.realMillis(), actor, level, action, details, result, error);
        String line = AuditTrail.format(e) + System.lineSeparator();
        WRITER.execute(() -> {
            try {
                Files.createDirectories(FILE.getParent());
                Files.writeString(
                        FILE, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ex) {
                LogOnce.warn(LOG, "admin_audit_write", "Аудит-лог не пишется в " + FILE, ex);
            }
        });
        return true;
    }

    /**
     * Копия в общий журнал core ({@code staff_audit}): файл матча пропадает вместе с папкой {@code match_NN}, а
     * журнал персонала на сайте должен видеть и игру. Без ответа — только локальный файл (отправка в фоне).
     */
    private static void forward(
            String actorId, String actor, String action, String details, AuditTrail.Result result, String error) {
        if (!com.pwp.api.core.CoreApi.isConfigured()) return;
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("at", com.pwp.api.time.GameClock.realMillis());
        o.addProperty("actor", actorId);
        o.addProperty("actorName", actor);
        o.addProperty("server", serverName());
        o.addProperty("action", action);
        String d = details == null ? "" : details;
        o.addProperty("target", targetOf(d));
        o.addProperty("details", error == null || error.isEmpty() ? d : d + " → " + error);
        o.addProperty("result", result.name());
        com.pwp.api.core.CoreApi.staffAudit(o);
    }

    /** Цель для фильтра журнала: первое слово деталей, если похоже на ник или uuid. */
    static String targetOf(String details) {
        String first = details.trim().split("[\\s,;]", 2)[0];
        return first.matches("[A-Za-z0-9_]{3,16}|[0-9a-fA-F-]{32,36}") ? first : "";
    }

    private static String serverName() {
        try {
            String dir =
                    java.nio.file.Path.of("").toAbsolutePath().getFileName().toString();
            return com.pwp.api.ServerRole.isMatchServer() ? com.pwp.api.lobby.MatchServerName.of(dir) : "lobby";
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "admin_audit_server", "Имя сервера для журнала не определено", e);
            return "";
        }
    }

    /** Последние {@code n} записей, новые первыми. */
    public static List<AuditTrail.Entry> recent(int n) {
        return TRAIL.recent(n);
    }
}
