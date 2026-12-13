package com.pwp.coreserver;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.core.CoreApi;
import com.pwp.api.security.LauncherPresence;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.ServerThread;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent;
import net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/**
 * Проверяет баны через core-service и кикает забаненных: раз в 20 с весь онлайн + сразу при входе игрока
 * (страховка от обхода authlib). Тот же ответ core ({@code ban-check}) при {@code anticheat.requireLauncher} несёт
 * состояние сессии лаунчера игрока: без живой сессии — кик с причиной (правило — {@link LauncherPresence}, после
 * отсрочки входа). Болванчики не проверяются.
 */
public class BanEnforcer {

    private static final int POLL_INTERVAL_TICKS = 400; // 20 секунд
    private int ticks;
    /** Когда игрок вошёл (тики сервера): отсрочка кика «нет лаунчера». */
    private final Map<String, Long> joinedAt = new ConcurrentHashMap<>();

    public BanEnforcer() {
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (++ticks < POLL_INTERVAL_TICKS) return;
        ticks = 0;
        MinecraftServer server = event.getServer();
        if (server == null || server.getPlayerList().getPlayers().isEmpty()) return;
        List<PlayerRef> players = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (com.pwp.api.bot.Bots.isBot(p)) continue;
            players.add(new PlayerRef(p.getStringUUID(), p.getGameProfile().getName(), safeIp(p)));
        }
        if (players.isEmpty()) return; // на сервере одни болванчики — спрашивать не о ком
        ServerThread.thenOnServer(fetch(players), server, answer -> {
            kickAll(server, answer);
            syncMutes(players, answer);
        });
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerLoggedInEvent event) {
        if (event.getEntity().level().isClientSide) return;
        ServerPlayer player = (ServerPlayer) event.getEntity();
        // болванчик не должен попасть в БД игроков
        if (com.pwp.api.bot.Bots.isBot(player)) return;
        MinecraftServer server = player.server;
        joinedAt.put(player.getStringUUID(), GameClock.serverTicks(server));
        List<PlayerRef> one = new ArrayList<>();
        one.add(new PlayerRef(player.getStringUUID(), player.getGameProfile().getName(), safeIp(player)));
        ServerThread.thenOnServer(fetch(one), server, answer -> {
            kickAll(server, answer);
            syncMutes(one, answer); // мут чата с другого сервера или до перезапуска — сразу при входе
        });
        // ник в БД = ник в игре (профиль, лидеры, сайт); ответ не нужен, сбой — в лог CoreApi
        CoreApi.registerPlayer(player.getStringUUID(), player.getGameProfile().getName());
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
        joinedAt.remove(event.getEntity().getStringUUID());
    }

    private static java.util.concurrent.CompletableFuture<Answer> fetch(List<PlayerRef> players) {
        JsonArray arr = new JsonArray();
        for (PlayerRef ref : players) {
            JsonObject o = new JsonObject();
            o.addProperty("uuid", ref.uuid);
            o.addProperty("nickname", ref.name);
            o.addProperty("ip", ref.ip != null ? ref.ip : "");
            arr.add(o);
        }
        return CoreApi.checkBans(arr).thenApply(BanEnforcer::parse);
    }

    /** Разбор ответа core: баны и (если core требует лаунчер) состояние сессий; новые поля необязательны. */
    private static Answer parse(JsonObject resp) {
        Answer a = new Answer();
        try {
            if (resp == null || !resp.has("data") || !resp.get("data").isJsonObject()) return a;
            JsonObject data = resp.getAsJsonObject("data");
            if (data.has("kicks") && data.get("kicks").isJsonArray()) {
                for (JsonElement e : data.get("kicks").getAsJsonArray()) {
                    JsonObject k = e.getAsJsonObject();
                    if (!k.has("uuid") || k.get("uuid").isJsonNull()) continue;
                    String reason = k.has("reason") && !k.get("reason").isJsonNull()
                            ? k.get("reason").getAsString()
                            : "";
                    a.bans.put(k.get("uuid").getAsString(), reason);
                }
            }
            // муты чата (волна 3); старый core поля не шлёт — тогда муты не трогаем
            if (data.has("mutes") && data.get("mutes").isJsonArray()) {
                a.hasMutes = true;
                for (JsonElement e : data.get("mutes").getAsJsonArray()) {
                    JsonObject m = e.getAsJsonObject();
                    if (!m.has("uuid") || !m.has("until")) continue;
                    try {
                        a.mutes.put(
                                java.util.UUID.fromString(m.get("uuid").getAsString()),
                                m.get("until").getAsLong());
                    } catch (IllegalArgumentException ex) {
                        CoreServerMod.log.warn("ban-check: битый uuid мута {}", m.get("uuid"));
                    }
                }
            }
            a.requireLauncher = data.has("requireLauncher")
                    && data.get("requireLauncher").isJsonPrimitive()
                    && data.get("requireLauncher").getAsBoolean();
            if (a.requireLauncher
                    && data.has("launcher")
                    && data.get("launcher").isJsonArray()) {
                for (JsonElement e : data.get("launcher").getAsJsonArray()) {
                    JsonObject s = e.getAsJsonObject();
                    if (!s.has("uuid") || !s.has("state")) continue;
                    LauncherPresence.State st =
                            LauncherPresence.State.parse(s.get("state").getAsString());
                    if (st != null) a.launcher.put(s.get("uuid").getAsString(), st);
                }
            }
        } catch (RuntimeException e) {
            CoreServerMod.log.warn("ban-check: не удалось разобрать ответ", e);
        }
        return a;
    }

    private void kickAll(MinecraftServer server, Answer answer) {
        long now = GameClock.serverTicks(server);
        // по копии: disconnect на серверном потоке сразу убирает игрока из списка
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (com.pwp.api.bot.Bots.isBot(p)) continue;
            String uuid = p.getStringUUID();
            String ban = answer.bans.get(uuid);
            if (ban != null) {
                p.connection.disconnect(
                        ban.isEmpty()
                                ? Component.translatable("pwp_core.ban.kicked_no_reason")
                                        .withStyle(net.minecraft.ChatFormatting.RED)
                                : Component.translatable("pwp_core.ban.kicked", ban)
                                        .withStyle(net.minecraft.ChatFormatting.RED));
                CoreServerMod.log.info(
                        "Kicked banned player {}: {}", p.getGameProfile().getName(), ban);
                continue;
            }
            LauncherPresence.State state = answer.launcher.get(uuid);
            // вход не записан (мод поднялся позже) — отсрочка с этой минуты
            long joined = joinedAt.computeIfAbsent(uuid, k -> now);
            long msSinceJoin = (now - joined) * 50L;
            if (!LauncherPresence.shouldKick(answer.requireLauncher, state, msSinceJoin)) continue;
            p.connection.disconnect(Component.translatable("pwp_core.launcher.kick." + state.code())
                    .withStyle(net.minecraft.ChatFormatting.RED));
            CoreServerMod.log.info(
                    "Кик без лаунчера {}: сессия лаунчера — {}",
                    p.getGameProfile().getName(),
                    state.code());
        }
    }

    private static String safeIp(ServerPlayer p) {
        try {
            return p.getIpAddress();
        } catch (RuntimeException e) {
            CoreServerMod.log.warn(
                    "Не удалось получить IP игрока {}", p.getGameProfile().getName(), e);
            return null;
        }
    }

    private static class PlayerRef {
        final String uuid;
        final String name;
        final String ip;

        PlayerRef(String uuid, String name, String ip) {
            this.uuid = uuid;
            this.name = name;
            this.ip = ip;
        }
    }

    /** Ответ ban-check: uuid → причина бана; требуется ли лаунчер и состояние сессии по uuid. */
    /** Муты чата опрошенных — как в core (волна 3). */
    private static void syncMutes(List<PlayerRef> polled, Answer answer) {
        if (!answer.hasMutes) return;
        List<java.util.UUID> ids = new ArrayList<>();
        for (PlayerRef r : polled) {
            try {
                ids.add(java.util.UUID.fromString(r.uuid));
            } catch (IllegalArgumentException e) {
                CoreServerMod.log.warn("ban-check: битый uuid {}", r.uuid);
            }
        }
        com.pwp.coreserver.community.ChatGuard.syncFromCore(ids, answer.mutes);
    }

    private static class Answer {
        final Map<java.util.UUID, Long> mutes = new HashMap<>();
        boolean hasMutes;
        final Map<String, String> bans = new HashMap<>();
        final Map<String, LauncherPresence.State> launcher = new HashMap<>();
        boolean requireLauncher;
    }
}
