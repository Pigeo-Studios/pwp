package com.pigeostudios.pwp.warfare.bots;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.KitUtil;
import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.network.PacketRespawnRequest;
import com.pigeostudios.pwp.warfare.network.PacketSelectKit;
import com.pigeostudios.pwp.warfare.server.DragService;
import com.pigeostudios.pwp.warfare.server.FactionDataLoader;
import com.pigeostudios.pwp.warfare.social.PartyMatch;
import com.pigeostudios.pwp.warfare.squad.SquadActions;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.util.Teams;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.match.GameModes;
import com.pwp.api.time.GameClock;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * Один болванчик. Раз в полсекунды — «что нажал бы игрок» (команда, отряд, роль, снаряжение, деплой) теми же серверными
 * путями, что и у живых; каждый тик — ввод ходьбы и взгляд/стрельба ({@link BotGaze}). Не лечат и не водят.
 */
final class BotBrain {
    private static final int THINK_TICKS = 10;
    /** Бот из пати ждёт, пока лидер пати выберет команду, столько шагов мышления (20 с), потом — как все. */
    private static final int PARTY_TEAM_WAIT_THINKS = 20 * 20 / THINK_TICKS;

    private static final double WANDER_RADIUS = 12;
    private static final int WANDER_REPICK_THINKS = 20;
    /** Следуя: отстал дальше — телепорт к лидеру. */
    private static final double CATCH_UP = 48;

    private static final double BOARD_REACH = 32;
    private static final int BOARD_RETRY_THINKS = 10;

    /** Порядковый номер: разносит мышление ботов по тикам, роли и места на точке. */
    final int index;
    /** Команда, заказанная при добавлении: BLUE, RED или AUTO. */
    private final String wantedTeam;
    /** Пришёл «перебросом» из лобби — после матча туда и вернётся. */
    final boolean fromLobby;
    /** Сдвиг выбора роли: растёт, когда «суета» велит сменить роль. */
    private int roleShift;

    private final BotSteering.Stuck stuck = new BotSteering.Stuck();
    private final BotGaze gaze = new BotGaze();
    private int ticks;
    private float yaw;
    private boolean walk;
    private Vec3 anchor;
    private Vec3 wander;
    private int wanderThinks;
    /** Не раньше этого шага мышления снова проситься в машину лидера (чтобы не долбить отказ). */
    private int boardAfter;

    private int thinks;
    private int partyWaitThinks;

    /** Ищет раненого союзника для перетаскивания в таком радиусе (приказ {@link BotOrders.Order#DRAG}). */
    private static final double DRAG_REACH = 8;
    /** Тащит столько тиков, потом отпускает Shift. */
    private static final int DRAG_TICKS = 160;
    /** После броска — пауза, потом снова (можно смотреть перетаскивание много раз подряд). */
    private static final int DRAG_PAUSE_TICKS = 60;
    /** Ход назад с Shift: у живого игрока присед режет ввод до 0,3 ({@code Input.tick}), бот должен идти так же. */
    private static final float DRAG_BACK = -0.3F;

    /** До этого тика сервера ({@link GameClock#serverTicks}) бот оттаскивает раненых союзников рядом. */
    long dragArmedUntil;

    private int dragTicks;
    private int dragPause;

    /** Под управлением «Режиссёра» ({@link BotDirection}): стоит, где поставили, или идёт к {@link #directGoal}. */
    boolean directed;

    Vec3 directGoal;
    /** Присел за укрытием (Shift держим мы — отпустить, когда перестал). */
    private boolean crouched;
    /** Впереди низкое укрытие (проверка раз в 5 тиков). */
    private boolean cover;

    BotBrain(int index, String wantedTeam, boolean fromLobby) {
        this.index = index;
        this.wantedTeam = wantedTeam;
        this.fromLobby = fromLobby;
        this.ticks = index % THINK_TICKS;
    }

    /** Телепортировали или сменили поведение: место «своё» и цель выбираются заново. */
    void forgetPlace() {
        anchor = null;
        wander = null;
        walk = false;
        stuck.reset();
    }

