package com.pwp.api.net;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

/**
 * Вход без проверки аккаунтов ({@code online-mode=false}) — только с этого же компьютера.
 *
 * <p>Без проверки сервер верит нику, который прислал клиент: любой, кто достучался до порта (участник Radmin-сети,
 * соседи по LAN, интернет при пробросе порта), входит под ником владельца и получает его op из {@code ops.json}.
 * Стенд (Prism на {@code 127.0.0.1}) так и работает; игра с другими людьми — только {@code online-mode=true} и
 * authlib-injector (core проверяет игровой токен). Осознанный обход — {@code -Dpwp.allowOfflineRemote=true}.
 */
public final class OfflineLogin {
    /** Системное свойство осознанного обхода (тест с двух своих ПК). */
    public static final String ALLOW_PROPERTY = "pwp.allowOfflineRemote";

    private OfflineLogin() {}

    /**
     * Пускать ли игрока.
     *
     * @param onlineMode сервер проверяет аккаунты ({@code MinecraftServer.usesAuthentication()})
     * @param remote адрес подключения; не IP-сокет (встроенный сервер, болванчик) — свой
     * @param allowRemote осознанный обход ({@link #ALLOW_PROPERTY})
     */
    public static boolean allowed(boolean onlineMode, SocketAddress remote, boolean allowRemote) {
        if (onlineMode || allowRemote) return true;
        if (!(remote instanceof InetSocketAddress inet)) return true;
        InetAddress addr = inet.getAddress();
        // неразрешённый адрес не бывает у входящего сокета; на всякий случай — чужой
        return addr != null && addr.isLoopbackAddress();
    }
}
