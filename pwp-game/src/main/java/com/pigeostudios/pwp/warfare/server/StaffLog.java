package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.match.StaffLogLine;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.LogOnce;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Журнал персонала матча — {@code logs/pwp-staff.log}: метки и пути (кто поставил/снял), запросы поддержки и деплой
 * (кто где появился). Не в чат; строка — {@link StaffLogLine} (панель персонала читает файл построчно). Пишет свой
 * поток: сервер не ждёт диска.
 */
public final class StaffLog {
    private static final Logger LOG = LoggerFactory.getLogger(StaffLog.class);
    static final Path FILE = Path.of("logs", "pwp-staff.log");

    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PWP-StaffLog");
        t.setDaemon(true);
        return t;
    });

    private StaffLog() {}

    /** Метка поставлена: сторона (цвет) и значок. */
    public static void markAdded(ServerPlayer p, String side, String icon, BlockPos pos) {
        Map<String, String> f = who(p);
        f.put("side", side);
        f.put("icon", icon);
        at(f, pos);
        write(StaffLogLine.MARK_ADD, f);
    }

    /** Метка снята: кем, чья была. */
    public static void markRemoved(ServerPlayer p, String icon, String ownerUuid, BlockPos pos) {
        Map<String, String> f = who(p);
        f.put("icon", icon);
        f.put("owner", ownerUuid);
        at(f, pos);
        write(StaffLogLine.MARK_REMOVE, f);
    }

    /** Путь проведён: тип, отряд (командир → отряд), начало. */
    public static void pathAdded(ServerPlayer p, String type, int squad, int points, BlockPos start) {
        Map<String, String> f = who(p);
        f.put("type", type);
        f.put("squad", String.valueOf(squad));
        f.put("points", String.valueOf(points));
        at(f, start);
        write(StaffLogLine.PATH_ADD, f);
    }

    /** Путь снят. */
    public static void pathRemoved(ServerPlayer p, String type, String ownerUuid) {
        Map<String, String> f = who(p);
        f.put("type", type);
        f.put("owner", ownerUuid);
        write(StaffLogLine.PATH_REMOVE, f);
    }

    /** Запрос поддержки у командира. */
    public static void request(ServerPlayer p, String kind, BlockPos pos) {
        Map<String, String> f = who(p);
        f.put("kind", kind);
        at(f, pos);
        write(StaffLogLine.REQUEST, f);
    }

    /** Деплой: на что (мейн/ралли/ФОБ…) и где. */
    public static void deploy(ServerPlayer p, String spawn, BlockPos pos) {
        Map<String, String> f = who(p);
        f.put("spawn", spawn);
        at(f, pos);
        write(StaffLogLine.DEPLOY, f);
    }

    private static Map<String, String> who(ServerPlayer p) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("team", p.getTeam() != null ? p.getTeam().getName().toUpperCase() : "");
        f.put("player", p.getGameProfile().getName());
        f.put("uuid", p.getUUID().toString());
        return f;
    }

    private static void at(Map<String, String> f, BlockPos pos) {
        if (pos == null) return;
        f.put("x", String.valueOf(pos.getX()));
        f.put("y", String.valueOf(pos.getY()));
        f.put("z", String.valueOf(pos.getZ()));
    }

    private static void write(String event, Map<String, String> fields) {
        String line = StaffLogLine.format(GameClock.realMillis(), event, fields) + System.lineSeparator();
        WRITER.execute(() -> {
            try {
                Files.createDirectories(FILE.getParent());
                Files.writeString(
                        FILE, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ex) {
                LogOnce.warn(LOG, "staff_log_write", "Журнал персонала не пишется в " + FILE, ex);
            }
        });
    }
}