    /** Раз в тик сервера. Деплой после смерти пересоздаёт игрока — вызывающий берёт его из списка заново. */
    void tick(ServerPlayer bot, BotService.Settings settings) {
        if (++ticks % THINK_TICKS == 0) {
            // чанки вокруг бота идут за ним (у живого это делает пакет движения)
            // мёртвый уже вынут из мира — ему обновлять нечего (и нельзя: он не в картах чанков)
            if (bot.isAlive() && !bot.isRemoved())
                bot.serverLevel().getChunkSource().move(bot);
            if (think(bot, settings)) return;
        }
        // подъём раненого (pwpbot up / medic on): бот перевязывает — сам не ходит и не стреляет
        if (BotMedic.tick(bot)) {
            bot.doTick();
            return;
        }
        if (dragTick(bot)) {
            bot.doTick();
            return;
        }
        drive(bot);
        // в машине у «Режиссёра» взгляд наводчика ведёт сцена: голову не вертим
        if (!(directed && bot.isPassenger())) gaze.tick(bot, settings, index, walk);
        stance(bot);
        // то же, что у живого игрока делает соединение раз в тик: физика, эффекты, PlayerTickEvent
        bot.doTick();
    }

    /** true — игрока пересоздали (деплой), в этом тике его больше не трогать. */
    private boolean think(ServerPlayer bot, BotService.Settings settings) {
        walk = false;
        thinks++;
        WarfareWorldData data = WarfareWorldData.get(bot.serverLevel());
        String team = Teams.of(bot);
        if (team.isEmpty()) {
            String want = wantedTeam;
            if (PartyMatch.botInParty(bot)) {
                // тест «болванчики в пати»: команда пати; пока её нет — ждём лидера
                String partyTeam = PartyMatch.partyTeam(bot);
                if (partyTeam != null) want = partyTeam;
                else if (++partyWaitThinks < PARTY_TEAM_WAIT_THINKS) return false;
            }
            StagingService.assignTeam(bot, want);
            return false;
        }
        if (bot.isDeadOrDying()) {
            forgetPlace();
            // в снятой сцене погибший ждёт «Сброса» (там он и возродится на своём месте)
            if (directed && com.pigeostudios.pwp.warfare.director.DirectorService.holdsDead()) return false;
            return settings.respawn() && deploy(bot);
        }
        if (bot.isSpectator() || WarfareData.of(bot).getBoolean(WarfareKeys.IS_DOWNED)) {
            // в нокауте ждёт медика или истекает кровью — как живой
            stuck.reset();
            return false;
        }
        if (directed) {
            if (!bot.isPassenger() && directGoal != null && !data.match.isPaused) walkTo(bot, directGoal, 1.5);
            return false;
        }
        if (tryDrag(bot)) return false;
        if (settings.squads() && KitAccess.squadOf(bot.getScoreboardName(), data) == null) {
            if (PartyMatch.botInParty(bot) && PartyMatch.partyHasHuman(bot)) {
                // отряд ведёт человек из пати: вступаем в его отряд, когда он появится
                PartyMatch.botFollow(bot);
            } else {
                SquadActions.joinBotSquad(bot);
                return false;
            }
        }
        equip(bot, data);
        if (data.match.isPaused) return false;
        BotBehavior task = settings.behavior(team);
        if (task == BotBehavior.FOLLOW && followIntoVehicle(bot, settings)) return false;
        if (!bot.isPassenger()) steer(bot, data, task, settings);
        return false;
    }

    /** Деплой на базе: пакет деплоя и ванильное возрождение, как их шлёт клиент. */
    private boolean deploy(ServerPlayer bot) {
        if (PacketRespawnRequest.respawnSecondsLeft(bot) > 0) return false;
        if (!FactionDataLoader.kitsReady(FactionDataLoader.teamOf(bot))) return false;
        new PacketRespawnRequest("MAIN").handle(bot);
        ServerPlayer fresh = bot.server.getPlayerList().respawn(bot, false);
        fresh.connection.player = fresh;
        return true;
    }

