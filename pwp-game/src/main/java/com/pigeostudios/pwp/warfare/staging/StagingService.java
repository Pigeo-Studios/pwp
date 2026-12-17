package com.pigeostudios.pwp.warfare.staging;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.match.TeamBalance;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.server.FactionDataLoader;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.network.PacketDistributor;

/**
 * Стейджинг «как в Squad» (этап 4): фаза ожидания перед GO. Команда при входе (меньшая), выбор/смена
 * команды с ответом клиенту, кит сразу при выборе роли в мейне, «ВЗЯТЬ СНАРЯЖЕНИЕ» живым в своём
 * мейне, техника в мейне с начала ожидания, удержание техники с игроками в мейне до GO.
 * Состояние — только {@link WarfareWorldData}/{@link WarfareData}; время — {@link GameClock}.
 */
public final class StagingService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(StagingService.class);

    /** Кулдаун «взять снаряжение» = кулдаун главного склада (InteractionEvents). */
    public static final long TAKE_KIT_COOLDOWN_TICKS = 1200L;

    // ключи ответа на выбор команды (lang pwpwarfare.team.result.*)
    public static final String RESULT_JOINED = "pwpwarfare.team.result.joined";

    /** Игрок → когда сменил команду в идущем бою (realMillis) — кулдаун {@link TeamBalance#SWITCH_COOLDOWN_SECONDS}. */
    private static final java.util.Map<java.util.UUID, Long> LAST_SWITCH =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Техника стейджинга выставлена в этом матче (память; на GO — выставить, если не успели). */
    private static boolean vehiclesFilled;

    /** Последняя позиция техники внутри своего мейна (для возврата при попытке выехать до GO). */
    private static final Map<UUID, Vec3> lastInside = new HashMap<>();

    private StagingService() {}

    /** Фаза до GO, когда игроки уже в мейне: ожидание или обратный отсчёт. */
    public static boolean isStaging(WarfareWorldData data) {
        return !data.match.isGameStarted && (data.match.waitingActive || data.match.countdownActive);
    }

    public static String teamOf(ServerPlayer p) {
        return com.pigeostudios.pwp.warfare.util.Teams.of(p);
    }

    /** Игрок внутри мейн-зоны СВОЕЙ команды. */
    public static boolean inOwnMain(ServerPlayer p, WarfareWorldData data) {
        String team = teamOf(p);
        if (team.isEmpty()) return false;
        for (WarfareWorldData.MainProtectionZone z : data.structures.mainZones) {
            if (z.team.equalsIgnoreCase(team) && z.isInside(p.position())) return true;
        }
        return false;
    }

    private static boolean hasZoneFor(String team, WarfareWorldData data) {
        for (WarfareWorldData.MainProtectionZone z : data.structures.mainZones) {
            if (z.team.equalsIgnoreCase(team)) return true;
        }
        return false;
    }

    private static boolean downed(ServerPlayer p) {
        return WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED);
    }

    // ───────────────────────────── команда ─────────────────────────────

    private static int[] counts(ServerPlayer except) {
        int blue = 0, red = 0;
        for (ServerPlayer p : except.server.getPlayerList().getPlayers()) {
            if (p == except) continue;
            String t = teamOf(p);
            if (TeamBalance.BLUE.equalsIgnoreCase(t)) blue++;
            else if (TeamBalance.RED.equalsIgnoreCase(t)) red++;
        }
        return new int[] {blue, red};
    }

    /** Матч на этом сервере настроен (есть спавн мейна) — иначе (лобби, пустой мир) команду не даём. */
    public static boolean matchConfigured(ServerLevel level, WarfareWorldData data) {
        String dim = level.dimension().location().toString();
        return data.match.blueSpawns.containsKey(dim) || data.match.redSpawns.containsKey(dim);
    }

    /**
     * Выбор команды из экрана/меню K (при входе команду выбирает сам игрок — автоназначения нет). Правило —
     * {@link TeamBalance#check}, как в Squad: без команды — в любой момент, если не переполнено; сменить — до и после
     * старта боя, только в меньшую; в бою после смены — кулдаун 5 мин (креатив — без кулдауна). Возвращает ключ
     * результата; игроку уходит {@link StagingPackets.TeamResult}.
     */
    public static String selectTeam(ServerPlayer player, String requested) {
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        int[] c = counts(player);
        String target = TeamBalance.resolve(requested, c[0], c[1]);
        String current = teamOf(player);
        // истёкшие метки смены — то же, что их отсутствие (switchSecondsLeft = 0): чистим, чтобы карта не росла до
        // рестарта. При выходе не чистим — иначе перезаход снимал бы кулдаун
        long nowMs = com.pwp.api.time.GameClock.realMillis();
        LAST_SWITCH.values().removeIf(t -> TeamBalance.switchSecondsLeft(t, nowMs) == 0);
        int cooldownLeft = player.isCreative()
                ? 0
                : TeamBalance.switchSecondsLeft(
                        LAST_SWITCH.getOrDefault(player.getUUID(), 0L), com.pwp.api.time.GameClock.realMillis());
        TeamBalance.Verdict v = TeamBalance.check(current, target, data.match.isGameStarted, c[0], c[1], cooldownLeft);
        // турнир (docs/SOCIAL_PLAN.md §3.4): команда задана сеткой — без выбора, баланса и кулдауна; вне состава — нет
        if (com.pigeostudios.pwp.warfare.social.TournamentMatch.active()) {
            String forced = com.pigeostudios.pwp.warfare.social.TournamentMatch.teamOf(player);
            if (forced == null) {
                com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.tournament.no_team");
                return "pwpwarfare.tournament.no_team";
            }
            target = forced;
            v = forced.equalsIgnoreCase(current) ? TeamBalance.Verdict.SAME : TeamBalance.Verdict.OK;
            cooldownLeft = 0;
        }
        String result = "pwpwarfare.team.result." + v.name().toLowerCase(java.util.Locale.ROOT);
        // как в Squad: раненый команду не меняет — сначала сдаться или дождаться подъёма (иначе истекал кровью за
        // новую команду, а подъём и волочение прежних союзников продолжались)
        boolean downedDeny = v == TeamBalance.Verdict.OK && downed(player) && !player.isCreative();
        if (downedDeny) {
            result = "pwpwarfare.team.result.downed";
            com.pwp.api.util.PlayerFeedback.deny(player, result);
        }
        // пати (docs/SOCIAL_PLAN.md §1.5): команда пати переполнена — ждать места, баланс не трогаем
        com.pigeostudios.pwp.warfare.social.PartyMatch.clearWait(player);
        if (v == TeamBalance.Verdict.FULL
                && com.pigeostudios.pwp.warfare.social.PartyMatch.maybeWait(player, target, true)) {
            result = "pwpwarfare.party.wait_team";
        }
        if (v == TeamBalance.Verdict.COOLDOWN) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.team.switch_cooldown", cooldownLeft);
        }
        // секунды кулдауна смены клиенту: отказ — сколько осталось, смена в бою — новый полный (меню K покажет причину)
        int cooldownForClient = v == TeamBalance.Verdict.COOLDOWN ? cooldownLeft : 0;
        if (v == TeamBalance.Verdict.OK && !downedDeny) {
            if (TeamBalance.startsCooldown(current, data.match.isGameStarted)) {
                LAST_SWITCH.put(player.getUUID(), com.pwp.api.time.GameClock.realMillis());
                if (!player.isCreative()) cooldownForClient = TeamBalance.SWITCH_COOLDOWN_SECONDS;
            }
            if (!matchConfigured(player.serverLevel(), data)) {
                com.pwp.api.util.LogOnce.warn(
                        LOG,
                        "staging.no_main_spawn",
                        "Выбор команды: у карты нет спавна мейна в "
                                + player.serverLevel().dimension().location()
                                + " (раскладка не применена?)",
                        null);
            }
            leaveForNewTeam(player, data);
            applyTeam(player, data, target);
            result = RESULT_JOINED;
        }
        boolean ok = (v == TeamBalance.Verdict.OK && !downedDeny) || v == TeamBalance.Verdict.SAME;
        String shown = target != null ? target : teamOf(player);
        PacketHandler.INSTANCE.send(
                PacketDistributor.PLAYER.with(() -> player),
                new StagingPackets.TeamResult(ok, result, shown, cooldownForClient));
        if (RESULT_JOINED.equals(result)) {
            player.sendSystemMessage(Component.translatable(result, teamLabel(target, data))
                    .withStyle(TeamBalance.BLUE.equals(target) ? ChatFormatting.BLUE : ChatFormatting.RED));
        }
        return result;
    }

    /**
     * Команда без проверки баланса — только болванчикам по заказу админа («10 синих» должно давать 10 синих).
     * {@code requested}: BLUE, RED или AUTO (в меньшую).
     */
    public static void assignTeam(ServerPlayer player, String requested) {
        int[] c = counts(player);
        String target = TeamBalance.resolve(requested, c[0], c[1]);
        if (target == null || target.equalsIgnoreCase(teamOf(player))) return;
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        leaveForNewTeam(player, data);
        applyTeam(player, data, target);
    }

    /** Смена команды: отряд, роль и снаряжение прежней команды не переезжают. */
    private static void leaveForNewTeam(ServerPlayer player, WarfareWorldData data) {
        com.pigeostudios.pwp.warfare.server.MarkerManager.forgetTeam(player, teamOf(player));
        FactionDataLoader.cancelDeploy(player, "pwpwarfare.msg.deploy.cancel_team");
        SquadActions.leaveCurrentSquad(player, data);
        WarfareData.of(player).putString(WarfareKeys.CURRENT_KIT, "Unassigned");
        WarfareData.of(player).remove(WarfareKeys.PENDING_KIT);
        player.getInventory().clearContent();
        ResupplyHandler.clearCurios(player);
        player.inventoryMenu.broadcastChanges();
        com.pigeostudios.pwp.warfare.events.KitUtil.syncMyKit(player);
    }

    private static Component teamLabel(String team, WarfareWorldData data) {
        String faction = TeamBalance.BLUE.equalsIgnoreCase(team) ? data.match.blueFaction : data.match.redFaction;
        ChatFormatting color = TeamBalance.BLUE.equalsIgnoreCase(team) ? ChatFormatting.BLUE : ChatFormatting.RED;
        if (faction == null || faction.isEmpty() || "none".equals(faction))
            return Component.literal(team).withStyle(color);
        // клиент переводит id фракции (pwp_core.faction.*); нет ключа — id как раньше
        return Component.translatableWithFallback(
                        "pwp_core.faction." + faction.toLowerCase(java.util.Locale.ROOT),
                        faction.replace('_', ' ').toUpperCase(java.util.Locale.ROOT))
                .withStyle(color);
    }

    /** Записать в команду scoreboard, режим, синхронизация и телепорт в мейн (в ожидании — тоже). */
    private static void applyTeam(ServerPlayer player, WarfareWorldData data, String target) {
        data.setDirty();
        Scoreboard scoreboard = player.server.getScoreboard();
        PlayerTeam team = scoreboard.getPlayerTeam(target);
        if (team == null) {
            team = scoreboard.addPlayerTeam(target);
            team.setColor(TeamBalance.BLUE.equals(target) ? ChatFormatting.BLUE : ChatFormatting.RED);
            team.setSeeFriendlyInvisibles(true);
        }
        // врагу ник не показываем никогда (сквозь стены); своим — да (до GO; на GO — с учётом hideNametags)
        if (team.getNameTagVisibility() == PlayerTeam.Visibility.ALWAYS) {
            team.setNameTagVisibility(PlayerTeam.Visibility.HIDE_FOR_OTHER_TEAMS);
        }
        scoreboard.addPlayerToTeam(player.getScoreboardName(), team);
        player.setGameMode(GameType.SURVIVAL);
        PacketHandler.broadcastPlayerSkin(player);
        PacketHandler.sendToAllClients(player.serverLevel(), data);
        // самому игроку — сразу: общий синк склеивается до конца тика (MatchSyncBatch), а TeamResult уходит раньше —
        // экран деплоя строился бы на данных прежней команды (ФОБы новой не видны до обновления экрана)
        com.pigeostudios.pwp.warfare.events.MatchSyncBatch.sendNow(player, data);
        PacketHandler.syncSquadsAll(data.squadRegistry.squads);
        String dim = player.level().dimension().location().toString();
        BlockPos spawn =
                TeamBalance.BLUE.equals(target) ? data.match.blueSpawns.get(dim) : data.match.redSpawns.get(dim);
        if (spawn == null) {
            PlayerFeedback.deny(player, "pwpwarfare.main.no_spawn");
            return;
        }
        if (data.match.isGameStarted || isStaging(data)) {
            player.stopRiding();
            player.teleportTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
            Component msg = isStaging(data) && data.match.waitingActive
                    ? Component.translatable("pwpwarfare.main.arrived_staging", formatTime(data.match.waitingTimer))
                    : Component.translatable("pwpwarfare.main.arrived");
            player.displayClientMessage(msg.copy().withStyle(ChatFormatting.YELLOW), true);
        }
        StagingPackets.sendState(player, data);
        // метки и пути новой команды: на входе без команды их не слали (MarkerManager.syncToPlayer)
        com.pigeostudios.pwp.warfare.server.MarkerManager.syncToPlayer(player);
        com.pigeostudios.pwp.warfare.social.PartyMatch.onTeamJoined(player);
    }

    // ───────────────────────────── кит ─────────────────────────────

    /** Кит сразу при выборе роли (решение 1): в стейджинге, живой, в своём мейне. */
    public static boolean issueOnSelect(ServerPlayer player, WarfareWorldData data) {
        if (!isStaging(data) || player.isSpectator() || !player.isAlive() || downed(player)) return false;
        String team = teamOf(player);
        if (team.isEmpty() || (hasZoneFor(team, data) && !inOwnMain(player, data))) return false;
        ResupplyHandler.tryApplyPendingKit(player, data);
        return true;
    }

    /**
     * «ВЗЯТЬ СНАРЯЖЕНИЕ» (решение 3): живой в своём мейне получает выбранную роль через
     * {@link ResupplyHandler#tryApplyPendingKit}/{@link ResupplyHandler#applyCurrentKit} (проверка —
     * KitAccess внутри). Кулдаун как у склада. Это не деплой — SpawnRules не участвуют.
     */
    public static void takeKit(ServerPlayer player) {
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String err = takeKitDenied(player, data);
        if (err == null) {
            long now = GameClock.worldTicks(player.level());
            long last = WarfareData.of(player).getLong(WarfareKeys.LAST_MAIN_RESUPPLY);
            if (!player.isCreative() && !isStaging(data) && now < last + TAKE_KIT_COOLDOWN_TICKS) {
                player.displayClientMessage(
                        Component.translatable(
                                        "pwpwarfare.take_kit.cooldown", (last + TAKE_KIT_COOLDOWN_TICKS - now) / 20L)
                                .withStyle(ChatFormatting.RED),
                        true);
                return;
            }
            if (WarfareData.of(player).contains(WarfareKeys.PENDING_KIT)) {
                ResupplyHandler.tryApplyPendingKit(player, data);
            } else {
                ResupplyHandler.applyCurrentKit(player, data);
            }
            WarfareData.of(player).putLong(WarfareKeys.LAST_MAIN_RESUPPLY, now);
            player.displayClientMessage(
                    Component.translatable("pwpwarfare.take_kit.done").withStyle(ChatFormatting.GREEN), true);
            return;
        }
        player.displayClientMessage(Component.translatable(err).withStyle(ChatFormatting.RED), true);
    }

    /** null — можно взять кит, иначе lang-ключ причины. */
    static String takeKitDenied(ServerPlayer player, WarfareWorldData data) {
        String team = teamOf(player);
        if (team.isEmpty()) return "pwpwarfare.take_kit.no_team";
        if (player.isSpectator() || !player.isAlive() || downed(player)) return "pwpwarfare.take_kit.dead";
        if (!inOwnMain(player, data)) return "pwpwarfare.take_kit.not_in_main";
        // как в Squad: атакующие экипируются в мейне во время подготовки (их держит MainZoneGuard, огонь в мейне
        // закрыт)
        String pending = WarfareData.of(player).getString(WarfareKeys.PENDING_KIT);
        String current = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
        boolean hasRole = !pending.isEmpty() || (!current.isEmpty() && !"Unassigned".equals(current));
        return hasRole ? null : "pwpwarfare.take_kit.no_role";
    }

    // ───────────────────────────── техника ─────────────────────────────

    /** Начало ожидания: сбросить флаг техники этого матча. */
    public static void onWaitingStart(ServerLevel level, WarfareWorldData data) {
        vehiclesFilled = false;
        lastInside.clear();
        com.pigeostudios.pwp.warfare.server.DivisionVoteService.reset();
        tickVehicles(level, data);
    }

    /** Раз в секунду ожидания: выставить технику, как только пулы фракций загружены (БД асинхронно). */
    public static void tickVehicles(ServerLevel level, WarfareWorldData data) {
        if (vehiclesFilled) return;
        if (!com.pwp.api.match.GameModes.orAas(data.match.gameMode).vehicles()) return; // режим без техники
        if (data.vehicles.blueFactionVehicles.isEmpty() && data.vehicles.redFactionVehicles.isEmpty()) return;
        data.fillVehicleSpawnersFromFactionDefaults(level);
        data.setDirty();
        vehiclesFilled = true;
    }

    /** GO: техника уже стоит с ожидания — повторно не заполняем (только догоняем незагруженные чанки). */
    public static void onGo(ServerLevel level, WarfareWorldData data) {
        com.pigeostudios.pwp.warfare.server.DivisionVoteService.resolveAll(level, data);
        if (!com.pwp.api.match.GameModes.orAas(data.match.gameMode).vehicles()) {
            vehiclesFilled = false;
            lastInside.clear();
            return; // режим без техники
        }
        if (vehiclesFilled) data.retryPendingVehicleSpawners(level);
        else data.fillVehicleSpawnersFromFactionDefaults(level);
        vehiclesFilled = false;
        lastInside.clear();
    }

    /** Игрок внутри своего мейна в технике — запомнить её позицию (точка возврата). */
    public static void rememberInside(ServerPlayer player) {
        Entity root = player.getRootVehicle();
        if (root != player) lastInside.put(root.getUUID(), root.position());
    }

    /**
     * Игрок в технике выехал из мейна до GO: всех высадить, технику вернуть на последнюю позицию
     * внутри мейна (если известна). Игроков дальше телепортирует удержание мейна.
     */
    public static void holdVehicle(ServerPlayer player) {
        Entity root = player.getRootVehicle();
        if (root == player) return;
        root.ejectPassengers();
        player.stopRiding();
        Vec3 back = lastInside.get(root.getUUID());
        if (back != null) {
            root.setDeltaMovement(Vec3.ZERO);
            root.teleportTo(back.x, back.y, back.z);
        }
    }

    public static String formatTime(int secs) {
        return com.pwp.api.util.TimeFmt.mss(secs);
    }

    /** Клавиши для текста сервера: клиент подставит свои через keybind-компонент. */
    static final class PacketKeys {
        private PacketKeys() {}

        static Component squadMenu() {
            return Component.keybind("key.pwpwarfare.open_squad_menu");
        }
    }
}
