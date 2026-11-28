package com.pigeostudios.sbwchunkload.config;

import java.util.List;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Серверный конфиг (world/serverconfig/sbwchunkload-server.toml).
 *
 * <p>Для обычного игрока здесь есть только три вещи, которые реально нужно
 * трогать: включение, режим нагрузки (команда /sbwcl mode) и отладка.
 * Остальные ключи — защиты и тонкая настройка; их можно не открывать.</p>
 *
 * <p>Интервалы обновления и упреждения по профилям снарядов (пули, ракеты,
 * тяжёлые снаряды, бомбы) больше не вынесены в конфиг: это внутренняя
 * реализация {@link com.pigeostudios.sbwchunkload.classifier.ProjectileProfile}.
 * Двенадцать ключей (bullet, rocket, heavy, ballistic) удалены как лишний
 * шум, поведение по умолчанию не изменилось.</p>
 */
public class ChunkLoadingConfig {

    public static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();
    public static ForgeConfigSpec SPEC;

    /** Мастер-выключатель. */
    public static final ForgeConfigSpec.BooleanValue ENABLED = BUILDER.comment(
                    "Master toggle: chunk loading for projectiles of supported mods")
            .define("enabled", true);

    /** Трекинг pointblank (FCL-трубы). */
    public static final ForgeConfigSpec.BooleanValue TRACK_POINTBLANK = BUILDER.comment(
                    "Track PointBlank (FCL) projectile entities: RPG-7V2, RPG-26, M72, AT4,",
                    "SMAW, Carl Gustaf rockets etc. (anything implementing ProjectileLike)")
            .define("trackPointblankProjectiles", true);

    /** Трекинг TaCZ bullets (optional integration, no hard dependency). */
    public static final ForgeConfigSpec.BooleanValue TRACK_TACZ = BUILDER.comment(
                    "Track TaCZ 1.20.1 kinetic bullets (EntityKineticBullet and subclasses).",
                    "TaCZ is optional: if the mod is absent this setting does nothing.")
            .define("trackTaczProjectiles", true);

    /** Трекинг дополнительных снарядов аддонов. */
    public static final ForgeConfigSpec.BooleanValue TRACK_EXTRA_PROJECTILES = BUILDER.comment(
                    "Track projectiles listed in extraProjectileClasses or matching",
                    "extraProjectilePackagePrefixes. Disable this if you only want built-in integrations.")
            .define("trackExtraProjectiles", true);

    /** Явный список классов снарядов аддонов. */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> EXTRA_PROJECTILE_CLASSES = BUILDER.comment(
                    "Fully qualified class names of additional projectile entities (addons).",
                    "Example: [\"com.example.gunmod.entity.MyBullet\"]",
                    "Subclasses of the listed classes are tracked too.")
            .defineListAllowEmpty("extraProjectileClasses", List.of(), o -> o instanceof String);

    /** Префиксы пакетов снарядов аддонов. */
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> EXTRA_PROJECTILE_PREFIXES = BUILDER.comment(
                    "Package prefixes used as a fallback for addon projectiles.",
                    "Only entities that extend net.minecraft.world.entity.projectile.Projectile",
                    "are classified through a prefix. Default covers PointBlank/FCL and TaCZ forks.",
                    "Example: [\"com.example.gunmod.entity.\"]")
            .defineListAllowEmpty(
                    "extraProjectilePackagePrefixes",
                    List.of("com.vicmatskiv.pointblank.", "com.tacz.guns.entity."),
                    o -> o instanceof String);

    /** Трекинг SBW-снарядов. */
    public static final ForgeConfigSpec.BooleanValue TRACK_SBW = BUILDER.comment(
                    "Track SuperbWarfare projectiles: NURS rockets, guided missiles, bombs,",
                    "auto-cannon shells and 7.62/12.7 bullets (incl. FCP/VVP/DragonRise vehicles)")
            .define("trackSbwProjectiles", true);

    /** Smart-режим: тикет только если чанк реально не тикается. */
    public static final ForgeConfigSpec.BooleanValue SMART_CHUNK_LOADING = BUILDER.comment(
                    "Smart mode: place chunk tickets ONLY when the chunk ahead is not entity-ticking",
                    "(isPositionEntityTicking, NOT isLoaded - between view and sim distance chunks are",
                    "loaded but entities in them do not tick, projectiles freeze there).",
                    "Projectiles flying through already-ticking terrain never touch tickets.")
            .define("smartChunkLoading", true);

    /** Адаптивное упреждение по скорости. */
    public static final ForgeConfigSpec.BooleanValue ADAPTIVE_LOOKAHEAD = BUILDER.comment(
                    "Adaptive lookahead: lookahead grows with projectile speed",
                    "(speed x refreshInterval x predictionMultiplier), clamped to profile min/max")
            .define("adaptiveLookahead", true);

    /** Дедуп продлений тикета на один чанк. */
    public static final ForgeConfigSpec.IntValue TICKET_INTERVAL_TICKS = BUILDER.comment(
                    "Dedup: place a ticket on the same chunk at most once per N ticks",
                    "(chunk-level, shared ticket value - one record per chunk regardless of projectile count)")
            .defineInRange("ticketIntervalTicks", 2, 1, 20);

    /** База упреждения для «обычных» снарядов (минимум для ракет). */
    public static final ForgeConfigSpec.IntValue LOOKAHEAD_BLOCKS = BUILDER.comment(
                    "Base lookahead: how far ahead of the projectile the chunk gets loaded (blocks).",
                    "With adaptiveLookahead=true this is the minimum for SLOW_LINEAR/BALLISTIC.")
            .defineInRange("lookaheadBlocks", 16, 4, 128);