    /** Выбрать роль и взять снаряжение на своей базе. */
    private void equip(ServerPlayer bot, WarfareWorldData data) {
        String team = Teams.of(bot);
        if (!FactionDataLoader.kitsReady(team)) return;
        String current = KitUtil.getEffectiveKit(bot);
        if (current == null || current.isEmpty() || KitAccess.UNASSIGNED.equals(current)) {
            String kit = pickKit(bot, data);
            if (kit != null) new PacketSelectKit(kit).handle(bot);
            return;
        }
        String held = WarfareData.of(bot).getString(WarfareKeys.CURRENT_KIT);
        boolean empty = held.isEmpty() || KitAccess.UNASSIGNED.equals(held);
        if (empty
                && (data.match.isGameStarted || StagingService.isStaging(data))
                && StagingService.inOwnMain(bot, data)) {
            StagingService.takeKit(bot);
        }
    }

    /** Лидеру — роль лидера, остальным — разные из доступных (чтобы в отряде были не одни стрелки). */
    private String pickKit(ServerPlayer bot, WarfareWorldData data) {
        var kits = KitAccess.teamKits(bot, data);
        if (kits == null || kits.isEmpty()) return null;
        if (KitAccess.isSquadLeader(bot, data)) {
            String leader = KitAccess.leaderKitFor(bot, data);
            if (leader != null) return leader;
        }
        var others = KitAccess.others(bot, data);
        List<String> free = new ArrayList<>();
        for (var e : kits.entrySet()) {
            var kit = e.getValue();
            if (KitAccess.UNASSIGNED.equals(e.getKey()) || kit.maxPerTeam == 0) continue;
            if (KitAccess.leaderOnly(e.getKey(), kit)) continue;
            if (KitAccess.unavailableReason(bot, data, e.getKey(), kit, others) == null) free.add(e.getKey());
        }
        if (free.isEmpty()) return null;
        free.sort(null);
        return free.get((index + roleShift) % free.size());
    }

    /** Выбрать другую роль (тем же пакетом, что и клиент). */
    void changeRole(ServerPlayer bot) {
        roleShift++;
        String kit = pickKit(bot, WarfareWorldData.get(bot.serverLevel()));
        if (kit != null) new PacketSelectKit(kit).handle(bot);
    }

    /** За кем идти; null — некого. */
    private static ServerPlayer leader(ServerPlayer bot, BotService.Settings settings) {
        if (settings.follow() == null) return null;
        ServerPlayer leader = bot.server.getPlayerList().getPlayer(settings.follow());
        return leader != null && leader.level() == bot.level() && !leader.isSpectator() ? leader : null;
    }

    /**
     * «За мной» и техника: лидер сел — садимся к нему (тем же кликом, что и люди; не пустили — попробуем позже), вышел —
     * выходим. true — бот занят посадкой или едет.
     */
    private boolean followIntoVehicle(ServerPlayer bot, BotService.Settings settings) {
        ServerPlayer leader = leader(bot, settings);
        Entity ride = leader == null ? null : leader.getVehicle() == null ? null : leader.getRootVehicle();
        if (bot.isPassenger()) {
            if (bot.getRootVehicle() == ride) return true;
            if (leader != null) bot.stopRiding();
            return false;
        }
        if (ride == null || thinks < boardAfter || bot.distanceToSqr(ride) > BOARD_REACH * BOARD_REACH) return false;
        if (BotOrders.board(bot, ride)) return true;
        boardAfter = thinks + BOARD_RETRY_THINKS;
        return false;
    }

    private void steer(ServerPlayer bot, WarfareWorldData data, BotBehavior task, BotService.Settings settings) {
        Vec3 target = null;
        double arrive = 1.5;
        switch (task) {
            case STAY -> {}
            case WANDER -> target = wanderTarget(bot);
            case CAPTURE -> {
                // до боя захватывать нечего: гуляют у базы
                target = data.match.isGameStarted ? captureTarget(bot, data, index) : null;
                if (target == null) target = wanderTarget(bot);
            }
            case FOLLOW -> {
                ServerPlayer leader = leader(bot, settings);
                if (leader != null) {
                    // сильно отставший не бредёт через всю карту, а подтягивается
                    if (!leader.isPassenger() && bot.distanceToSqr(leader) > CATCH_UP * CATCH_UP) {
                        catchUp(bot, leader);
                        return;
                    }
                    target = leader.position();
                    arrive = 3 + index % 5;
                }
            }
        }
        if (target == null) {
            stuck.reset();
            return;
        }
        walkTo(bot, target, arrive);
    }

