package com.pwp.core.bots;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.pwp.core.CoreApplication;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Сообщения от core боту Telegram — файлы {@code tg_*.json} в папке команд ботов (бот читает её раз в
 * {@code POLL_INTERVAL}, {@code bots/telegram_bot.py → process_commands}).
 *
 * <p>Папка — только из настроек: {@code config.json → bots.commandsDir}, иначе переменная окружения
 * {@code PWP_BOTS_COMMANDS_DIR}, иначе {@code ../bots/commands} от рабочей папки core (раскладка VPS:
 * {@code /opt/pwp/core} и {@code /opt/pwp/bots}). Файл пишется во временный и переименовывается — бот не прочтёт
 * половину. JSON собирает Gson: ник или причина с кавычками больше не ломают сообщение.
 */
public final class BotOutbox {

    private static final Logger log = LoggerFactory.getLogger(BotOutbox.class);
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final AtomicLong SEQ = new AtomicLong();
    static final String DEFAULT_DIR = "../bots/commands";
    static final String ENV = "PWP_BOTS_COMMANDS_DIR";
    private static volatile boolean announced;

    private BotOutbox() {}

    /** Папка команд по правилу выше; {@code configured} — значение из config.json (может быть null). */
    static Path resolve(String configured, String env) {
        String dir = configured != null && !configured.isBlank() ? configured.trim()
                : env != null && !env.isBlank() ? env.trim() : DEFAULT_DIR;
        return Path.of(dir).toAbsolutePath().normalize();
    }

    public static Path dir() {
        CoreApplication.Config cfg = CoreApplication.config;
        String configured = cfg == null || cfg.bots == null ? null : cfg.bots.commandsDir;
        Path dir = resolve(configured, System.getenv(ENV));
        if (!announced) {
            announced = true;
            log.info("Папка команд ботов: {}", dir);
        }
        return dir;
    }

    /** Текст (HTML Telegram) в личку или чат; {@code chatId} ≤ 0 — Telegram не привязан, ничего не шлём. */
    public static boolean send(long chatId, String kind, String html) {
        if (chatId <= 0) return false;
        Map<String, Object> cmd = new LinkedHashMap<>();
        cmd.put("action", "send");
        cmd.put("chat_id", String.valueOf(chatId));
        cmd.put("text", html);
        return write(kind, chatId, cmd);
    }

    /** Текст с inline-кнопками: ряды пар «подпись → callback_data». */
    public static boolean sendKeyboard(long chatId, String kind, String html, List<List<Map<String, String>>> rows) {
        if (chatId <= 0) return false;
        Map<String, Object> cmd = new LinkedHashMap<>();
        cmd.put("action", "send_keyboard");
        cmd.put("chat_id", String.valueOf(chatId));
        cmd.put("text", html);
        cmd.put("keyboard", rows);
        return write(kind, chatId, cmd);
    }

    /** Кнопка для {@link #sendKeyboard}. */
    public static Map<String, String> button(String text, String callbackData) {
        Map<String, String> b = new LinkedHashMap<>();
        b.put("text", text);
        b.put("callback_data", callbackData);
        return b;
    }

    public static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String toJson(Map<String, Object> cmd) {
        return GSON.toJson(cmd);
    }

    private static boolean write(String kind, long chatId, Map<String, Object> cmd) {
        Path dir = dir();
        String name = "tg_" + kind + "_" + System.currentTimeMillis() + "_" + SEQ.incrementAndGet() + "_" + chatId;
        try {
            Files.createDirectories(dir);
            Path tmp = dir.resolve(name + ".tmp");
            Files.writeString(tmp, toJson(cmd), StandardCharsets.UTF_8);
            Files.move(tmp, dir.resolve(name + ".json"), StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            log.warn("Сообщение боту ({}) не записано в {}: {}", kind, dir, e.toString());
            return false;
        }
    }
}
