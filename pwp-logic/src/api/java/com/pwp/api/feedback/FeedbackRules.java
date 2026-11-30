package com.pwp.api.feedback;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * «Баг или идея» из игры (этап 7): вид, текст и хвост клиентского лога. Лог чистится ДВАЖДЫ — на клиенте перед
 * отправкой и на сервере перед записью в core (клиенту не доверяем): без токенов, ключей, паролей, IP, почты и
 * имени пользователя Windows в путях.
 */
public final class FeedbackRules {
    public static final String BUG = "bug";
    public static final String IDEA = "idea";
    public static final List<String> KINDS = List.of(BUG, IDEA);

    /** Текст игрока: от 10 до 500 символов. */
    public static final int MIN_TEXT = 10;

    public static final int MAX_TEXT = 500;

    /** Строк лога с клиента (последние). */
    public static final int LOG_LINES = 200;

    /** Длина строки лога после чистки (длинные стектрейсы режутся). */
    public static final int MAX_LINE = 300;

    /**
     * Хвост лога целиком, байт UTF-8 (≈ 200 строк по 120): пакет клиент → сервер у Minecraft не больше 32 КиБ,
     * вместе с текстом игрока и служебными полями.
     */
    public static final int MAX_LOG_BYTES = 24_000;

    /** Не чаще одного сообщения в столько минут с игрока (модератору — без ограничения). */
    public static final int COOLDOWN_MINUTES = 5;

    public static final String REDACTED = "<скрыто>";

    private FeedbackRules() {}

    private static final Pattern[] SECRETS = {
        // --accessToken XXX, --uuid XXX и т.п. в командной строке лаунчера
        Pattern.compile("(?i)(--?(?:access_?token|accesstoken|session|password|token|uuid|xuid|clientid)[ =])\\S+"),
        // token=…, "apiKey": "…", Authorization: Bearer …
        Pattern.compile(
                "(?i)((?:access_?token|refresh_?token|api_?key|apikey|secret|password|passwd|pwd|token|session_?key"
                        + "|hmac|auth|authorization|key)\\\"?\\s*[:=]\\s*\\\"?)(?:bearer\\s+)?[^\\s\\\",;&]+"),
        Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]+"),
        // JWT
        Pattern.compile("()eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}"),
        // длинные hex/base64-подобные строки (ключи, хеши сессий)
        Pattern.compile("()(?<![A-Za-z0-9])[A-Fa-f0-9]{32,}(?![A-Za-z0-9])"),
        // (с цифрой: пути классов «com/pwp/…» в стектрейсе цифр обычно не содержат и остаются)
        Pattern.compile("()(?<![A-Za-z0-9+/])(?=[A-Za-z0-9+/_-]*\\d)[A-Za-z0-9+/_-]{40,}={0,2}(?![A-Za-z0-9+/])"),
        // почта
        Pattern.compile("()[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"),
        // IPv4 (с портом) и IPv6
        Pattern.compile("()(?<![\\d.])(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?(?![\\d.])"),
        // IPv6: полная запись (8 групп) или с «::» — время «12:00:01» не трогаем
        Pattern.compile("()(?<![0-9A-Za-z:])(?:(?:[0-9A-Fa-f]{1,4}:){7}[0-9A-Fa-f]{1,4}"
                + "|(?:[0-9A-Fa-f]{1,4}:)*[0-9A-Fa-f]{0,4}::(?:[0-9A-Fa-f]{1,4}:)*[0-9A-Fa-f]{1,4})(?![0-9A-Za-z:])"),
    };

    /** Имя пользователя в путях (с пробелами): C:\Users\<имя>\…, /home/<имя>/…, /Users/<имя>/…. */
    private static final Pattern USER_PATH = Pattern.compile("(?i)([\\\\/](?:users|home)[\\\\/])[^\\\\/\"']+");

    /** Одна строка лога без секретов, не длиннее {@link #MAX_LINE}. */
    public static String redactLine(String line) {
        if (line == null) return "";
        String s = line.replaceAll("[\\p{Cntrl}&&[^\t]]", " ");
        for (Pattern p : SECRETS) s = replaceKeepingPrefix(p, s);
        s = USER_PATH.matcher(s).replaceAll("$1" + Matcher.quoteReplacement("<user>"));
        return s.length() > MAX_LINE ? s.substring(0, MAX_LINE) + "…" : s;
    }

    private static String replaceKeepingPrefix(Pattern p, String s) {
        Matcher m = p.matcher(s);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String prefix = m.groupCount() >= 1 && m.group(1) != null ? m.group(1) : "";
            m.appendReplacement(sb, Matcher.quoteReplacement(prefix + REDACTED));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** Последние {@link #LOG_LINES} строк, каждая почищена, всего не больше {@link #MAX_LOG_BYTES} байт UTF-8. */
    public static String tail(List<String> lines) {
        if (lines == null || lines.isEmpty()) return "";
        int from = Math.max(0, lines.size() - LOG_LINES);
        List<String> out = new ArrayList<>(lines.size() - from);
        for (int i = from; i < lines.size(); i++) out.add(redactLine(lines.get(i)));
        // с конца: свежие строки важнее, при переполнении отбрасываются старые
        int bytes = 0, first = out.size();
        for (int i = out.size() - 1; i >= 0; i--) {
            int b = out.get(i).getBytes(StandardCharsets.UTF_8).length + 1;
            if (bytes + b > MAX_LOG_BYTES) break;
            bytes += b;
            first = i;
        }
        StringBuilder sb = new StringBuilder(bytes);
        for (int i = first; i < out.size(); i++) sb.append(out.get(i)).append('\n');
        return sb.toString();
    }

    /** Чистка уже собранного хвоста (сервер не доверяет клиенту). */
    public static String clean(String log) {
        if (log == null || log.isEmpty()) return "";
        return tail(List.of(log.split("\\R", -1)));
    }

    /** Текст игрока: null — годится, иначе ключ lang причины отказа. */
    public static String textError(String kind, String text) {
        if (kind == null || !KINDS.contains(kind.toLowerCase(Locale.ROOT))) return "pwp_core.feedback.error.kind";
        String t = text == null ? "" : text.strip();
        if (t.length() < MIN_TEXT) return "pwp_core.feedback.error.short";
        if (t.length() > MAX_TEXT) return "pwp_core.feedback.error.long";
        return null;
    }

    /** Кулдаун: сколько секунд ждать (0 — можно), если прошлое сообщение было в {@code lastMs}. */
    public static long waitSeconds(Long lastMs, long nowMs) {
        if (lastMs == null) return 0;
        long left = lastMs + COOLDOWN_MINUTES * 60_000L - nowMs;
        return left <= 0 ? 0 : (left + 999) / 1000;
    }
}
