package com.pigeostudios.pwp.warfare.bots;

import com.pwp.api.bot.Bots;
import com.pwp.lobby.ServerManager;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Перемещение болванчиков между лобби и матчем ({@link BotHandoff}). Лобби: заявки на переброс (их ставит
 * {@code MatchAllocator} там, где человеку ушёл бы пакет подключения, — и после очереди тоже) → бот уходит из лобби,
 * в папке матча появляется файл. Матч: читает файл и заводит столько же ботов; останавливаясь, пишет файл обратно.
 */
final class BotTravel {
    private static final Logger LOG = LoggerFactory.getLogger(BotTravel.class);
    /** Лежит в папке матча: кого прислали из лобби. */
    private static final String INBOX = "pwp_bots_in.json";
    /** Лежит в папке лобби: кто вернулся с матча. */
    private static final String BACK = "pwp_bots_back.json";
    /** Столько без единого человека в лобби — боты убираются, чтобы не гонять матчи вхолостую. */
    private static final long LONELY_TICKS = 30 * 60 * 20;

    /** Лобби: serverId → имена ботов, ещё не записанных в папку этого матча. */
    private static final Map<Integer, List<String>> OUTGOING = new LinkedHashMap<>();
    /** Матч: куда писать возвращающихся; null — ботов из лобби не было. */
    private static Path returnFile;

    private static long lastHumanTick;

    private BotTravel() {}

    static void tick(MinecraftServer server, boolean lobby, long ticks) {
        if (lobby) takeTransfers(server);
        if (ticks % 20 != 0) return;
        if (lobby) lobbyTick(server, ticks);
        else matchTick(server);
    }

    /** Ушедшие на матч: из лобби их убрать (не внутри обхода игроков, где заявка появилась). */
    private static void takeTransfers(MinecraftServer server) {
        for (Bots.Transfer transfer : Bots.takeTransfers()) {
            ServerPlayer bot = server.getPlayerList().getPlayer(transfer.bot());
            if (bot == null || !Bots.isBot(bot)) continue;
            String name = bot.getScoreboardName();
            BotService.kick(bot);
            OUTGOING.computeIfAbsent(transfer.serverId(), k -> new ArrayList<>())
                    .add(name);
        }
    }

    private static void lobbyTick(MinecraftServer server, long ticks) {
        var it = OUTGOING.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            Path dir = ServerManager.getServerDirectory(entry.getKey());
            if (dir == null) {
                // матч пропал раньше, чем боты «дошли», — они снова в лобби
                BotService.enqueue(server, entry.getValue().size(), "AUTO", false, entry.getValue());
                it.remove();
                continue;
            }
            Path inbox = dir.resolve(INBOX);
            // прежнюю партию матч ещё не прочитал — подождать, чтобы не затереть
            if (Files.exists(inbox)) continue;
            var s = BotService.settings();
            String back = Path.of(BACK).toAbsolutePath().toString();
            BotHandoff handoff = handoff(entry.getValue().size(), entry.getValue(), s, back);
            if (write(inbox, handoff)) {
                LOG.info("Болванчики: {} → матч {}", handoff.count(), entry.getKey());
                it.remove();
            }
        }
        BotHandoff back = take(Path.of(BACK));
        if (back != null) {
            apply(back);
            int added = BotService.enqueue(server, back.count(), "AUTO", false, back.namesOrEmpty());
            LOG.info("Болванчики: вернулись с матча {} (в лобби {})", back.count(), added);
            lastHumanTick = ticks;
        }
        if (Bots.realCount(server) > 0 || BotService.BRAINS.isEmpty()) {
            lastHumanTick = ticks;
        } else if (ticks - lastHumanTick > LONELY_TICKS) {
            LOG.info("Болванчики: людей в лобби нет {} мин — убраны", LONELY_TICKS / 1200);
            BotService.remove(server, 0);
        }
    }

    private static void matchTick(MinecraftServer server) {
        Path inbox = Path.of(INBOX);
        if (!Files.exists(inbox)) return;
        var level = server.overworld();
        // карта ещё не настроена — прочитаем позже, когда ботам будет куда встать
        if (!com.pigeostudios.pwp.warfare.staging.StagingService.matchConfigured(
                level, com.pigeostudios.pwp.warfare.world.WarfareWorldData.get(level))) {
            return;
        }
        BotHandoff handoff = take(inbox);
        if (handoff == null) return;
        apply(handoff);
        returnFile = Path.of(handoff.back());
        int added = BotService.enqueue(server, handoff.count(), "AUTO", true, handoff.namesOrEmpty());
        LOG.info("Болванчики: из лобби {} (на матче появятся {})", handoff.count(), added);
    }

    private static BotHandoff handoff(int count, List<String> names, BotService.Settings s, String back) {
        return new BotHandoff(
                count,
                s.blue().id(),
                s.red().id(),
                s.squads(),
                s.respawn(),
                s.slots(),
                s.chaos(),
                s.look(),
                s.fire().id(),
                s.saveStats(),
                back,
                s.partyBots(),
                List.copyOf(names));
    }

    private static void apply(BotHandoff h) {
        BotService.apply(new BotService.Settings(
                BotBehavior.byId(h.blue()),
                BotBehavior.byId(h.red()),
                h.squads(),
                h.respawn(),
                h.slots(),
                h.chaos(),
                h.look(),
                BotFire.byId(h.fire()),
                h.saveStats(),
                h.partyBots(),
                BotService.settings().follow()));
    }

    /** Матч останавливается: {@code count} ботов (с прежними именами) — обратно в лобби. */
    static void sendBack(int count, List<String> names, BotService.Settings s) {
        if (returnFile == null || count <= 0) return;
        write(returnFile, handoff(count, names, s, returnFile.toString()));
    }

    /** Админ убрал всех: и тех, кто в пути или должен вернуться. true — было кого забывать. */
    static boolean forget() {
        boolean any = !OUTGOING.isEmpty() || returnFile != null;
        OUTGOING.clear();
        returnFile = null;
        return any;
    }

    static void reset() {
        OUTGOING.clear();
        returnFile = null;
        lastHumanTick = 0;
    }

    static void onStarted(boolean lobby) {
        // заявка о возвращении из прошлого запуска лобби никому не нужна
        if (lobby) delete(Path.of(BACK));
    }

    private static boolean write(Path file, BotHandoff handoff) {
        try {
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, handoff.toJson());
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOG.warn("Болванчики: не записан {}", file, e);
            return false;
        }
    }

    /** Прочитать и удалить; null — файла нет или он битый. */
    private static BotHandoff take(Path file) {
        if (!Files.exists(file)) return null;
        try {
            String json = Files.readString(file);
            delete(file);
            BotHandoff handoff = BotHandoff.parse(json);
            if (handoff == null) LOG.warn("Болванчики: непонятный файл {}", file);
            return handoff;
        } catch (IOException e) {
            LOG.warn("Болванчики: не прочитан {}", file, e);
            return null;
        }
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            LOG.warn("Болванчики: не удалён {}", file, e);
        }
    }
}
