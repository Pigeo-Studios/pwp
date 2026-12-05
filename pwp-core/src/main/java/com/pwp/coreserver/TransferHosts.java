package com.pwp.coreserver;

import com.pwp.api.ServerRole;
import com.pwp.api.config.ServerSettings;
import com.pwp.api.net.ServerHosts;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;
import net.minecraft.server.level.ServerPlayer;

/**
 * Выбор адреса для переброса игроков между лобби и матч-серверами. Адреса — {@code publicHost}/{@code lanHost} в
 * {@code config/pwp-server.json} (и лобби, и шаблона матча), правило — {@link ServerHosts#transferHost}.
 */
public final class TransferHosts {

    /** Определённый LAN-адрес машины; пустая строка — частного адреса нет; null — ещё не искали. */
    private static volatile String detected = null;

    private TransferHosts() {}

    /** Хост для переброса игрока. */
    public static String resolveTransferHost(ServerPlayer player) {
        String ip = null;
        try {
            ip = player.getIpAddress();
        } catch (RuntimeException e) {
            // Соединение уже закрыто — считаем игрока внешним (публичный адрес работает всегда)
            CoreServerMod.log.warn(
                    "Не удалось получить IP игрока {}", player.getGameProfile().getName(), e);
        }
        ServerSettings settings = ServerRole.settings();
        return ServerHosts.transferHost(ip, settings.publicHost(), settings.lanHost(), TransferHosts::detectedLanHost);
    }

    /** LAN-адрес серверной машины (автоопределение, результат кэшируется); null — не найден. */
    private static String detectedLanHost() {
        String found = detected;
        if (found == null) {
            found = detectLanHost();
            detected = found;
        }
        return found.isEmpty() ? null : found;
    }

    private static String detectLanHost() {
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            while (nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (!(a instanceof Inet4Address)) continue;
                    String h = a.getHostAddress();
                    if (h != null && ServerHosts.isPrivateIp(h) && !h.startsWith("127.")) {
                        return h;
                    }
                }
            }
        } catch (Exception e) {
            CoreServerMod.log.warn("TransferHosts: не удалось определить LAN-адрес", e);
        }
        return "";
    }
}