    /** Идти к точке: поворот, ход и обход застревания. */
    private void walkTo(ServerPlayer bot, Vec3 target, double arrive) {
        BotSteering.Move move = BotSteering.toward(bot.getX(), bot.getZ(), target.x, target.z, arrive);
        yaw = move.yaw();
        walk = move.walk();
        if (!walk) {
            stuck.reset();
            return;
        }
        switch (stuck.step(bot.getX(), bot.getZ())) {
            case NONE -> {}
            case SIDESTEP -> yaw += index % 2 == 0 ? 75 : -75;
            case NUDGE -> nudge(bot, yaw);
        }
    }

    private Vec3 wanderTarget(ServerPlayer bot) {
        if (anchor == null) anchor = bot.position();
        boolean arrived = wander != null && bot.position().distanceToSqr(wander.x, bot.getY(), wander.z) < 4;
        if (wander == null || arrived || ++wanderThinks > WANDER_REPICK_THINKS) {
            var random = bot.getRandom();
            wander = anchor.add(
                    (random.nextDouble() * 2 - 1) * WANDER_RADIUS, 0, (random.nextDouble() * 2 - 1) * WANDER_RADIUS);
            wanderThinks = 0;
        }
        return wander;
    }

    /** Ближайшая точка, которую команда бота может захватывать сейчас; у каждого бота своё место на ней. */
    static Vec3 captureTarget(ServerPlayer bot, WarfareWorldData data, int index) {
        String team = Teams.of(bot);
        List<GameModes.PointState> states = new ArrayList<>();
        for (var p : data.match.capturePoints) {
            states.add(new GameModes.PointState(p.bluePriority, p.redPriority, p.owner, p.invLocked));
        }
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int i = 0; i < states.size(); i++) {
            var point = data.match.capturePoints.get(i);
            boolean ours = point.owner.equalsIgnoreCase(team) && point.progress >= 1.0F;
            if (ours
                    || !GameModes.canCapture(
                            GameModes.orAas(data.match.gameMode),
                            states.get(i),
                            team,
                            states,
                            data.match.invasionDefender)) {
                continue;
            }
            Vec3 center = point.area.getCenter();
            double distance = bot.position().distanceToSqr(center.x, bot.getY(), center.z);
            if (distance < bestDistance) {
                // золотой угол: боты не стоят друг в друге
                double angle = index * 2.4;
                double radius = Math.min(point.area.getXsize(), point.area.getZsize()) * 0.3 * ((index % 4 + 1) / 4.0);
                best = center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
                bestDistance = distance;
            }
        }
        return best;
    }

    private static void catchUp(ServerPlayer bot, ServerPlayer leader) {
        double angle = bot.getRandom().nextDouble() * Math.PI * 2;
        bot.teleportTo(leader.getX() + Math.cos(angle) * 4, leader.getY(), leader.getZ() + Math.sin(angle) * 4);
    }

    /** Безнадёжно застрявшего переставить на несколько блоков по направлению ходьбы, на поверхность. */
    private static void nudge(ServerPlayer bot, float yaw) {
        double rad = Math.toRadians(yaw);
        BlockPos ahead =
                BlockPos.containing(bot.getX() - Math.sin(rad) * 4, bot.getY(), bot.getZ() + Math.cos(rad) * 4);
        BlockPos top = bot.serverLevel().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ahead);
        bot.teleportTo(top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
    }

    /**
     * Приказ «тащить раненых»: ближайший раненый союзник в {@link #DRAG_REACH} — подойти на полтора блока лицом к нему и
     * начать тем же путём, что Shift + ПКМ живого ({@link DragService#tryStart}). true — бот тащит.
     */
    private boolean tryDrag(ServerPlayer bot) {
        if (DragService.isDragging(bot)) return true;
        if (dragPause > 0 || bot.isPassenger() || GameClock.serverTicks(bot.server) > dragArmedUntil) return false;
        String team = Teams.of(bot);
        ServerPlayer target = null;
        double best = DRAG_REACH * DRAG_REACH;
        for (ServerPlayer p : bot.serverLevel().players()) {
            if (p == bot
                    || !WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)
                    || DragService.isDragged(p)
                    || !Teams.of(p).equals(team)) continue;
            double d = bot.distanceToSqr(p);
            if (d < best) {
                best = d;
                target = p;
            }
        }
        if (target == null) return false;
        double dx = bot.getX() - target.getX(), dz = bot.getZ() - target.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.1) {
            dx = 1;
            dz = 0;
            len = 1;
        }
        double x = target.getX() + dx / len * 1.5, z = target.getZ() + dz / len * 1.5;
        bot.teleportTo(x, target.getY(), z);
        float face = (float) Math.toDegrees(Math.atan2(target.getZ() - z, target.getX() - x)) - 90F;
        bot.setYRot(face);
        bot.setYHeadRot(face);
        bot.setXRot(20);
        yaw = face;
        bot.setShiftKeyDown(true);
        DragService.tryStart(bot, target);
        if (!DragService.isDragging(bot)) {
            bot.setShiftKeyDown(false);
            dragPause = DRAG_PAUSE_TICKS;
            return false;
        }
        dragTicks = DRAG_TICKS;
        forgetPlace();
        return true;
    }

    /** true — этот тик бот тащит: назад с Shift, взгляд не трогать (резкий поворот бросит раненого). */
    private boolean dragTick(ServerPlayer bot) {
        if (DragService.isDragging(bot)) {
            bot.xxa = 0;
            bot.setJumping(false);
            if (dragTicks-- > 0) {
                bot.setShiftKeyDown(true);
                bot.zza = DRAG_BACK;
            } else {
                // отпустил Shift — сервер бросит раненого на своём тике
                bot.setShiftKeyDown(false);
                bot.zza = 0;
                dragPause = DRAG_PAUSE_TICKS;
            }
            return true;
        }
        if (dragTicks > 0) {
            // бросили не мы (раненого подняли, он умер) — Shift больше не держим
            dragTicks = 0;
            bot.setShiftKeyDown(false);
            dragPause = DRAG_PAUSE_TICKS;
        }
        if (dragPause > 0) dragPause--;
        return false;
    }

    /**
     * Актёр «Режиссёра» в кадре выглядит живым: к точке бежит (спринт, если не стреляет), стоя за низким укрытием
     * приседает между очередями и встаёт на очередь. Поза и бег — флаги игрока, клиенты видят их как у людей. Прочих
     * болванчиков не трогаем, только снимаем то, что поставили сами.
     */
    private void stance(ServerPlayer bot) {
        boolean acting = directed && !bot.isPassenger() && !bot.isDeadOrDying();
        boolean run = acting && walk && !gaze.engaged();
        if (bot.isSprinting() != run) bot.setSprinting(run);
        if (acting && !walk && ticks % 5 == 0) cover = lowCover(bot);
        boolean crouch = acting && !walk && cover && !gaze.firing();
        if (crouch != crouched) {
            crouched = crouch;
            bot.setShiftKeyDown(crouch);
        }
    }

    /** Низкое укрытие перед ботом: на уровне пояса блок, на уровне глаз стоя — пусто. */
    private static boolean lowCover(ServerPlayer bot) {
        double rad = Math.toRadians(bot.getYRot());
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        var level = bot.level();
        for (double d = 0.8; d <= 1.7; d += 0.8) {
            BlockPos waist = BlockPos.containing(bot.getX() + fx * d, bot.getY() + 0.6, bot.getZ() + fz * d);
            BlockPos head = waist.above();
            if (!level.getBlockState(waist).getCollisionShape(level, waist).isEmpty()
                    && level.getBlockState(head).getCollisionShape(level, head).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /** Ввод на этот тик: как зажатые W и прыжок. */
    private void drive(ServerPlayer bot) {
        if (bot.isDeadOrDying()) return;
        bot.xxa = 0;
        bot.zza = walk ? 1 : 0;
        bot.setJumping(walk && (bot.horizontalCollision || bot.isInWater()));
        if (walk) {
            bot.setYRot(yaw);
            bot.setYHeadRot(yaw);
            bot.setXRot(0);
        }
    }
}
