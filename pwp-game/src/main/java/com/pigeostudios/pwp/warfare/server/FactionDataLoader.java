package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.kit.FactionDataCache;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRespawnRequest;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.lobby.MatchLaunch;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.Backoff;
import com.pwp.api.util.LogOnce;
import com.pwp.api.util.ServerThread;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Асинхронная загрузка китов и пулов техники фракций из core-service на старте матча.
 *
 * <p>Пока киты команды не загружены, деплой игроков этой команды ждёт: запрос запоминается,
 * игрок видит «Загрузка китов…», после загрузки запрос выполняется автоматически. Ошибка
 * загрузки (core-service недоступен) логируется, попытка повторяется через {@link #RETRY_TICKS}.
 *
 * <p>Запас на отказ core ({@link FactionDataCache}): каждый удачный ответ пишется в папку запаса
 * ({@link #cacheDir}: общая {@code config/pwp-cache/} лобби, переживает матчи; атомарно: временный файл + перенос); не ответил core, а данных ещё нет — применяется последний запас (WARN в лог,
 * строка персоналу в сети), повторы к core идут дальше, и свежий ответ заменяет запас.
 *
 * <p>Если загрузка не запускалась (лобби, мир без core-service) — киты считаются готовыми
 * (используются NBT-киты мира, как раньше).
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class FactionDataLoader {
    private static final Logger LOG = LoggerFactory.getLogger(FactionDataLoader.class);

    /** Первая пауза между повторами загрузки: 10 с; дальше удваивается (Backoff) до {@link #RETRY_MAX_TICKS}. */
    static final int RETRY_TICKS = 200;
    /** Потолок паузы: 5 мин (core-service выключен на тест-стенде — не спамить лог и сеть). */
    static final int RETRY_MAX_TICKS = 6000;

    public enum Team {
        BLUE,
        RED
    }

    private enum Kind {
        KITS,
        VEHICLES;

        /** Вид в имени файла запаса. */
        String file() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Папка запаса данных фракций (в папке сервера). */
    private static final String CACHE_DIR = "pwp-cache";

    /** Состояние загрузки одного ресурса одной команды (главный поток). */
    private static final class Slot {
        final String faction;
        boolean ready;
        boolean inFlight;
        long nextAttemptTick;
        int attempts;
        /** Применён запас из файла (core не ответил): данные есть, повторы к core идут. */
        boolean fromCache;
        /** Когда сохранён применённый запас (мс). */
        long cachedAt;
        /** Запас уже читали за этот матч: нет файла или испорчен — не перечитывать на каждом повторе. */
        boolean cacheTried;

        Slot(String faction) {
            this.faction = faction;
        }
    }

    private static final Map<Team, Map<Kind, Slot>> SLOTS = new EnumMap<>(Team.class);
    /** Отложенные деплои: игрок → снимок состояния в момент отложения. */
    private static final Map<UUID, DeferredDeploy> PENDING_DEPLOYS = new LinkedHashMap<>();
    /** Когда (тик сервера) игрок встал в ожидание китов — дольше {@link #DEPLOY_WAIT_TICKS} не держим. */
    private static final Map<UUID, Long> PENDING_SINCE = new java.util.HashMap<>();
    /** Задеплоены без кита (core не ответил) — кит выдать, когда киты команды загрузятся. */
    private static final java.util.Set<UUID> KIT_LATER = new java.util.HashSet<>();
    /**
     * Сколько ждать китов перед деплоем без них: раньше ожидание было бессрочным, и при недоступном core игрок
     * оставался там, куда его поставил ванильный респавн (точка мира 0 0).
     */
    static final long DEPLOY_WAIT_TICKS = 200L;

    private static ServerLevel level;

    private FactionDataLoader() {}

    /** Запускает загрузку для обеих команд (вызывается после применения map_config). */
    public static void start(ServerLevel serverLevel, WarfareWorldData data) {
        level = serverLevel;
        SLOTS.clear();
        // Ожидавшие деплоя прошлого матча — деплой не выполнится сам, игрок подтверждает заново
        for (UUID id : PENDING_DEPLOYS.keySet()) {
            ServerPlayer p = serverLevel.getServer().getPlayerList().getPlayer(id);
            if (p != null && !p.hasDisconnected()) {
                p.displayClientMessage(
                        Component.translatable("pwpwarfare.msg.deploy.match_restarted")
                                .withStyle(ChatFormatting.YELLOW),
                        true);
            }
        }
        PENDING_DEPLOYS.clear();
        PENDING_SINCE.clear();
        KIT_LATER.clear();
        put(Team.BLUE, data.match.blueFaction);
        put(Team.RED, data.match.redFaction);
        long now = GameClock.serverTicks(serverLevel.getServer());
        SLOTS.values().forEach(m -> m.values().forEach(s -> s.nextAttemptTick = now));
        tryLoads(serverLevel.getServer());
    }

    private static void put(Team team, String faction) {
        if (faction == null || faction.isEmpty() || faction.equals("none")) return;
        Map<Kind, Slot> m = new EnumMap<>(Kind.class);
        m.put(Kind.KITS, new Slot(faction));
        m.put(Kind.VEHICLES, new Slot(faction));
        SLOTS.put(team, m);
    }

    /** Состояние загрузки для админ-панели: команда → kits/vehicles → {faction, ready, attempts, inFlight}. */
    public static com.google.gson.JsonObject statusJson() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        SLOTS.forEach((team, m) -> {
            com.google.gson.JsonObject t = new com.google.gson.JsonObject();
            m.forEach((kind, s) -> {
                com.google.gson.JsonObject e = new com.google.gson.JsonObject();
                e.addProperty("faction", s.faction);
                e.addProperty("ready", s.ready);
                e.addProperty("attempts", s.attempts);
                e.addProperty("inFlight", s.inFlight);
                e.addProperty("fromCache", s.fromCache);
                if (s.fromCache) e.addProperty("cachedAt", s.cachedAt);
                t.add(kind.name().toLowerCase(java.util.Locale.ROOT), e);
            });
            o.add(team.name(), t);
        });
        return o;
    }

    /** true — киты команды можно использовать (загружены, взяты из запаса или загрузка не требуется). */
    public static boolean kitsReady(String team) {
        Team t = parse(team);
        if (t == null) return true;
        Map<Kind, Slot> m = SLOTS.get(t);
        return m == null || m.get(Kind.KITS).ready || m.get(Kind.KITS).fromCache;
    }

    /**
     * Ставит деплой в очередь до загрузки китов (повторный запрос перезаписывает). Снимок
     * команды/режима/кита сверяется при выполнении — см. {@link DeferredDeploy#cancelReason}.
     */
    public static void deferDeploy(ServerPlayer player, String spawnType) {
        PENDING_DEPLOYS.put(player.getUUID(), snapshot(player, spawnType));
        PENDING_SINCE.putIfAbsent(player.getUUID(), GameClock.serverTicks(player.server));
        player.displayClientMessage(
                Component.translatable("pwpwarfare.msg.deploy.loading_kits").withStyle(ChatFormatting.YELLOW), true);
    }

    /** Отменить ожидание (смена кита/команды). Нет ожидания — ничего не делает. */
    public static void cancelDeploy(ServerPlayer player, String reason) {
        PENDING_SINCE.remove(player.getUUID());
        if (PENDING_DEPLOYS.remove(player.getUUID()) != null) {
            player.displayClientMessage(Component.translatable(reason).withStyle(ChatFormatting.YELLOW), true);
        }
    }

    private static DeferredDeploy snapshot(ServerPlayer player, String spawnType) {
        String kit = WarfareData.of(player).getString(WarfareKeys.PENDING_KIT);
        if (kit.isEmpty()) kit = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
        return new DeferredDeploy(
                spawnType, teamOf(player), player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR, kit);
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SLOTS.isEmpty()) return;
        MinecraftServer server = event.getServer();
        if (GameClock.serverTicks(server) % 20 == 0) {
            tryLoads(server);
            deployOverdue(server);
        }
    }

    /** Ожидавшие китов дольше {@link #DEPLOY_WAIT_TICKS} — деплой на выбранную точку без кита (кит — после загрузки). */
    private static void deployOverdue(MinecraftServer server) {
        long now = GameClock.serverTicks(server);
        var it = PENDING_DEPLOYS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            Long since = PENDING_SINCE.get(e.getKey());
            if (since != null && now - since < DEPLOY_WAIT_TICKS) continue;
            it.remove();
            PENDING_SINCE.remove(e.getKey());
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || p.hasDisconnected()) continue;
            String reason = e.getValue().cancelReason(snapshot(p, e.getValue().spawnType()));
            if (reason != null) {
                p.displayClientMessage(Component.translatable(reason).withStyle(ChatFormatting.YELLOW), true);
                continue;
            }
            KIT_LATER.add(p.getUUID());
            p.displayClientMessage(
                    Component.translatable("pwpwarfare.msg.deploy.kit_later").withStyle(ChatFormatting.YELLOW), true);
            PacketRespawnRequest.process(p, e.getValue().spawnType(), true);
        }
    }

    /**
     * Сервер остановлен (одиночная игра: выход в меню и повторное открытие мира — тот же JVM):
     * статическое состояние не должно пережить сервер — иначе ссылка на выгруженный мир и
     * «готовые» слоты прошлого мира.
     */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        level = null;
        SLOTS.clear();
        PENDING_DEPLOYS.clear();
        PENDING_SINCE.clear();
        KIT_LATER.clear();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        PENDING_DEPLOYS.remove(event.getEntity().getUUID());
        PENDING_SINCE.remove(event.getEntity().getUUID());
        KIT_LATER.remove(event.getEntity().getUUID());
        PacketRespawnRequest.forget(event.getEntity().getUUID());
    }

    private static void tryLoads(MinecraftServer server) {
        if (level == null) return;
        long now = GameClock.serverTicks(server);
        for (Map.Entry<Team, Map<Kind, Slot>> e : SLOTS.entrySet()) {
            for (Map.Entry<Kind, Slot> ks : e.getValue().entrySet()) {
                Slot slot = ks.getValue();
                if (slot.ready || slot.inFlight || now < slot.nextAttemptTick) continue;
                load(server, e.getKey(), ks.getKey(), slot);
            }
        }
    }

    private static void load(MinecraftServer server, Team team, Kind kind, Slot slot) {
        slot.inFlight = true;
        slot.attempts++;
        // Пул техники и дивизии фракции (этап 6 ROADMAP) — одним результатом: техника выставляется сразу по
        // дивизии. Дивизии не загрузились (старый core-service, ошибка) — общий пул, как раньше.
        CompletableFuture<JsonObject> call = kind == Kind.KITS
                ? CoreApi.getFactionKits(slot.faction)
                : CoreApi.getFactionVehicles(slot.faction)
                        .thenCompose(veh -> veh == null
                                ? CompletableFuture.completedFuture(null)
                                : CoreApi.getFactionDivisions(slot.faction).handle((div, err) -> {
                                    if (div != null
                                            && div.has("data")
                                            && div.get("data").isJsonArray()) {
                                        veh.add("divisions", div.getAsJsonArray("data"));
                                    }
                                    return veh;
                                }));
        ServerLevel target = level;
        ServerThread.thenOnServer(call, server, response -> {
            slot.inFlight = false;
            // Матч перезапущен, пока шёл запрос — ответ устарел
            if (SLOTS.get(team) == null || SLOTS.get(team).get(kind) != slot) return;
            FactionDataCache.Choice choice =
                    FactionDataCache.choose(response, slot.fromCache || slot.cacheTried, () -> {
                        slot.cacheTried = true;
                        return readCache(slot.faction, kind);
                    });
            switch (choice.source()) {
                case FRESH -> {
                    apply(target, team, kind, response);
                    boolean wasCache = slot.fromCache;
                    slot.ready = true;
                    slot.fromCache = false;
                    saveCache(slot.faction, kind, response);
                    LOG.info(
                            "{} фракции {} загружены для команды {}: {} шт.",
                            kind,
                            slot.faction,
                            team,
                            response.getAsJsonArray("data").size());
                    if (wasCache) {
                        LOG.info("{} фракции {} ({}): запас заменён свежими данными core", kind, slot.faction, team);
                        notifyStaff(server, Component.translatable("pwpwarfare.msg.faction_cache.fresh", slot.faction));
                    }
                    if (kind == Kind.KITS) flushDeploys(server, team);
                }
                case CACHE -> {
                    retryLater(server, team, kind, slot);
                    if (!applyCache(server, target, team, kind, slot, choice.entry())) return;
                    if (kind == Kind.KITS) flushDeploys(server, team);
                }
                case KEEP, NONE -> retryLater(server, team, kind, slot);
            }
        });
    }

    /** Применить ответ core (свежий или запас) к миру матча и разослать клиентам. */
    private static void apply(ServerLevel target, Team team, Kind kind, JsonObject response) {
        WarfareWorldData current = WarfareWorldData.get(target);
        if (kind == Kind.KITS) {
            current.loadKitsFromApi(team.name(), response);
        } else {
            current.loadFactionVehiclesFromApi(team.name(), response);
            current.applyDivisions(
                    team.name(),
                    response.has("divisions") && response.get("divisions").isJsonArray()
                            ? response.getAsJsonArray("divisions")
                            : new com.google.gson.JsonArray());
            // пул пришёл (в т.ч. после смены фракции в F6 посреди ожидания или боя) — разложить площадки
            // заново: раскладка ожидания делается раз за матч и осталась бы по старой фракции. Стоящая
            // техника доживает; площадка с той же машиной таймер не сбрасывает (applyConfigVehicleSpawner).
            if (com.pwp.api.match.GameModes.orAas(current.match.gameMode).vehicles()) {
                current.fillVehicleSpawnersFromFactionDefaults(target);
            }
        }
        current.setDirty();
        PacketHandler.sendToAllClients(target, current);
    }

    /** Core не ответил — следующая попытка по Backoff (громко в лог — только на попытках 1, 2, 4, 8…). */
    private static void retryLater(MinecraftServer server, Team team, Kind kind, Slot slot) {
        long delay = Backoff.delay(slot.attempts, RETRY_TICKS, RETRY_MAX_TICKS);
        slot.nextAttemptTick = GameClock.serverTicks(server) + delay;
        // громко — только на попытках 1, 2, 4, 8…; остальные — debug (раньше ERROR каждые 10 с)
        if (Backoff.loud(slot.attempts)) {
            LOG.warn(
                    "{} фракции {} ({}) не загружены из core-service (попытка {}{}), повтор через {} с",
                    kind,
                    slot.faction,
                    team,
                    slot.attempts,
                    slot.fromCache ? ", работаем на запасе" : "",
                    delay / 20);
        } else {
            LOG.debug("{} фракции {} ({}): попытка {} неудачна", kind, slot.faction, team, slot.attempts);
        }
    }

    /** Применить запас; испорченный (не разобрался миром) — WARN, работаем без него. true — применён. */
    private static boolean applyCache(
            MinecraftServer server, ServerLevel target, Team team, Kind kind, Slot slot, FactionDataCache.Entry entry) {
        String date = FactionDataCache.dateText(entry.savedAt(), ZoneId.systemDefault());
        try {
            apply(target, team, kind, entry.response());
        } catch (RuntimeException e) {
            LOG.warn("{} фракции {} ({}): запас от {} не применён — ждём core", kind, slot.faction, team, date, e);
            return false;
        }
        slot.fromCache = true;
        slot.cachedAt = entry.savedAt();
        LOG.warn(
                "{} фракции {} ({}): core-service недоступен — взяты из запаса от {} ({} шт.), повторы к core идут",
                kind,
                slot.faction,
                team,
                date,
                entry.response().getAsJsonArray("data").size());
        notifyStaff(server, Component.translatable("pwpwarfare.msg.faction_cache." + kind.file(), slot.faction, date));
        return true;
    }

    /** Строка всем модераторам на сервере (боты — мимо). */
    private static void notifyStaff(MinecraftServer server, Component msg) {
        Component line = msg.copy().withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Bots.isBot(p) || !PwpPermissions.has(p, AccessLevel.MODERATOR)) continue;
            p.sendSystemMessage(line);
        }
    }

    private static Path cacheFile(String faction, Kind kind) {
        return cacheDir().resolve(FactionDataCache.fileName(faction, kind.file()));
    }

    /**
     * Папка запаса: общая папка лобби из {@link MatchLaunch#FACTION_CACHE_ENV} (папка матча удаляется после матча —
     * запас в ней не дожил бы до следующего), иначе {@code config/pwp-cache} этого сервера.
     */
    private static Path cacheDir() {
        String shared = System.getenv(MatchLaunch.FACTION_CACHE_ENV);
        if (shared != null && !shared.isBlank()) {
            try {
                return Paths.get(shared.trim());
            } catch (InvalidPathException e) {
                LogOnce.warn(
                        LOG,
                        "faction-cache-env",
                        "Запас данных фракций: неверный путь в " + MatchLaunch.FACTION_CACHE_ENV + " — беру config",
                        e);
            }
        }
        return FMLPaths.CONFIGDIR.get().resolve(CACHE_DIR);
    }

    /** Запас с диска (главный поток, разово при отказе core); нет файла или он испорчен — null (испорчен — WARN). */
    private static FactionDataCache.Entry readCache(String faction, Kind kind) {
        Path f = cacheFile(faction, kind);
        if (!Files.isRegularFile(f)) return null;
        try {
            return FactionDataCache.read(Files.readString(f, StandardCharsets.UTF_8), faction, kind.file());
        } catch (IOException e) {
            LOG.warn("Запас {} фракции {}: не прочитан {}", kind, faction, f, e);
        } catch (IllegalArgumentException e) {
            LOG.warn("Запас {} фракции {}: файл {} испорчен ({}) — не используется", kind, faction, f, e.getMessage());
        }
        return null;
    }

    /**
     * Сохранить удачный ответ core в запас. Текст собирается здесь (ответ — изменяемый JsonObject), пишется в фоне:
     * во временный файл рядом и переносом поверх — при сбое посреди записи старый запас цел.
     */
    private static void saveCache(String faction, Kind kind, JsonObject response) {
        // пул техники без дивизий — запрос дивизий к core не удался: хороший запас с дивизиями им не перетирать
        boolean noDivisions = kind == Kind.VEHICLES && !hasDivisions(response);
        String text = FactionDataCache.write(faction, kind.file(), response, System.currentTimeMillis());
        Path f = cacheFile(faction, kind);
        Util.ioPool().execute(() -> {
            if (noDivisions && cachedWithDivisions(f, faction, kind)) {
                LOG.info(
                        "Запас {} фракции {}: ответ core без дивизий — прежний запас с дивизиями оставлен",
                        kind,
                        faction);
                return;
            }
            writeAtomically(f, text);
        });
    }

    private static boolean hasDivisions(JsonObject response) {
        return response.has("divisions") && response.get("divisions").isJsonArray();
    }

    /** Лежащий запас годен и с дивизиями (фон, перед перезаписью). Нет файла или испорчен — false. */
    private static boolean cachedWithDivisions(Path f, String faction, Kind kind) {
        if (!Files.isRegularFile(f)) return false;
        try {
            return hasDivisions(FactionDataCache.read(Files.readString(f, StandardCharsets.UTF_8), faction, kind.file())
                    .response());
        } catch (IOException | IllegalArgumentException e) {
            LOG.debug("Запас {}: прежний файл не прочитан — перезаписываю", f, e);
            return false;
        }
    }

    private static void writeAtomically(Path f, String text) {
        Path tmp = null;
        try {
            Files.createDirectories(f.getParent());
            tmp = Files.createTempFile(f.getParent(), f.getFileName().toString(), ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                LOG.debug("Запас {}: атомарный перенос не поддержан — обычный", f, e);
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
            tmp = null;
        } catch (IOException | RuntimeException e) {
            LOG.warn("Запас данных фракции не записан: {}", f, e);
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException e) {
                    LOG.warn("Не удалён временный файл запаса {}", tmp, e);
                }
            }
        }
    }

    /**
     * Выполняет отложенные деплои игроков команды, чьи киты только что загрузились. Игрок
     * ищется заново по UUID (офлайн — пропуск), состояние сверяется со снимком; сам спавн идёт
     * обычным путём {@link PacketRespawnRequest#process} — лимиты ролей/FIRE_SUPPORT и нок
     * проверяются там заново, кит берётся текущий.
     */
    private static void flushDeploys(MinecraftServer server, Team team) {
        // задеплоенные без кита — выдать кит сейчас
        for (var kit = KIT_LATER.iterator(); kit.hasNext(); ) {
            ServerPlayer p = server.getPlayerList().getPlayer(kit.next());
            if (p == null || p.hasDisconnected()) {
                kit.remove();
                continue;
            }
            if (parse(teamOf(p)) != team) continue;
            kit.remove();
            if (p.isAlive() && !p.isSpectator())
                ResupplyHandler.applyKitOnSpawn(p, WarfareWorldData.get(p.serverLevel()));
        }
        var it = PENDING_DEPLOYS.entrySet().iterator();
        while (it.hasNext()) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || p.hasDisconnected()) {
                it.remove();
                continue;
            }
            DeferredDeploy waiting = e.getValue();
            if (parse(waiting.team()) != team) continue;
            it.remove();
            PENDING_SINCE.remove(e.getKey());
            String reason = waiting.cancelReason(snapshot(p, waiting.spawnType()));
            if (reason != null) {
                p.displayClientMessage(Component.translatable(reason).withStyle(ChatFormatting.YELLOW), true);
                continue;
            }
            PacketRespawnRequest.process(p, waiting.spawnType());
        }
    }

    /** Команда игрока в формате BLUE/RED/NEUTRAL (как в PacketRespawnRequest). */
    public static String teamOf(ServerPlayer player) {
        return com.pigeostudios.pwp.warfare.util.Teams.orNeutral(player);
    }

    private static Team parse(String team) {
        if ("BLUE".equalsIgnoreCase(team)) return Team.BLUE;
        if ("RED".equalsIgnoreCase(team)) return Team.RED;
        return null;
    }
}
