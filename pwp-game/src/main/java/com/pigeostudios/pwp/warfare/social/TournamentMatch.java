package com.pigeostudios.pwp.warfare.social;

import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pwp.api.bot.Bots;
import com.pwp.api.core.CoreApi;
import com.pwp.api.lobby.MatchHandoff;
import com.pwp.api.security.AccessLevel;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.social.TournamentRoster;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Турнирный матч на матч-сервере ({@code docs/SOCIAL_PLAN.md} §3.4). Лобби кладёт {@link MatchHandoff#ROSTER_FILE}
 * ({@link TournamentRoster}): здесь пускают только составы пары и судей (MODERATOR+, без команды — наблюдают),
 * игрока ставят в его команду сразу при входе (выбрать другую нельзя, баланс не действует — составы заданы сеткой),
 * а по итогу боя победитель уходит в core ({@code /api/v1/tournaments/result}). Нет файла — обычный матч.
 */
public final class TournamentMatch {
    private static final Logger LOG = LoggerFactory.getLogger(TournamentMatch.class);
    private static final Path FILE = Path.of(MatchHandoff.ROSTER_FILE);
    /** Через сколько тиков после входа ставить в команду (мир и данные игрока уже на месте). */
    private static final int ASSIGN_DELAY_TICKS = 20;

    private static volatile TournamentRoster roster;
    private static long modified = -1;
    private static boolean reported;
    private static final Map<UUID, Integer> PENDING = new ConcurrentHashMap<>();

    private TournamentMatch() {}

    public static void register() {
        MinecraftForge.EVENT_BUS.register(TournamentMatch.class);
    }

    /** Этот матч — турнирный. */
    public static boolean active() {
        reload();
        return roster != null;
    }

    /** Команда игрока по составу ({@code BLUE}/{@code RED}) или null — не в составе. */
    public static String teamOf(ServerPlayer p) {
        TournamentRoster r = roster;
        return r == null ? null : r.teamOf(p.getStringUUID());
    }

    private static void reload() {
        try {
            if (!Files.isRegularFile(FILE)) {
                roster = null;
                modified = 0;
                return;
            }
            long m = Files.getLastModifiedTime(FILE).toMillis();
            if (m == modified) return;
            TournamentRoster r =
                    TournamentRoster.fromJson(JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8))
                            .getAsJsonObject());
            if (r == null) LOG.warn("[Tournament] {} битый — матч идёт как обычный", FILE);
            roster = r;
            modified = m;
        } catch (Exception e) {
            com.pwp.api.util.LogOnce.warn(LOG, "tournament-roster-read", "[Tournament] cannot read " + FILE, e);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || !active()) return;
        TournamentRoster r = roster;
        String team = r.teamOf(p.getStringUUID());
        if (team == null) {
            if (Bots.isBot(p) || !PwpPermissions.has(p, AccessLevel.MODERATOR)) {
                // кик — на следующем тике: в событии входа соединение ещё достраивается
                Component reason = Component.translatable("pwpwarfare.tournament.kick", r.title());
                p.server.execute(() -> p.connection.disconnect(reason));
                return;
            }
            p.sendSystemMessage(Component.translatable("pwpwarfare.tournament.judge_hint", r.title())
                    .withStyle(ChatFormatting.GOLD));
            return;
        }
        PENDING.put(p.getUUID(), ASSIGN_DELAY_TICKS);
        TournamentRoster.Side side = TournamentRoster.BLUE.equals(team) ? r.blue() : r.red();
        TournamentRoster.Side enemy = TournamentRoster.BLUE.equals(team) ? r.red() : r.blue();
        p.sendSystemMessage(
                Component.translatable("pwpwarfare.tournament.welcome", r.title(), side.name(), enemy.name())
                        .withStyle(ChatFormatting.GOLD));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        PENDING.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || PENDING.isEmpty()) return;
        MinecraftServer server = e.getServer();
        for (Map.Entry<UUID, Integer> en : PENDING.entrySet()) {
            int left = en.getValue() - 1;
            if (left > 0) {
                en.setValue(left);
                continue;
            }
            PENDING.remove(en.getKey());
            ServerPlayer p = server.getPlayerList().getPlayer(en.getKey());
            String team = p == null ? null : teamOf(p);
            if (team != null && !team.equalsIgnoreCase(StagingService.teamOf(p))) StagingService.selectTeam(p, team);
        }
    }

    /** Конец боя ({@code executeVictory}): победитель — в core, один раз. */
    public static void onVictory(MinecraftServer server, boolean blueWon) {
        TournamentRoster r = roster;
        if (r == null || reported) return;
        reported = true;
        long winner = r.winnerId(blueWon);
        String name = blueWon ? r.blue().name() : r.red().name();
        Component line = Component.translatable("pwpwarfare.tournament.result", r.title(), name)
                .withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(line);
        if (!CoreApi.isConfigured()) {
            LOG.warn(
                    "[Tournament] core не настроен — итог турнира {} матча {} не отправлен",
                    r.tournamentId(),
                    r.match());
            return;
        }
        // итог турнира — единственный раз за матч: при обрыве повторяем (до 60 с, экран итогов дольше не живёт)
        java.util.concurrent.CompletableFuture.supplyAsync(() -> new CoreApi.Retry(60_000)
                        .await(() -> CoreApi.tournamentResult(r.tournamentId(), r.match(), winner, "server")))
                .whenComplete((resp, ex) -> {
                    if (ex != null || !CoreApi.isSuccess(resp)) {
                        LOG.warn(
                                "[Tournament] итог турнира {} матча {} не принят: {}",
                                r.tournamentId(),
                                r.match(),
                                ex != null ? ex.getMessage() : resp);
                    } else {
                        LOG.info(
                                "[Tournament] итог турнира {} матча {}: победила {}",
                                r.tournamentId(),
                                r.match(),
                                name);
                    }
                });
    }
}
