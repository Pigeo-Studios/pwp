package com.pigeostudios.pwp.warfare.server;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.data.FactionVehicleData;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.KitUtil;
import com.pigeostudios.pwp.warfare.events.VehicleLossEvents;
import com.pigeostudios.pwp.warfare.network.KitAccess;
import com.pigeostudios.pwp.warfare.network.ResupplyHandler;
import com.pigeostudios.pwp.warfare.training.LobbyRange;
import com.pigeostudios.pwp.warfare.util.DamageOwner;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.core.CoreApi;
import com.pwp.api.lobby.LobbyActions;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.Backoff;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.ServerThread;
import com.pwp.coreclient.network.data.DataRequests;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.registries.ForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Мир лобби (раскладка — {@link LobbyRange}): хаб, пехотное стрельбище, танкодром. При старте лобби строит мир (один
 * раз на версию раскладки, метка {@code data/pwp_lobby_range.txt}), ставит место появления в хаб, держит огневые чанки
 * загруженными (пули и мишени вдали от игроков иначе не тикают) и по кругу чинит сломанное. Мишени и трассу ведёт
 * {@link RangeService}.
 *
 * <p>Карточка «Стрельбище» в «Меню PWP» (тип данных {@link #TYPE}) → {@link LobbyRangePackets}: перенос между зонами,
 * киты всех фракций из core (без лимитов ролей) + бесконечный ящик патронов TaCZ, машина любой фракции на площадку
 * танкодрома (одна на игрока, метка {@link WarfareKeys#LOBBY_VEHICLE}: правила матча её не трогают). Машина уходит, если
 * уехала с танкодрома, брошена, подбита или хозяин вышел. Ничего не пишет ни в статистику, ни в core. Взрывы в лобби
 * блоки не ломают.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class LobbyRangeService {
    private static final Logger LOG = LoggerFactory.getLogger(LobbyRangeService.class);
    public static final String TYPE = "lobbyRange";
    /** Метка подписей стрельбища (и её версия — старые подписи не пускаются в мир). */
    static final String LABEL_TAG = "pwp_lobby_range";

    static final String LABEL_VERSION_TAG = LABEL_TAG + "_v" + LobbyRange.VERSION;
    /** Киты из core — обновлять раз в столько тиков (правка кита в пульте доходит без перезапуска лобби). */
    private static final long REFRESH_TICKS = 20L * 60 * 15;

    private static final long RETRY_TICKS = 20L * 30;
    private static final long RETRY_MAX_TICKS = 20L * 60 * 5;
    /** Между выдачами снаряжения одному игроку. */
    private static final long TAKE_COOLDOWN_TICKS = 20;

    /** Между переносами и между выдачами машины одному игроку. */
    private static final long MOVE_COOLDOWN_TICKS = 40;
    /** Брошенная (без экипажа) машина танкодрома уходит через столько тиков. */
    private static final long VEHICLE_IDLE_TICKS = 20L * 60 * 3;
    /** Подбитая — через столько. */
    private static final long WRECK_TICKS = 20L * 8;
    /** Проверка машин танкодрома — раз в столько тиков. */
    private static final int UPKEEP_PERIOD = 20;

    private static LobbyRange plan;
    /** Починка: столбцов поля за тик и пауза между проходами. */
    private static final int REPAIR_COLUMNS = 120;

    private static final long REPAIR_PAUSE_TICKS = 20L * 10;
    private static int repairArea;
    private static long repairCursor;
    private static int repaired;
    private static String repairSample = "";
    private static long repairAt;
    /** Фракция → кит → снаряжение (порядок — как отдаёт core). */
    private static final Map<String, Map<String, WarfareWorldData.KitInfo>> KITS = new LinkedHashMap<>();
    /** Фракция → машина пула (только наземные, их берут на площадку) → данные. */
    private static final Map<String, Map<String, FactionVehicleData>> VEHICLES = new LinkedHashMap<>();
    /** Все машины всех фракций («фракция/имя»), и авиация, — мишени танкодрома. */
    private static final Map<String, FactionVehicleData> HULL_POOL = new LinkedHashMap<>();
    /** Раскладка мишеней танкодрома — одна на всех, меняют в карточке. */
    private static LobbyRange.Layout layout = LobbyRange.Layout.MIXED;
    /** Сменить раскладку снова можно с этой метки (тики сервера): не перещёлкивать мишени друг у друга. */
    private static long layoutUntil;
    /** Между сменами раскладки мишеней. */
    private static final long LAYOUT_COOLDOWN_TICKS = 20L * 10;
    /** Игрок → его машина на танкодроме. */
    private static final Map<UUID, Owned> OWNED = new HashMap<>();

    private static final Map<UUID, Long> MOVE_COOLDOWN = new HashMap<>();

    private static final Map<UUID, Long> COOLDOWN = new HashMap<>();
    private static long nextLoad;
    private static int attempts;
    private static boolean loading;

    private LobbyRangeService() {}

    /** Машина игрока на танкодроме. */
    private static final class Owned {
        final UUID vehicle;
        final String name;
        long lastUsed;
        long wreckSince = -1;

        Owned(UUID vehicle, String name, long now) {
            this.vehicle = vehicle;
            this.name = name;
            this.lastUsed = now;
        }
    }

    /** Те, что ловят киты и пул техники одной загрузкой. */
    private record Loaded(
            Map<String, Map<String, WarfareWorldData.KitInfo>> kits,
            Map<String, Map<String, FactionVehicleData>> vehicles) {}

    /** Сервер лобби (выделенный, не матч). */
    public static boolean active() {
        return FMLEnvironment.dist.isDedicatedServer() && LobbyActions.get() != null;
    }

    /** Раскладка построенной площадки; null — не лобби или ещё не построена. */
    public static LobbyRange plan() {
        return plan;
    }

    public static void register() {
        DataRequests.register(TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                return menu(p).toString();
            }
        });
    }

    // ================================================================ площадка

    @SubscribeEvent
    public static void onStarted(ServerStartedEvent e) {
        if (!active()) return;
        // «тихое стрельбище»: кто на пехоте, танкодроме или в дуэльной комнатке, того лобби не дёргает (LobbyQuiet)
        com.pwp.api.lobby.LobbyPresence.install(p -> plan != null && LobbyRange.quiet(p.getX(), p.getZ()));
        try {
            prepare(e.getServer().overworld());
        } catch (RuntimeException ex) {
            LOG.warn("Стрельбище лобби: площадка не построена", ex);
        }
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent e) {
        com.pwp.api.lobby.LobbyPresence.install(null);
        plan = null;
        repairArea = 0;
        repairCursor = 0;
        repaired = 0;
        repairAt = 0;
        KITS.clear();
        VEHICLES.clear();
        HULL_POOL.clear();
        layout = LobbyRange.Layout.MIXED;
        layoutUntil = 0;
        OWNED.clear();
        MOVE_COOLDOWN.clear();
        COOLDOWN.clear();
        nextLoad = 0;
        attempts = 0;
        loading = false;
    }

    static void prepare(ServerLevel level) {
        Path flag = flagFile(level);
        int[] mark = readFlag(flag);
        for (int[] c : LobbyRange.chunks()) level.setChunkForced(c[0], c[1], true);
        int groundY;
        if (mark != null && mark[0] == LobbyRange.VERSION) {
            groundY = mark[1];
        } else {
            // высота земли — с прошлой постройки (иначе площадка «прыгнет»), впервые — поверхность в (0, 0)
            groundY = mark != null ? mark[1] : level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, 0, 0) - 1;
            long started = GameClock.realMillis();
            build(level, LobbyRange.at(groundY));
            writeFlag(flag, groundY);
            LOG.info(
                    "Стрельбище лобби: площадка построена (версия {}, земля y={}) за {} мс",
                    LobbyRange.VERSION,
                    groundY,
                    GameClock.realMillis() - started);
        }
        plan = LobbyRange.at(groundY);
        double[] s = plan.spawn();
        level.setDefaultSpawnPos(BlockPos.containing(s[0], s[1], s[2]), 0F);
        level.getGameRules().getRule(GameRules.RULE_SPAWN_RADIUS).set(0, level.getServer());
        // в лобби всегда ясный день и без мобов: новый мир приходит с ванильными правилами
        var server = level.getServer();
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.setDayTime(6000);
        level.setWeatherParameters(20 * 60 * 60, 0, false, false);
    }

    private static void build(ServerLevel level, LobbyRange r) {
        // старые подписи (если подгружены) — убрать; не подгруженные отсеет onJoin по версии
        List<Entity> old = new ArrayList<>();
        for (Entity en : level.getAllEntities()) if (en.getTags().contains(LABEL_TAG)) old.add(en);
        old.forEach(Entity::discard);
        for (LobbyRange.Area a : r.areas()) for (LobbyRange.Shape sh : a.shapes()) place(level, sh);
        for (LobbyRange.Label l : r.labels()) spawnLabel(level, l);
    }

    private static void place(ServerLevel level, LobbyRange.Shape sh) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState state = block(sh.material()).defaultBlockState();
        for (int x = sh.minX(); x <= sh.maxX(); x++)
            for (int z = sh.minZ(); z <= sh.maxZ(); z++)
                for (int y = sh.minY(); y <= sh.maxY(); y++) {
                    if (!sh.has(x, y, z)) continue;
                    pos.set(x, y, z);
                    if (level.getBlockState(pos) == state) continue;
                    // без обновления соседей: тысячи блоков за тик, физика (песок, вода) не нужна
                    level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
    }

    /**
     * Поставить арену слота {@code slot} в дизайне хозяина дуэльной комнаты ({@link DuelService}): когда комнату
     * создали или сменили вид и перед каждым боем (заодно чинит побитое). Совпадающие блоки не трогаются.
     */
    static void buildArena(
            ServerLevel level, int slot, com.pigeostudios.pwp.warfare.duel.DuelDesign design, long seed) {
        if (plan == null) return;
        for (LobbyRange.Shape sh : plan.duelRoomShapes(slot, design, seed)) place(level, sh);
    }

    private static Block block(LobbyRange.Material m) {
        return switch (m) {
            case AIR -> Blocks.AIR;
            case GROUND -> Blocks.GRASS_BLOCK;
            case DIRT -> Blocks.DIRT;
            case FLOOR -> Blocks.POLISHED_ANDESITE;
            case PARAPET -> Blocks.MUD_BRICKS;
            case DIVIDER -> Blocks.STRIPPED_SPRUCE_LOG;
            case MARK -> Blocks.YELLOW_CONCRETE;
            case PATH -> Blocks.GRAVEL;
            case BERM -> Blocks.COARSE_DIRT;
            case BOARD -> Blocks.WHITE_CONCRETE;
            case WALL -> Blocks.STONE_BRICKS;
            case PAD -> Blocks.GRAY_CONCRETE;
            case TRACK -> Blocks.PACKED_MUD;
            case POST -> Blocks.RED_CONCRETE;
            case ARENA_FLOOR -> Blocks.SMOOTH_STONE;
            case ARENA_WALL -> Blocks.POLISHED_DEEPSLATE;
            case ARENA_FLOOR_MOSS -> Blocks.MOSSY_COBBLESTONE;
            case ARENA_FLOOR_DARK -> Blocks.POLISHED_BLACKSTONE;
            case ARENA_FLOOR_SAND -> Blocks.SMOOTH_SANDSTONE;
            case ARENA_WALL_RUIN -> Blocks.CRACKED_STONE_BRICKS;
            case ARENA_WALL_CONCRETE -> Blocks.GRAY_CONCRETE;
            case ARENA_WALL_SAND -> Blocks.CUT_SANDSTONE;
            case COVER -> Blocks.SPRUCE_PLANKS;
            case COVER_STONE -> Blocks.COBBLESTONE;
            case COVER_CONCRETE -> Blocks.LIGHT_GRAY_CONCRETE;
            case COVER_SAND -> Blocks.SANDSTONE;
            case COVER_CONTAINER -> Blocks.CYAN_TERRACOTTA;
        };
    }

    /** Текст-дисплей: ключ lang переводит клиент (подпись на языке игрока). */
    private static void spawnLabel(ServerLevel level, LobbyRange.Label l) {
        Display.TextDisplay td = EntityType.TEXT_DISPLAY.create(level);
        if (td == null) return;
        Component text = l.arg() >= 0 ? Component.translatable(l.key(), l.arg()) : Component.translatable(l.key());
        CompoundTag t = td.saveWithoutId(new CompoundTag());
        t.putString("text", Component.Serializer.toJson(text));
        t.putString("billboard", "center");
        t.putInt("line_width", 260);
        t.putFloat("view_range", 2F);
        t.putInt("background", 0x90000000);
        CompoundTag tr = new CompoundTag();
        tr.put("left_rotation", floats(0F, 0F, 0F, 1F));
        tr.put("right_rotation", floats(0F, 0F, 0F, 1F));
        tr.put("translation", floats(0F, 0F, 0F));
        tr.put("scale", floats(l.scale(), l.scale(), l.scale()));
        t.put("transformation", tr);
        td.load(t);
        td.moveTo(l.x(), l.y(), l.z(), 0F, 0F);
        td.addTag(LABEL_TAG);
        td.addTag(LABEL_VERSION_TAG);
        WarfareData.of(td).putBoolean(WarfareKeys.MAIN_ZONE_EXEMPT, true);
        level.addFreshEntity(td);
    }

    private static ListTag floats(float... v) {
        ListTag l = new ListTag();
        for (float f : v) l.add(FloatTag.valueOf(f));
        return l;
    }

    /** Подпись прошлой версии раскладки — не пускать в мир (новая уже стоит). */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent e) {
        if (e.getLevel().isClientSide()) return;
        var tags = e.getEntity().getTags();
        if (tags.contains(LABEL_TAG) && !tags.contains(LABEL_VERSION_TAG)) e.setCanceled(true);
        // машина танкодрома из прошлого запуска (сохранилась с миром) — хозяина у неё уже нет
        if (isVehicle(e.getEntity()) && !tracked(e.getEntity().getUUID())) e.setCanceled(true);
    }

    /**
     * В лобби игрок игрока не ранит (pvp на лобби включён ради дуэлей): кит со стрельбища в хабе не убивает. Бой —
     * только в «Дуэлях» ({@link DuelService#onAttack} решает за дуэлянтов раньше, с {@code HIGHEST}). Свои гранаты,
     * падение, мишени и техника — как были.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onAttack(LivingAttackEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer v) || !active()) return;
        ServerPlayer c = culprit(e.getSource(), v);
        if (c == null || c == v || DuelService.inDuel(v) || DuelService.inDuel(c)) return;
        e.setCanceled(true);
        PlayerFeedback.deny(c, "pwpwarfare.lobby_range.no_pvp");
    }

    /** Кто из игроков ранит: стрелок, хозяин заряда или водитель машины (наезд, снаряд без хозяина). */
    private static ServerPlayer culprit(DamageSource src, ServerPlayer v) {
        ServerPlayer c = DamageOwner.of(src, v.server);
        if (c != null) return c;
        Entity by = src.getEntity() != null ? src.getEntity() : src.getDirectEntity();
        if (by == null || by instanceof ServerPlayer) return null;
        Entity root = by.getRootVehicle();
        if (root.getControllingPassenger() instanceof ServerPlayer d) return d;
        for (Entity pass : root.getIndirectPassengers()) if (pass instanceof ServerPlayer d) return d;
        return null;
    }

    /** Гранаты и трубы на стрельбище блоки лобби не ломают. */
    @SubscribeEvent
    public static void onDetonate(ExplosionEvent.Detonate e) {
        if (e.getLevel().isClientSide() || !active()) return;
        e.getAffectedBlocks().clear();
    }

    private static Path flagFile(ServerLevel level) {
        return level.getServer()
                .getWorldPath(LevelResource.ROOT)
                .resolve("data")
                .resolve("pwp_lobby_range.txt");
    }

    /** {версия, высота земли} или null. */
    private static int[] readFlag(Path flag) {
        try {
            if (!Files.exists(flag)) return null;
            String[] p = Files.readString(flag, StandardCharsets.UTF_8).trim().split("\\s+");
            if (p.length < 2) return null;
            return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1])};
        } catch (Exception ex) {
            LOG.warn("Стрельбище лобби: метка {} не прочитана — строю заново", flag, ex);
            return null;
        }
    }

    private static void writeFlag(Path flag, int groundY) {
        try {
            Files.createDirectories(flag.getParent());
            Files.writeString(flag, LobbyRange.VERSION + " " + groundY + "\n", StandardCharsets.UTF_8);
        } catch (Exception ex) {
            LOG.warn("Стрельбище лобби: метка {} не записана — при перезапуске построю снова", flag, ex);
        }
    }

    // ================================================================ киты из core

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !active()) return;
        MinecraftServer server = e.getServer();
        long now = GameClock.serverTicks(server);
        repair(server.overworld(), now);
        if (now % UPKEEP_PERIOD == 0) upkeep(server, now);
        if (loading || now < nextLoad) return;
        loading = true;
        attempts++;
        ServerThread.thenOnServer(fetchAll(), server, got -> {
            loading = false;
            long t = GameClock.serverTicks(server);
            var kits = got == null ? null : got.kits();
            if (kits == null || kits.isEmpty()) {
                long delay = Backoff.delay(attempts, RETRY_TICKS, RETRY_MAX_TICKS);
                nextLoad = t + delay;
                if (Backoff.loud(attempts))
                    LOG.warn(
                            "Стрельбище лобби: киты не загружены из core (попытка {}), повтор через {} с",
                            attempts,
                            delay / 20);
                return;
            }
            KITS.clear();
            KITS.putAll(kits);
            VEHICLES.clear();
            got.vehicles().forEach((f, m) -> {
                Map<String, FactionVehicleData> g = new LinkedHashMap<>();
                m.forEach((name, v) -> {
                    if (isGround(v)) g.put(name, v);
                });
                if (!g.isEmpty()) VEHICLES.put(f, g);
            });
            HULL_POOL.clear();
            got.vehicles().forEach((f, m) -> m.forEach((name, v) -> HULL_POOL.put(f + "/" + name, v)));
            attempts = 0;
            nextLoad = t + REFRESH_TICKS;
            int n = kits.values().stream().mapToInt(Map::size).sum();
            LOG.info("Стрельбище лобби: загружено — {} фракций, {} ролей, {} машин", kits.size(), n, HULL_POOL.size());
        });
    }

    // ================================================================ починка

    /**
     * Площадку ломают гранаты (мод взрывов рушит блоки мимо {@code ExplosionEvent}), снаряды SBW, творческий режим —
     * сервер по кругу сверяет поле с раскладкой ({@link LobbyRange#materialAt}) и возвращает сломанное: по
     * {@link #REPAIR_COLUMNS} столбцов за тик (проход поля ≈ 20 с), между проходами — {@link #REPAIR_PAUSE_TICKS}.
     */
    private static void repair(ServerLevel level, long now) {
        if (plan == null || now < repairAt) return;
        List<LobbyRange.Area> areas = plan.areas();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int n = 0;
        while (n < REPAIR_COLUMNS && repairArea < areas.size()) {
            LobbyRange.Area a = areas.get(repairArea);
            if (repairCursor >= a.columns()) {
                repairArea++;
                repairCursor = 0;
                continue;
            }
            int w = a.x1() - a.x0() + 1;
            int x = a.x0() + (int) (repairCursor % w);
            int z = a.z0() + (int) (repairCursor / w);
            repairCursor++;
            n++;
            // столбец без загруженного чанка не трогать: setBlock загрузил бы его (а то и сгенерировал)
            if (!level.hasChunkAt(pos.set(x, plan.groundY(), z))) continue;
            for (int y = plan.fieldMinY(); y <= plan.fieldMaxY(); y++) {
                LobbyRange.Material m = plan.materialAt(x, y, z);
                if (m == null) continue;
                BlockState want = block(m).defaultBlockState();
                pos.set(x, y, z);
                BlockState have = level.getBlockState(pos);
                if (have == want) continue;
                // трава под валом/стеной сама становится землёй (и обратно, открывшись) — это не поломка, иначе
                // починка вечно спорит со случайными тиками
                if (m == LobbyRange.Material.GROUND && have.is(Blocks.DIRT)) continue;
                if (repaired == 0) repairSample = x + "," + y + "," + z + " " + have.getBlock() + "→" + m;
                level.setBlock(pos, want, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                repaired++;
            }
        }
        if (repairArea < areas.size()) return;
        if (repaired > 0) LOG.info("Стрельбище лобби: починено блоков — {} (первый: {})", repaired, repairSample);
        restoreLabels(level);
        repairArea = 0;
        repairCursor = 0;
        repaired = 0;
        repairAt = now + REPAIR_PAUSE_TICKS;
    }

    /**
     * Подписи, которых нет (убрали командой, снесли), — поставить заново. Только там, где сущности чанка уже загружены
     * ({@code isPositionEntityTicking}): иначе подпись с диска ещё не пришла, и встали бы две.
     */
    private static void restoreLabels(ServerLevel level) {
        int n = 0;
        for (LobbyRange.Label l : plan.labels()) {
            if (!level.isPositionEntityTicking(BlockPos.containing(l.x(), l.y(), l.z()))) continue;
            AABB box = new AABB(l.x() - 0.5, l.y() - 0.5, l.z() - 0.5, l.x() + 0.5, l.y() + 0.5, l.z() + 0.5);
            if (!level.getEntitiesOfClass(
                            Display.TextDisplay.class, box, e -> e.getTags().contains(LABEL_VERSION_TAG))
                    .isEmpty()) continue;
            spawnLabel(level, l);
            n++;
        }
        if (n > 0) LOG.info("Стрельбище лобби: возвращено подписей — {}", n);
    }

    /** Все фракции core: их киты и наземная техника; ошибка — null. */
    private static CompletableFuture<Loaded> fetchAll() {
        return CoreApi.getFactions()
                .thenCompose(fr -> {
                    List<String> factions = new ArrayList<>();
                    if (fr != null && fr.has("data") && fr.get("data").isJsonArray())
                        fr.getAsJsonArray("data").forEach(x -> factions.add(x.getAsString()));
                    List<CompletableFuture<JsonObject>> kitCalls = new ArrayList<>();
                    List<CompletableFuture<JsonObject>> vehCalls = new ArrayList<>();
                    for (String f : factions) {
                        kitCalls.add(CoreApi.getFactionKits(f));
                        // техника не загрузилась — киты всё равно нужны
                        vehCalls.add(CoreApi.getFactionVehicles(f).exceptionally(ex -> null));
                    }
                    List<CompletableFuture<JsonObject>> all = new ArrayList<>(kitCalls);
                    all.addAll(vehCalls);
                    return CompletableFuture.allOf(all.toArray(CompletableFuture[]::new))
                            .thenApply(v -> {
                                Map<String, Map<String, WarfareWorldData.KitInfo>> kits = new LinkedHashMap<>();
                                Map<String, Map<String, FactionVehicleData>> veh = new LinkedHashMap<>();
                                for (int i = 0; i < factions.size(); i++) {
                                    String f = factions.get(i).toLowerCase(java.util.Locale.ROOT);
                                    Map<String, WarfareWorldData.KitInfo> k =
                                            parse(kitCalls.get(i).join());
                                    if (!k.isEmpty()) kits.put(f, k);
                                    Map<String, FactionVehicleData> g =
                                            poolVehicles(vehCalls.get(i).join());
                                    if (!g.isEmpty()) veh.put(f, g);
                                }
                                return new Loaded(kits, veh);
                            });
                })
                .handle((r, err) -> {
                    if (err != null) LOG.debug("Стрельбище лобби: запрос китов и техники", err);
                    return r;
                });
    }

    /** Машины пула с сущностью, и авиация (она — только мишени: см. {@link #isGround}). */
    private static Map<String, FactionVehicleData> poolVehicles(JsonObject response) {
        Map<String, FactionVehicleData> out = new LinkedHashMap<>();
        try {
            for (var e : WarfareWorldData.parseFactionVehicles("BLUE", response).entrySet()) {
                FactionVehicleData v = e.getValue();
                if (v.vehicleId == null || v.vehicleId.isBlank()) continue;
                out.put(e.getKey(), v);
            }
        } catch (RuntimeException ex) {
            com.pwp.api.util.LogOnce.warn(LOG, "LobbyRange:veh", "Стрельбище лобби: пул техники не разобран", ex);
        }
        return out;
    }

    /** Машину берут на площадку только наземную: вертолётам на плоском лобби тесно, а летать над хабом нельзя. */
    private static boolean isGround(FactionVehicleData v) {
        return !com.pigeostudios.pwp.warfare.vehicles.VehicleCategory.isAir(v.category);
    }

    private static Map<String, WarfareWorldData.KitInfo> parse(JsonObject response) {
        Map<String, WarfareWorldData.KitInfo> out = new LinkedHashMap<>();
        if (response == null || !response.has("data") || !response.get("data").isJsonArray()) return out;
        for (var el : response.getAsJsonArray("data")) {
            try {
                WarfareWorldData.KitInfo k = WarfareWorldData.KitInfo.loadFromJson(el.getAsJsonObject());
                out.put(k.name, k);
            } catch (RuntimeException ex) {
                com.pwp.api.util.LogOnce.warn(LOG, "LobbyRange:kit", "Стрельбище лобби: кит не разобран", ex);
            }
        }
        return out;
    }

    /** Для экрана: где игрок, фракции, их роли и машины (только имена: снаряжение и машины строит сервер). */
    static JsonObject menu(ServerPlayer p) {
        JsonObject o = new JsonObject();
        o.addProperty("active", active());
        o.addProperty("ready", !KITS.isEmpty());
        LobbyRange.Zone zone = plan == null ? null : plan.zoneAt(p.getBlockX(), p.getBlockZ());
        o.addProperty("zone", zone == null ? "" : zone.name());
        Owned own = OWNED.get(p.getUUID());
        o.addProperty("myVehicle", own == null ? "" : own.name);
        o.addProperty("pads", LobbyRange.PAD_COUNT);
        o.addProperty("layout", layout.name());
        o.addProperty("padsBusy", OWNED.size());
        JsonArray factions = new JsonArray();
        for (var f : KITS.entrySet()) {
            JsonObject fo = new JsonObject();
            fo.addProperty("id", f.getKey());
            JsonArray kits = new JsonArray();
            for (WarfareWorldData.KitInfo k : f.getValue().values()) {
                JsonObject ko = new JsonObject();
                ko.addProperty("name", k.name);
                ko.addProperty("category", k.category == null ? "" : k.category);
                kits.add(ko);
            }
            fo.add("kits", kits);
            JsonArray vehicles = new JsonArray();
            for (var v : VEHICLES.getOrDefault(f.getKey(), Map.of()).entrySet()) {
                JsonObject vo = new JsonObject();
                vo.addProperty("name", v.getKey());
                FactionVehicleData d = v.getValue();
                vo.addProperty(
                        "display", d.displayName == null || d.displayName.isBlank() ? v.getKey() : d.displayName);
                vo.addProperty("category", d.category == null ? "" : d.category);
                vehicles.add(vo);
            }
            fo.add("vehicles", vehicles);
            factions.add(fo);
        }
        o.add("factions", factions);
        return o;
    }

    /** Кит роли {@code kitName} фракции {@code faction} из загруженных или null (дуэли — {@link DuelService}). */
    static WarfareWorldData.KitInfo kitInfo(String faction, String kitName) {
        Map<String, WarfareWorldData.KitInfo> kits = KITS.get(faction);
        return kits == null ? null : kits.get(kitName);
    }

    /** Киты загружены из core. */
    static boolean kitsReady() {
        return !KITS.isEmpty();
    }

    /** Фракции и их роли (без техники) — для меню дуэлей. */
    static JsonArray kitFactions() {
        JsonArray factions = new JsonArray();
        for (var f : KITS.entrySet()) {
            JsonObject fo = new JsonObject();
            fo.addProperty("id", f.getKey());
            JsonArray kits = new JsonArray();
            for (WarfareWorldData.KitInfo k : f.getValue().values()) {
                JsonObject ko = new JsonObject();
                ko.addProperty("name", k.name);
                kits.add(ko);
            }
            fo.add("kits", kits);
            factions.add(fo);
        }
        return factions;
    }

    // ================================================================ снаряжение

    /** Выдать кит фракции и бесконечный ящик патронов (инвентарь лобби заменяется). */
    static void take(ServerPlayer p, String faction, String kitName) {
        if (!active()) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.lobby_only");
            return;
        }
        if (p.isSpectator() || DuelService.denyInDuel(p)) return;
        if (cooling(p)) return;
        Map<String, WarfareWorldData.KitInfo> kits = KITS.get(faction);
        WarfareWorldData.KitInfo kit = kits == null ? null : kits.get(kitName);
        if (kit == null) {
            PlayerFeedback.deny(
                    p, KITS.isEmpty() ? "pwpwarfare.lobby_range.not_ready" : "pwpwarfare.lobby_range.no_kit");
            return;
        }
        ResupplyHandler.applyKitToPlayer(p, kit);
        ItemStack box = ammoBox();
        if (!box.isEmpty() && !p.getInventory().add(box))
            LOG.debug("Стрельбище лобби: ящику патронов нет места у {}", p.getScoreboardName());
        PlayerFeedback.info(p, "pwpwarfare.lobby_range.taken", KitAccess.displayName(kitName));
    }

    /** Сдать снаряжение: пустой инвентарь, кита нет. */
    static void strip(ServerPlayer p) {
        if (!active()) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.lobby_only");
            return;
        }
        if (DuelService.denyInDuel(p) || cooling(p)) return;
        p.getInventory().clearContent();
        ResupplyHandler.clearCurios(p);
        WarfareData.of(p).remove(WarfareKeys.CURRENT_KIT);
        KitUtil.syncMyKit(p);
        PlayerFeedback.info(p, "pwpwarfare.lobby_range.stripped");
    }

    private static boolean cooling(ServerPlayer p) {
        long now = GameClock.serverTicks(p.getServer());
        Long until = COOLDOWN.get(p.getUUID());
        if (until != null && now < until) return true;
        COOLDOWN.put(p.getUUID(), now + TAKE_COOLDOWN_TICKS);
        return false;
    }

    /** Ящик патронов TaCZ «на все калибры, бесконечный» (как в креативе). Нет TaCZ — пусто. */
    static ItemStack ammoBox() {
        Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation("tacz", "ammo_box"));
        if (item == null || item == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        ItemStack st = new ItemStack(item);
        st.getOrCreateTag().putBoolean("Creative", true);
        st.getOrCreateTag().putBoolean("AllTypeCreative", true);
        return st;
    }

    // ================================================================ зоны

    /** Перенести в зону лобби (кнопки карточки). Из машины — сначала высадить. */
    static void goZone(ServerPlayer p, LobbyRange.Zone zone) {
        if (!active() || plan == null) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.lobby_only");
            return;
        }
        if (p.isSpectator() || DuelService.denyInDuel(p) || moving(p)) return;
        if (p.isPassenger()) p.stopRiding();
        double[] at = plan.spawn(zone);
        p.teleportTo(p.serverLevel(), at[0], at[1], at[2], (float) at[3], 0F);
        p.fallDistance = 0;
        PlayerFeedback.info(p, "pwpwarfare.lobby_range.moved." + zone.name().toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean moving(ServerPlayer p) {
        long now = GameClock.serverTicks(p.getServer());
        Long until = MOVE_COOLDOWN.get(p.getUUID());
        if (until != null && now < until) return true;
        MOVE_COOLDOWN.put(p.getUUID(), now + MOVE_COOLDOWN_TICKS);
        return false;
    }

    // ================================================================ танкодром

    /** Машина танкодрома лобби (метка {@link WarfareKeys#LOBBY_VEHICLE}). */
    public static boolean isVehicle(Entity e) {
        return e != null && WarfareData.of(e).contains(WarfareKeys.LOBBY_VEHICLE);
    }

    /** Вид машины танкодрома (категория пула) — для рекорда трассы; не машина лобби — "". */
    public static String kind(Entity e) {
        return isVehicle(e) ? WarfareData.of(e).getString(WarfareKeys.LOBBY_VEHICLE_KIND) : "";
    }

    private static boolean tracked(UUID vehicle) {
        for (Owned o : OWNED.values()) if (o.vehicle.equals(vehicle)) return true;
        return false;
    }

    /**
     * Мишень нужного вида из пулов всех фракций (пусто — любая наземная), {@code variant}-я из подходящих — каждая
     * новая мишень на месте другая; пулы не загружены — null.
     */
    static FactionVehicleData hullFor(String category, int variant) {
        return HULL_POOL.isEmpty() ? null : RangeService.pickHull(HULL_POOL, category == null ? "" : category, variant);
    }

    /** Раскладка мишеней танкодрома сейчас. */
    static LobbyRange.Layout layout() {
        return layout;
    }

    /**
     * Сменить раскладку мишеней танкодрома (карточка «Стрельбище»): одна на всех, между сменами —
     * {@link #LAYOUT_COOLDOWN_TICKS}. Кто на танкодроме — видят строку, кто и на что сменил.
     */
    static void setLayout(ServerPlayer p, LobbyRange.Layout next) {
        if (!active() || plan == null) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.lobby_only");
            return;
        }
        if (p.isSpectator() || DuelService.denyInDuel(p)) return;
        Component name = Component.translatable(
                "gui.pwpwarfare.lobby_range.layout." + next.name().toLowerCase(java.util.Locale.ROOT));
        if (next == layout) {
            PlayerFeedback.info(p, "pwpwarfare.lobby_range.layout_same", name);
            return;
        }
        long now = GameClock.serverTicks(p.getServer());
        if (now < layoutUntil) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.layout_wait", (layoutUntil - now + 19) / 20);
            return;
        }
        layoutUntil = now + LAYOUT_COOLDOWN_TICKS;
        layout = next;
        RangeService.setLobbyLayout(p.serverLevel(), next);
        for (ServerPlayer o : p.getServer().getPlayerList().getPlayers()) {
            if (o != p && plan.zoneAt(o.getBlockX(), o.getBlockZ()) != LobbyRange.Zone.TANKS) continue;
            PlayerFeedback.info(o, "pwpwarfare.lobby_range.layout_set", name, p.getDisplayName());
        }
    }

    /**
     * Машину {@code name} фракции {@code faction} — на свободную площадку танкодрома, игрока — за руль. Одна машина на
     * игрока: прежняя убирается. Все площадки заняты — отказ с причиной.
     */
    static void takeVehicle(ServerPlayer p, String faction, String name) {
        if (!active() || plan == null) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.lobby_only");
            return;
        }
        if (p.isSpectator() || DuelService.denyInDuel(p) || moving(p)) return;
        FactionVehicleData data = VEHICLES.getOrDefault(faction, Map.of()).get(name);
        if (data == null) {
            PlayerFeedback.deny(
                    p, VEHICLES.isEmpty() ? "pwpwarfare.lobby_range.not_ready" : "pwpwarfare.lobby_range.no_vehicle");
            return;
        }
        ServerLevel level = p.serverLevel();
        if (p.isPassenger()) p.stopRiding();
        removeOwned(level, p.getUUID());
        LobbyRange.Pad pad = freePad(level);
        if (pad == null) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.pads_busy");
            return;
        }
        Entity en = createVehicle(level, data, pad, p);
        if (en == null) {
            PlayerFeedback.deny(p, "pwpwarfare.lobby_range.no_vehicle");
            return;
        }
        long now = GameClock.serverTicks(level.getServer());
        String shown = data.displayName == null || data.displayName.isBlank() ? name : data.displayName;
        OWNED.put(p.getUUID(), new Owned(en.getUUID(), shown, now));
        level.addFreshEntity(en);
        // к машине и сразу за руль; не вышло (у машины свои правила посадки) — рядом, сядет сам
        p.teleportTo(level, pad.x(), plan.groundY() + 1, pad.z() + LobbyRange.PAD_SIZE / 2.0 + 2, 180F, 0F);
        boolean seated = p.startRiding(en);
        PlayerFeedback.info(
                p, seated ? "pwpwarfare.lobby_range.vehicle_taken" : "pwpwarfare.lobby_range.vehicle_ready", shown);
    }

    private static Entity createVehicle(
            ServerLevel level, FactionVehicleData data, LobbyRange.Pad pad, ServerPlayer p) {
        ResourceLocation rl = ResourceLocation.tryParse(data.vehicleId.trim());
        EntityType<?> type = rl == null ? null : ForgeRegistries.ENTITY_TYPES.getValue(rl);
        Entity en = type == null ? null : type.create(level);
        if (en == null) {
            LOG.warn("Танкодром лобби: машина «{}» не создаётся", data.vehicleId);
            return null;
        }
        en.moveTo(pad.x(), plan.groundY() + 1.2, pad.z(), pad.yaw(), 0F);
        en.setYHeadRot(pad.yaw());
        VehicleSpawning.applySkin(en, data.skin);
        WarfareData d = WarfareData.of(en);
        d.putString(WarfareKeys.LOBBY_VEHICLE, p.getStringUUID());
        d.putString(
                WarfareKeys.LOBBY_VEHICLE_KIND,
                data.category == null ? "" : data.category.toUpperCase(java.util.Locale.ROOT));
        d.putBoolean(WarfareKeys.MAIN_ZONE_EXEMPT, true);
        // БК машины — как в пуле (слоты 1–32), запомнить для «Починить»
        ListTag loadout = new ListTag();
        for (int i = 0; i < 32; i++) {
            ItemStack st = data.inventory.get(i + 1);
            if (st.isEmpty()) continue;
            CompoundTag t = new CompoundTag();
            t.putByte("Slot", (byte) i);
            st.save(t);
            loadout.add(t);
        }
        d.put(WarfareKeys.INITIAL_LOADOUT, loadout);
        refill(en);
        if (en instanceof net.minecraft.world.entity.LivingEntity living) living.setHealth(living.getMaxHealth());
        return en;
    }

    /** БК машины — снова как при выдаче. */
    private static void refill(Entity en) {
        ItemStack[] slots = new ItemStack[32];
        java.util.Arrays.fill(slots, ItemStack.EMPTY);
        for (var tag : WarfareData.of(en).getList(WarfareKeys.INITIAL_LOADOUT)) {
            if (!(tag instanceof CompoundTag t)) continue;
            int slot = t.getByte("Slot");
            if (slot >= 0 && slot < 32) slots[slot] = ItemStack.of(t);
        }
        en.getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER)
                .ifPresent(h -> {
                    if (!(h instanceof net.minecraftforge.items.IItemHandlerModifiable m)) return;
                    // не больше слотов, чем у машины (у части их 9)
                    int n = Math.min(32, m.getSlots());
                    for (int i = 0; i < n; i++) m.setStackInSlot(i, slots[i].copy());
                });
    }

    /** Свободная площадка: на ней нет ни машины, ни мишени. */
    private static LobbyRange.Pad freePad(ServerLevel level) {
        double half = LobbyRange.PAD_SIZE / 2.0 + 1;
        for (LobbyRange.Pad pad : LobbyRange.pads()) {
            AABB box = new AABB(
                    pad.x() - half, plan.groundY(), pad.z() - half, pad.x() + half, plan.groundY() + 6, pad.z() + half);
            if (level.getEntities(
                            (Entity) null,
                            box,
                            e -> isVehicle(e)
                                    || e instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity)
                    .isEmpty()) return pad;
        }
        return null;
    }

    /** J «Починить»: прочность и БК как при выдаче. Подбитую не чинят — её уберут и возьмут новую. */
    static void repairVehicle(ServerPlayer p, Entity v) {
        if (VehicleLossEvents.isWreck(v)) {
            PlayerFeedback.deny(p, "pwpwarfare.range.wreck");
            return;
        }
        if (v instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity ve)
            ve.setHealth(ve.getMaxHealth());
        refill(v);
        PlayerFeedback.info(p, "pwpwarfare.range.repaired");
    }

    /** J «Вернуть»: машина уходит, площадка свободна — новую берут в карточке. */
    static void returnVehicle(ServerPlayer p, Entity v) {
        OWNED.values().removeIf(o -> o.vehicle.equals(v.getUUID()));
        v.ejectPassengers();
        VehicleActionService.removeQuietly(v);
        PlayerFeedback.info(p, "pwpwarfare.lobby_range.vehicle_returned");
    }

    private static void removeOwned(ServerLevel level, UUID owner) {
        Owned o = OWNED.remove(owner);
        if (o == null) return;
        Entity v = level.getEntity(o.vehicle);
        if (v != null) {
            v.ejectPassengers();
            VehicleActionService.removeQuietly(v);
        }
    }

    /**
     * Раз в секунду: машина уходит, если хозяин вышел, она уехала с танкодрома (на хаб и к пехоте не заезжают),
     * брошена без экипажа {@link #VEHICLE_IDLE_TICKS} или подбита ({@link #WRECK_TICKS} после).
     */
    private static void upkeep(MinecraftServer server, long now) {
        if (OWNED.isEmpty()) return;
        ServerLevel level = server.overworld();
        for (Iterator<Map.Entry<UUID, Owned>> it = OWNED.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            Owned o = e.getValue();
            ServerPlayer owner = server.getPlayerList().getPlayer(e.getKey());
            Entity v = level.getEntity(o.vehicle);
            if (v == null || v.isRemoved()) {
                // не загружена (уехала туда, где нет игроков) — подождём; хозяина нет — забыть
                if (owner == null) it.remove();
                continue;
            }
            String why = null;
            if (owner == null) why = "";
            else if (!LobbyRange.inTankZone(v.getX(), v.getZ())) why = "pwpwarfare.lobby_range.vehicle_left";
            else if (VehicleLossEvents.isWreck(v)) {
                if (o.wreckSince < 0) o.wreckSince = now;
                if (now - o.wreckSince >= WRECK_TICKS) why = "pwpwarfare.lobby_range.vehicle_wrecked";
            } else if (!v.getPassengers().isEmpty()) o.lastUsed = now;
            else if (now - o.lastUsed >= VEHICLE_IDLE_TICKS) why = "pwpwarfare.lobby_range.vehicle_idle";
            if (why == null) continue;
            it.remove();
            v.ejectPassengers();
            VehicleActionService.removeQuietly(v);
            if (owner != null && !why.isEmpty()) PlayerFeedback.deny(owner, why);
        }
    }
}