    /** ТТЛ записи в кэше. Сам тикет снимается сразу, запись живёт для дедупликации. */
    public static final ForgeConfigSpec.IntValue TICKET_TTL_TICKS = BUILDER.comment(
                    "How long a TicketEntry with refCount=0 stays in the cache before being dropped.",
                    "The vanilla region ticket itself is removed immediately when refCount reaches 0;",
                    "the cache record is kept only to deduplicate future tickets for the same chunk.")
            .defineInRange("ticketTTLTicks", 200, 40, 1200);

    /** Множитель упреждения: скорость x интервал x predictionMultiplier. */
    public static final ForgeConfigSpec.DoubleValue PREDICTION_MULTIPLIER = BUILDER.comment(
                    "Prediction multiplier: lookahead = speed x refreshInterval x predictionMultiplier",
                    "(when adaptiveLookahead=true), so the projectile never outflies the loaded corridor")
            .defineInRange("predictionMultiplier", 1.5, 1.0, 4.0);

    /** Ширина коридора в чанках (1 = линия, 2 = линия + соседний слой). */
    public static final ForgeConfigSpec.IntValue CORRIDOR_WIDTH = BUILDER.comment(
                    "Corridor width in chunks: 1 = single-chunk line along the trajectory,",
                    "2 = line plus one adjacent chunk layer (helps fast shells that sway)")
            .defineInRange("corridorWidth", 1, 1, 3);

    /** Debug-режим: периодический лог статистики в консоль. */
    public static final ForgeConfigSpec.BooleanValue DEBUG = BUILDER.comment(
                    "Debug: periodic statistics log + verbose tracking messages")
            .define("debug", false);

    // ===== Защиты (лимиты трекинга) =====

    /** Максимальная дальность трека от точки спавна (блоки, по XZ). */
    public static final ForgeConfigSpec.IntValue MAX_TRACK_DISTANCE_BLOCKS = BUILDER.comment(
                    "Hard cap: how far from the spawn point one projectile may load chunks (blocks, XZ).",
                    "Beyond this the projectile is dropped from tracking and its tickets expire.")
            .defineInRange("maxTrackDistanceBlocks", 2000, 256, 8192);

    /** Максимальное время трека (тики). */
    public static final ForgeConfigSpec.IntValue MAX_TRACK_AGE_TICKS = BUILDER.comment(
                    "Hard cap: how long one projectile may be tracked (ticks), even if it is still",
                    "inside the distance cap (for example, circling guided missiles).")
            .defineInRange("maxTrackAgeTicks", 1200, 100, 72000);

    /** Максимум одновременно трекаемых снарядов. */
    public static final ForgeConfigSpec.IntValue MAX_TRACKED_PROJECTILES = BUILDER.comment(
                    "Hard cap: max concurrently tracked projectiles. New ones are ignored beyond",
                    "this (spam protection: machine-gun bursts into the horizon).")
            .defineInRange("maxTrackedProjectiles", 300, 1, 1000);

    /** Максимум активных тикетов (уникальных чанков под тикетом). */
    public static final ForgeConfigSpec.IntValue MAX_ACTIVE_TICKETS = BUILDER.comment(
                    "Hard cap: max chunks held by tickets at once. New tickets are not placed",
                    "beyond this (existing ones are still refreshed).")
            .defineInRange("maxActiveTickets", 512, 1, 4096);

    /** Стационарный детект: сколько обновлений подряд скорость ~0, чтобы снять снаряд. */
    public static final ForgeConfigSpec.IntValue STATIONARY_THRESHOLD = BUILDER.comment(
                    "Stationary drop: after this many consecutive updates with near-zero speed the",
                    "projectile is dropped (landed grenades and stuck rockets).")
            .defineInRange("stationaryThresholdUpdates", 10, 2, 100);

    // ===== Дроны (PWP): SBW DroneEntity и наследники (uncomplicated-fpv FPV/Mavic, дроны PWP) =====

    /** Трекинг дронов: чанки дрона В ВОЗДУХЕ остаются entity-ticking. */
    public static final ForgeConfigSpec.BooleanValue TRACK_DRONES = BUILDER.comment(
                    "Track Superb Warfare drone entities and subclasses (uncomplicated-fpv FPV/Mavic,",
                    "PWP drones): keep their chunks loaded while AIRBORNE so the operator's",
                    "signal link does not silently die at the edge of the loaded area.")
            .define("trackDrones", true);

    /** Интервал обновления дронов (тики). */
    public static final ForgeConfigSpec.IntValue DRONE_INTERVAL = BUILDER.comment(
                    "Drones: update interval in ticks - drones are slow entities, 10 ticks is plenty")
            .defineInRange("drone.interval", 10, 2, 40);

    /** Упреждение дрона (блоки). */
    public static final ForgeConfigSpec.IntValue DRONE_LOOKAHEAD = BUILDER.comment(
                    "Drones: how far ahead of the drone the chunk gets loaded (blocks)")
            .defineInRange("drone.lookahead", 16, 8, 128);

    /** Максимум одновременно трекаемых дронов. */
    public static final ForgeConfigSpec.IntValue MAX_TRACKED_DRONES = BUILDER.comment(
                    "Hard cap: max concurrently tracked drones (new ones are ignored beyond this)")
            .defineInRange("maxTrackedDrones", 8, 1, 64);

    static {
        SPEC = BUILDER.build();
    }

    private ChunkLoadingConfig() {}
}
