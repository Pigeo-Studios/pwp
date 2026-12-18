package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pigeostudios.pwp.warfare.match.ArtilleryPlan;
import com.pigeostudios.pwp.warfare.match.CommanderRules;
import com.pigeostudios.pwp.warfare.network.MapPlayerInfo;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.util.LogOnce;
import com.pwp.api.util.PlayerFeedback;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Способности командира (этап 15 ROADMAP): вызывает лидер командного отряда из меню карты (ПКМ → «Командир»).
 * Правила и кулдауны — {@link CommanderRules}; кулдаун на команду, в памяти сервера (матч = новый сервер).
 *
 * <ul>
 *   <li>UAV — враги в радиусе видны на карте команды 30 с (добавляются в рассылку игроков карты только этой
 *       команде — {@link #revealedFor});
 *   <li>Сброс снабжения — ящик снабжения ({@link SupplyCrateEntity}) падает в точку;
 *   <li>CAS — через 8 с подлёта серия разрывов вдоль линии; направление захода командир выбирает на карте
 *       (второй клик), без выбора — от командира к цели ({@link CommanderRules#casHeading}); ландшафт не ломается;
 *   <li>Артналёт — удар {@code ArtilleryTicker} по точке; подтверждение запроса лидера отряда идёт сюда же.
 * </ul>
 *
 * <p>Состояние для меню (командир ли, сколько до готовности) — тип данных {@link #DATA_TYPE}. Кулдауны, разведка
 * и очередь ракет CAS идут по часам матча без пауз ({@link #clock}): на паузе всё стоит.
 */
public final class CommanderAbilities {
    private static final Logger LOG = LoggerFactory.getLogger(CommanderAbilities.class);
    private static final CommanderRules.Cooldowns COOLDOWNS = new CommanderRules.Cooldowns();
    /** Боеприпасов в ящике сброса командира. */
    private static final int SUPPLY_DROP_AMMO = 300;

    private static final int CAS_SHELLS = 6;
    private static final int CAS_INTERVAL = 6;

    record Reveal(String team, double x, double z, int radius, long until) {}

    /** Ракета авиаудара: точка цели, курс захода, когда пускать (долетает за {@link StrikeArc#CAS_TICKS}). */
    private record Blast(
            ServerLevel level, double x, double z, double azimuth, long at, boolean first, java.util.UUID owner) {}

    private static final List<Reveal> REVEALS = new ArrayList<>();
    private static final List<Blast> BLASTS = new ArrayList<>();

    private CommanderAbilities() {}

    /** Часы способностей — тики матча без пауз (на паузе кулдауны, разведка и подлёт CAS стоят). */
    private static long clock(MinecraftServer server) {
        return com.pigeostudios.pwp.warfare.events.MatchPauseGuard.matchTicks(server);
    }

    /** Данные для меню командира: {commander, abilities:{UAV:сек,…}} (0 — готова). */
    public static final String DATA_TYPE = "commanderState";

    public static void registerData() {
        com.pwp.coreclient.network.data.DataRequests.register(
                DATA_TYPE, new com.pwp.coreclient.network.data.DataRequests.Handler() {
                    @Override
                    public java.util.concurrent.CompletableFuture<com.google.gson.JsonObject> fetch(
                            ServerPlayer p, com.google.gson.JsonObject q) {
                        return com.pwp.coreclient.network.data.DataRequests.empty();
                    }

                    @Override
                    public String toJson(ServerPlayer p, com.google.gson.JsonObject q, com.google.gson.JsonObject r) {
                        return state(p).toString();
                    }
                });
    }

    static synchronized com.google.gson.JsonObject state(ServerPlayer p) {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        String team = p.getTeam() == null ? "" : p.getTeam().getName().toUpperCase(java.util.Locale.ROOT);
        WarfareWorldData data = WarfareWorldData.get(p.serverLevel());
        o.addProperty("commander", (team.equals("BLUE") || team.equals("RED")) && isCommander(p, data, team));
        com.google.gson.JsonObject ab = new com.google.gson.JsonObject();
        long now = clock(p.server);
        for (CommanderRules.Ability a : CommanderRules.Ability.values()) {
            ab.addProperty(a.name(), (COOLDOWNS.remaining(team, a, now) + 19) / 20);
        }
        o.add("abilities", ab);
        return o;
    }

    /** GO: артиллерия не доступна с первой секунды (стартовая задержка по режиму). */
    public static synchronized void onBattleStart(MinecraftServer server, String modeId) {
        COOLDOWNS.reset();
        // разведка и ракеты прошлого боя (рестарт матча) в новый бой не переходят
        REVEALS.clear();
        BLASTS.clear();
        long now = clock(server);
        for (String team : new String[] {"BLUE", "RED"}) {
            COOLDOWNS.arm(team, CommanderRules.Ability.ARTILLERY, now, CommanderRules.artilleryStartTicks(modeId));
        }
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(CommanderAbilities::onTick);
    }

    /**
     * Враги, раскрытые разведкой команды {@code team}, из полного списка игроков карты — обезличенные
     * ({@link MapPlayerInfo#anonymous}): только позиция и команда. {@code now} — тики матча без пауз
     * ({@code MatchPauseGuard.matchTicks}).
     */
    public static synchronized List<MapPlayerInfo> revealedFor(String team, List<MapPlayerInfo> all, long now) {
        List<Reveal> active = new ArrayList<>();
        for (Reveal r : REVEALS) {
            if (r.team.equalsIgnoreCase(team) && r.until >= now) active.add(r);
        }
        return reveal(team, all, active);
    }

    static List<MapPlayerInfo> reveal(String team, List<MapPlayerInfo> all, List<Reveal> active) {
        List<MapPlayerInfo> out = new ArrayList<>();
        for (MapPlayerInfo p : all) {
            if (p.team == null || p.team.equalsIgnoreCase(team)) continue;
            for (Reveal r : active) {
                if (CommanderRules.revealed(p.x, p.z, r.x, r.z, r.radius)) {
                    out.add(MapPlayerInfo.anonymous(p, out.size()));
                    break;
                }
            }
        }
        return out;
    }

    private static boolean isCommander(ServerPlayer p, WarfareWorldData data, String team) {
        int mySquad = WarfareData.of(p).getInt(WarfareKeys.SQUAD_ID);
        boolean sl = WarfareData.of(p).getBoolean(WarfareKeys.IS_SQUAD_LEADER);
        int cmd = team.equals("BLUE") ? data.squadRegistry.blueCMDId : data.squadRegistry.redCMDId;
        return cmd != -1 && mySquad == cmd && sl;
    }

    /** Команда, чей мейн накрывает колонку (x,z); null — вне мейнов. Высота — середина зоны (колонка целиком). */
    private static String mainTeamAt(WarfareWorldData data, double x, double z) {
        for (WarfareWorldData.MainProtectionZone zone : data.structures.mainZones) {
            double y = (zone.area.minY + zone.area.maxY) / 2.0;
            if (zone.isInside(new net.minecraft.world.phys.Vec3(x, y, z))) return zone.team;
        }
        return null;
    }

    /** Квадрат расстояния до ближайшего достроенного ХАБа своей команды в том же измерении (∞ — нет). */
    private static double nearestHabDistSq(ServerPlayer p, WarfareWorldData data, String team) {
        String dim = p.level().dimension().location().toString();
        double best = Double.POSITIVE_INFINITY;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.constructed || h.team == null || !h.team.equalsIgnoreCase(team)) continue;
            if (h.dimension != null && !h.dimension.isEmpty() && !h.dimension.equals(dim)) continue;
            best = Math.min(best, p.distanceToSqr(h.pos.getX() + 0.5, p.getY(), h.pos.getZ() + 0.5));
        }
        return best;
    }

    public static synchronized String use(ServerPlayer p, CommanderRules.Ability a, int x, int z, float heading) {
        return use(p, a, x, z, heading, null);
    }

    /** Зона артналёта по умолчанию (радиальное меню, команда проверки): круг радиуса {@code artStrikeRadius}. */
    static ArtilleryPlan.Zone defaultArtillery(int x, int z) {
        return ArtilleryPlan.Zone.circle(
                x + 0.5, z + 0.5, com.pigeostudios.pwp.warfare.config.WarfareConfig.ART_STRIKE_RADIUS.get());
    }

    /** @param zone форма артналёта (круг/прямоугольник), выбранная командиром на карте; null — по умолчанию */
    public static synchronized String use(
            ServerPlayer p, CommanderRules.Ability a, int x, int z, float heading, ArtilleryPlan.Zone zone) {
        String team = p.getTeam() == null ? "" : p.getTeam().getName().toUpperCase(java.util.Locale.ROOT);
        if (!team.equals("BLUE") && !team.equals("RED")) return "pwpwarfare.cmd.error.no_team";
        ServerLevel level = p.serverLevel();
        WarfareWorldData data = WarfareWorldData.get(level);
        if (!data.match.isGameStarted) return "pwpwarfare.cmd.error.not_started";
        // пауза матча (MatchPauseGuard): всё замерло — артналёт/снабжение тоже
        if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isPaused(level)) return "pwpwarfare.cmd.error.paused";
        if (!isCommander(p, data, team)) return "pwpwarfare.cmd.error.not_commander";
        // как в Squad: вызывает живой командир на месте — мёртвый, раненый или наблюдатель не может
        if (!p.isAlive() || p.isSpectator() || WarfareData.of(p).getBoolean(WarfareKeys.IS_DOWNED)) {
            return "pwpwarfare.cmd.error.not_alive";
        }
        String where = CommanderRules.callDenyReason(
                com.pigeostudios.pwp.warfare.staging.StagingService.inOwnMain(p, data),
                nearestHabDistSq(p, data, team));
        if (where != null) return where;
        long now = clock(p.server);
        long left = COOLDOWNS.remaining(team, a, now);
        if (left > 0) {
            PlayerFeedback.deny(p, "pwpwarfare.cmd.error.cooldown", (left + 19) / 20);
            return "";
        }
        BlockPos column = new BlockPos(x, 0, z);
        if (!level.isLoaded(column)) return "pwpwarfare.cmd.error.far";
        // мейны защищены, как в Squad: у авиаудара проверяется вся линия разрывов
        double casYaw = CommanderRules.casHeading(heading, p.getX(), p.getZ(), x + 0.5, z + 0.5);
        ArtilleryPlan.Zone art =
                a == CommanderRules.Ability.ARTILLERY ? (zone != null ? zone : defaultArtillery(x, z)) : null;
        double[][] targets = a == CommanderRules.Ability.CAS
                ? CommanderRules.casLine(x + 0.5, z + 0.5, casYaw, a.radius, CAS_SHELLS)
                : new double[][] {{x + 0.5, z + 0.5}};
        // артналёт: мейны проверяются по всему контуру зоны, а не только по центру
        double[][] checked = art != null ? art.outline() : targets;
        for (double[] t : checked) {
            String mainTeam = mainTeamAt(data, t[0], t[1]);
            String deny = CommanderRules.targetDenyReason(
                    a, team.equalsIgnoreCase(mainTeam), mainTeam != null && !team.equalsIgnoreCase(mainTeam));
            if (deny != null) return deny;
        }
        COOLDOWNS.tryUse(team, a, now);
        fire(p, level, data, team, a, x, z, casYaw, targets, now, art);
        return null;
    }

    /**
     * Админ-проверка удара (команда {@code /pwpwarfare strike}): без условий командира, ХАБа, мейнов и кулдауна — чтобы
     * увидеть прилёт сразу. Матч должен идти (иначе тикеры ударов не работают). null — запущено, иначе ключ ошибки.
     */
    public static synchronized String adminFire(
            ServerPlayer p, CommanderRules.Ability a, String team, int x, int z, float heading) {
        ServerLevel level = p.serverLevel();
        WarfareWorldData data = WarfareWorldData.get(level);
        if (!data.match.isGameStarted) return "pwpwarfare.cmd.error.not_started";
        if (!level.isLoaded(new BlockPos(x, 0, z))) return "pwpwarfare.cmd.error.far";
        double casYaw = CommanderRules.casHeading(heading, p.getX(), p.getZ(), x + 0.5, z + 0.5);
        double[][] targets = a == CommanderRules.Ability.CAS
                ? CommanderRules.casLine(x + 0.5, z + 0.5, casYaw, a.radius, CAS_SHELLS)
                : new double[][] {{x + 0.5, z + 0.5}};
        fire(p, level, data, team, a, x, z, casYaw, targets, clock(p.server), defaultArtillery(x, z));
        return null;
    }

    private static void fire(
            ServerPlayer p,
            ServerLevel level,
            WarfareWorldData data,
            String team,
            CommanderRules.Ability a,
            int x,
            int z,
            double casYaw,
            double[][] targets,
            long now,
            ArtilleryPlan.Zone art) {
        // квадрат карты считает клиент (знает начало сетки) — в сообщении координаты
        String kp = com.pigeostudios.pwp.warfare.map.MapGrid.kpKeypad(
                x + 0.5, z + 0.5, data.match.mapCenterX, data.match.mapCenterZ, data.match.mapSizeBlocks);
        switch (a) {
            case UAV -> {
                Reveal r = new Reveal(team, x + 0.5, z + 0.5, a.radius, now + a.durationTicks);
                REVEALS.add(r);
                // дрон кружит над районом и гудит — враг слышит и может сбить (тогда разведка снимается)
                AbilityEffects.uav(level, x + 0.5, z + 0.5, now, now + a.durationTicks, () -> {
                    synchronized (CommanderAbilities.class) {
                        REVEALS.remove(r);
                    }
                });
            }
            case SUPPLY -> {
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                // ящик боеприпасов: пополнить кит и сменить роль в любой точке (рядом с ФОБом — разгрузится в него)
                SupplyCrateEntity crate =
                        // сброс с вертолёта: падает с высоты — виден и долетает за несколько секунд
                        new SupplyCrateEntity(level, x + 0.5, y + 70, z + 0.5, team, p.getUUID()).ammoKind(true);
                // прибавка дивизии к сбросу (фича 8 AAS: у логистической +50)
                crate.setMaterials(data.divisionParams(team).supplyDrop(SUPPLY_DROP_AMMO));
                // праздник: подарок вместо ящика (флаг события core, docs/HOLIDAY_EVENTS_PLAN.md §5.1)
                crate.gift(com.pwp.coreserver.holiday.SeasonState.flag("giftDrops"));
                // сброс у своего мейна — защита мейна ящик не стирает
                WarfareData.of(crate).putBoolean(WarfareKeys.MAIN_ZONE_EXEMPT, true);
                level.addFreshEntity(crate);
                AbilityEffects.heli(level, x + 0.5, y, z + 0.5);
            }
            case ARTILLERY -> {
                WarfareWorldData.ActiveStrike strike = new WarfareWorldData.ActiveStrike(new BlockPos(x, 64, z), team);
                strike.owner = p.getUUID(); // мины — от командира: убийства ему
                strike.setZone(art != null ? art : defaultArtillery(x, z));
                data.match.activeStrikes.add(strike);
                data.setDirty();
                com.pigeostudios.pwp.warfare.network.PacketHandler.sendToAllClients(level, data);
            }
            case CAS -> {
                for (int i = 0; i < targets.length; i++) {
                    BLASTS.add(new Blast(
                            level,
                            targets[i][0],
                            targets[i][1],
                            casYaw,
                            now
                                    + Math.max(
                                            0, a.durationTicks - com.pigeostudios.pwp.warfare.match.StrikeArc.CAS_TICKS)
                                    + (long) i * CAS_INTERVAL,
                            i == 0,
                            p.getUUID()));
                }
            }
        }
        Component msg = Component.translatable("pwpwarfare.cmd.used." + a.name().toLowerCase(java.util.Locale.ROOT), kp)
                .withStyle(ChatFormatting.GOLD);
        for (ServerPlayer o : p.server.getPlayerList().getPlayers()) {
            if (o.getTeam() != null && o.getTeam().getName().equalsIgnoreCase(team)) o.sendSystemMessage(msg);
        }
        LOG.info("Командир {} ({}) применил {} в {}", p.getGameProfile().getName(), team, a, kp);
        // свои под ударом: на карте прицел уже показал число; здесь — и для подтверждения запроса лидера без прицела
        if (a == CommanderRules.Ability.ARTILLERY || a == CommanderRules.Ability.CAS) {
            int own = 0;
            for (ServerPlayer o : level.players()) {
                if (o.isSpectator()
                        || o.getTeam() == null
                        || !o.getTeam().getName().equalsIgnoreCase(team)) continue;
                boolean in = art != null && a == CommanderRules.Ability.ARTILLERY
                        ? art.contains(o.getX(), o.getZ(), ArtilleryPlan.DANGER_MARGIN)
                        : CommanderRules.nearAny(targets, CommanderRules.CAS_DANGER_RADIUS, o.getX(), o.getZ());
                if (in) own++;
            }
            if (own > 0) PlayerFeedback.deny(p, "pwpwarfare.cmd.strike_friendlies", own);
        }
    }

    private static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        MinecraftServer server = e.getServer();
        // часы матча на паузе стоят: разведка не гаснет, ракеты CAS из очереди не летят
        long now = clock(server);
        synchronized (CommanderAbilities.class) {
            REVEALS.removeIf(r -> r.until < now);
            for (Iterator<Blast> it = BLASTS.iterator(); it.hasNext(); ) {
                Blast b = it.next();
                if (b.at > now) continue;
                it.remove();
                int bx = (int) Math.floor(b.x);
                int bz = (int) Math.floor(b.z);
                if (!b.level.isLoaded(new BlockPos(bx, 0, bz))) continue;
                try {
                    int y = b.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
                    // ракета SBW пикированием по курсу захода (прилёт видно и слышно, урон всем в радиусе)
                    StrikeShells.rocket(b.level, b.x, y, b.z, b.azimuth, b.owner);
                    if (b.first) AbilityEffects.jet(b.level, b.x, y, b.z); // рёв штурмовика на заходе
                } catch (RuntimeException ex) {
                    LogOnce.warn(LOG, "cas-blast", "Разрыв авиаудара не удался", ex);
                }
            }
        }
    }

    /**
     * C2S: способность командира в точке карты. {@code heading} — азимут захода авиаудара (0 — север, по часовой),
     * NaN — не выбран (протокол 18).
     */
    public record Use(String ability, int x, int z, float heading) implements Net.C2S {
        public Use(String ability, int x, int z) {
            this(ability, x, z, Float.NaN);
        }

        public static void encode(Use m, FriendlyByteBuf b) {
            b.writeUtf(m.ability, 16);
            b.writeVarInt(m.x);
            b.writeVarInt(m.z);
            b.writeFloat(m.heading);
        }

        public static Use decode(FriendlyByteBuf b) {
            return new Use(b.readUtf(16), b.readVarInt(), b.readVarInt(), b.readFloat());
        }

        @Override
        public String validate() {
            if (CommanderRules.Ability.parse(ability) == null) return "ability: " + ability;
            if (Float.isInfinite(heading)) return "heading: " + heading;
            return Validate.first(
                    Validate.range("x", x, -30_000_000, 30_000_000), Validate.range("z", z, -30_000_000, 30_000_000));
        }

        @Override
        public void handle(ServerPlayer sender) {
            String err = use(sender, CommanderRules.Ability.parse(ability), x, z, heading);
            if (err != null && !err.isEmpty()) PlayerFeedback.deny(sender, err);
        }
    }

    /**
     * C2S: артналёт с формой (протокол 26). Круг: ({@code x},{@code z}) — центр, {@code size} — радиус. Прямоугольник:
     * ({@code x},{@code z}) — начало, ({@code ex},{@code ez}) — конец, {@code size} — ширина. Размеры приводит к
     * допустимым {@link ArtilleryPlan.Zone}, право и место — {@link #use}.
     */
    public record UseArtillery(int x, int z, byte shape, int size, int ex, int ez) implements Net.C2S {
        public static void encode(UseArtillery m, FriendlyByteBuf b) {
            b.writeVarInt(m.x);
            b.writeVarInt(m.z);
            b.writeByte(m.shape);
            b.writeVarInt(m.size);
            b.writeVarInt(m.ex);
            b.writeVarInt(m.ez);
        }

        public static UseArtillery decode(FriendlyByteBuf b) {
            return new UseArtillery(
                    b.readVarInt(), b.readVarInt(), b.readByte(), b.readVarInt(), b.readVarInt(), b.readVarInt());
        }

        @Override
        public String validate() {
            if (!ArtilleryPlan.validShape(shape)) return "shape: " + shape;
            return Validate.first(
                    Validate.range("x", x, -30_000_000, 30_000_000),
                    Validate.range("z", z, -30_000_000, 30_000_000),
                    Validate.range("ex", ex, -30_000_000, 30_000_000),
                    Validate.range("ez", ez, -30_000_000, 30_000_000),
                    Validate.range("size", size, 1, 1000));
        }

        ArtilleryPlan.Zone zone() {
            // круг, прямоугольник или ползущий огонь (ArtilleryPlan.CREEP); размеры приводит Zone
            return ArtilleryPlan.Zone.of(shape, x + 0.5, z + 0.5, ex + 0.5, ez + 0.5, size);
        }

        @Override
        public void handle(ServerPlayer sender) {
            String err = use(sender, CommanderRules.Ability.ARTILLERY, x, z, Float.NaN, zone());
            if (err != null && !err.isEmpty()) PlayerFeedback.deny(sender, err);
        }
    }

    /** Протокол 9 — в самый конец канала (после редактора дивизий). */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Use.class, Use::encode, Use::decode)
                .nextId();
    }

    /** Протокол 26 — артналёт с формой, в самый конец канала. */
    public static int registerV26(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(UseArtillery.class, UseArtillery::encode, UseArtillery::decode)
                .nextId();
    }
}
