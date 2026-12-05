package com.pwp.coreclient.admin;

import com.pwp.api.net.ServerHosts;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Ссылка на веб-модерацию core ({@code /admin/moderation}) из F6: карточка игрока по нику
 * ({@code #find/<ник>} — сайт ищет игрока и открывает карточку, если он один).
 *
 * <p>Сайт отдаёт core: на проде — за Caddy по https на адресе сервера, на локальном стенде —
 * {@code http://127.0.0.1:8080} (не localhost: на Windows это ::1).
 */
public final class ModerationSite {
    private ModerationSite() {}

    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9.-]{1,253}");

    /** Корень сайта core для адреса сервера PWP. */
    public static String base(String serverHost) {
        String h = serverHost == null ? "" : serverHost.trim().toLowerCase(Locale.ROOT);
        int colon = h.indexOf(':');
        if (colon >= 0 && h.indexOf(':', colon + 1) < 0) h = h.substring(0, colon); // порт игры не нужен
        if (h.isEmpty() || h.equals("localhost") || h.equals("::1") || h.startsWith("127.")) {
            return "http://127.0.0.1:8080";
        }
        if (!HOST.matcher(h).matches()) h = ServerHosts.DEFAULT_PUBLIC_HOST;
        return "https://" + h;
    }

    /** Страница модерации с поиском игрока по нику (кривой ник — просто страница). */
    public static String playerUrl(String serverHost, String nick) {
        String url = base(serverHost) + "/admin/moderation";
        return nick != null && NICK.matcher(nick).matches() ? url + "#find/" + nick : url;
    }
}
