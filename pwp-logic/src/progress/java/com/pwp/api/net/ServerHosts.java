package com.pwp.api.net;

import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Адрес сервера PWP: значение по умолчанию (одно на моды и core-service), чистка вписанного в настройки и выбор
 * адреса переброса игрока между лобби и матч-серверами. Боевое значение берётся из настроек:
 * {@code publicHost}/{@code lanHost} в {@code config/pwp-server.json}, {@code server.publicHost} в
 * {@code config.json} core.
 *
 * <p>Лежит в {@code src/progress}, потому что эти исходники компилируют и pwp-core, и core-service.
 */
public final class ServerHosts {
    /** Адрес, пока в настройках не вписан другой (домашний DDNS — живой сервер работает без правок). */
    public static final String DEFAULT_PUBLIC_HOST = "pigeo.asuscomm.com";

    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9.-]{1,253}");
    private static final Pattern SCHEME = Pattern.compile("^[A-Za-z]+://");
    private static final Pattern PORT = Pattern.compile(":[0-9]{1,5}$");

    private ServerHosts() {}

    /**
     * Голое имя или IPv4 из того, что вписали руками: схема, путь и порт отбрасываются (порт переброса задаётся
     * отдельно). null — пусто или это не адрес.
     */
    public static String clean(String raw) {
        if (raw == null) return null;
        String s = SCHEME.matcher(raw.trim()).replaceFirst("");
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        s = PORT.matcher(s).replaceFirst("");
        return HOST.matcher(s).matches() ? s : null;
    }

    /** Частный IPv4 (10/8, 172.16/12, 192.168/16) или loopback 127/8. */
    public static boolean isPrivateIp(String ip) {
        if (ip == null) return false;
        if (ip.startsWith("127.") || ip.startsWith("10.") || ip.startsWith("192.168.")) return true;
        if (!ip.startsWith("172.")) return false;
        int dot = ip.indexOf('.', 4);
        if (dot <= 4) return false;
        try {
            int second = Integer.parseInt(ip.substring(4, dot));
            return second >= 16 && second <= 31;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Какой адрес отдать игроку для переброса. Локальные игроки получают LAN-адрес серверной машины, чтобы не ходить
     * через NAT-loopback роутера (тот терял пакеты, и повторный вход в матч зависал); внешние — публичный.
     *
     * @param playerIp адрес игрока; null — неизвестен (считаем внешним)
     * @param publicHost публичный адрес из настроек
     * @param lanHost LAN-адрес из настроек; пусто — определить самим
     * @param detectedLan определение LAN-адреса машины; даёт null, если частного адреса у неё нет
     */
    public static String transferHost(
            String playerIp, String publicHost, String lanHost, Supplier<String> detectedLan) {
        // игрок на той же машине (локальный стенд): LAN-адрес может быть закрыт брандмауэром — только loopback
        if (playerIp != null && playerIp.startsWith("127.")) return "127.0.0.1";
        if (!isPrivateIp(playerIp)) return publicHost;
        if (lanHost != null && !lanHost.isBlank()) return lanHost;
        String detected = detectedLan.get();
        return detected != null ? detected : publicHost;
    }
}
