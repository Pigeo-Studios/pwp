package com.pwp.coreserver;

import com.pwp.api.net.OfflineLogin;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Сервер без проверки аккаунтов ({@code online-mode=false}) пускает только с этого же компьютера — правило
 * {@link OfflineLogin}. Иначе любой, кто видит порт (Radmin-сеть, LAN, проброс в роутере), входит под ником
 * владельца с его op. Лобби и матчи, болванчики проходят (у них нет сокета).
 */
public final class OfflineLoginGuard {
    private static final Logger LOG = LoggerFactory.getLogger(OfflineLoginGuard.class);
    private static final boolean ALLOW_REMOTE = Boolean.getBoolean(OfflineLogin.ALLOW_PROPERTY);

    private OfflineLoginGuard() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, OfflineLoginGuard::onLogin);
        MinecraftForge.EVENT_BUS.addListener(OfflineLoginGuard::onStarted);
    }

    private static void onStarted(ServerStartedEvent e) {
        if (e.getServer().usesAuthentication()) return;
        if (ALLOW_REMOTE) {
            LOG.warn(
                    "online-mode=false и -D{}=true: любой, кто видит порт, войдёт под любым ником (и с op)",
                    OfflineLogin.ALLOW_PROPERTY);
        } else {
            LOG.warn("online-mode=false: входить можно только с этого компьютера (127.0.0.1). Игра с другими — "
                    + "online-mode=true и authlib-injector (docs/SECURITY_REVIEW.md)");
        }
    }

    private static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        if (com.pwp.api.bot.Bots.isBot(p)) return;
        if (OfflineLogin.allowed(p.server.usesAuthentication(), p.connection.getRemoteAddress(), ALLOW_REMOTE)) {
            return;
        }
        LOG.warn(
                "Вход {} с {} отклонён: сервер без проверки аккаунтов (online-mode=false) пускает только с "
                        + "этого компьютера",
                p.getGameProfile().getName(),
                p.connection.getRemoteAddress());
        p.connection.disconnect(Component.translatableWithFallback(
                "pwp_core.offline.remote",
                "Сервер в режиме стенда (без проверки аккаунтов): вход только с компьютера сервера"));
    }
}
