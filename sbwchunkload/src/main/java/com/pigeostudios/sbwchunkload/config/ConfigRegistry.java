package com.pigeostudios.sbwchunkload.config;

import com.pigeostudios.sbwchunkload.classifier.ProjectileClassifier;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraftforge.common.ForgeConfigSpec;

/**
 * Every editable server setting in one registry.
 *
 * <p>The command layer ({@code /sbwchunkload}) works only through this class,
 * so each key has exactly one source of truth for its default value, allowed
 * range and bilingual description.</p>
 */
public final class ConfigRegistry {

    private static final Map<String, ConfigSetting> SETTINGS = new LinkedHashMap<>();

    static {
        bool(
                "enabled",
                ChunkLoadingConfig.ENABLED,
                true,
                "Главный выключатель. false полностью отключает мод и снимает все тикеты.",
                "Master switch. false disables the mod and releases all chunk tickets.");

        bool(
                "trackSbwProjectiles",
                ChunkLoadingConfig.TRACK_SBW,
                true,
                "Отслеживать снаряды Superb Warfare (обязательный мод).",
                "Track Superb Warfare projectiles (the required mod).");

        bool(
                "trackTaczProjectiles",
                ChunkLoadingConfig.TRACK_TACZ,
                true,
                "Отслеживать пули TaCZ (EntityKineticBullet) и аддонов на его основе.",
                "Track TaCZ bullets (EntityKineticBullet) and addons built on it.");

        bool(
                "trackPointblankProjectiles",
                ChunkLoadingConfig.TRACK_POINTBLANK,
                true,
                "Отслеживать снаряды Vic's Point Blank (ProjectileLike: ракеты, гранаты).",
                "Track Vic's Point Blank projectiles (ProjectileLike: rockets, grenades).");

        bool(
                "trackExtraProjectiles",
                ChunkLoadingConfig.TRACK_EXTRA_PROJECTILES,
                true,
                "Отслеживать снаряды аддонов из extraProjectileClasses/extraProjectilePackagePrefixes.",
                "Track addon projectiles listed in extraProjectileClasses/extraProjectilePackagePrefixes.");

        list(
                "extraProjectileClasses",
                ChunkLoadingConfig.EXTRA_PROJECTILE_CLASSES,
                List.of(),
                "Классы снарядов аддонов через запятую (полное имя, например com.example.MyBullet).",
                "Comma-separated addon projectile classes (fully qualified, e.g. com.example.MyBullet).");

        list(
                "extraProjectilePackagePrefixes",
                ChunkLoadingConfig.EXTRA_PROJECTILE_PREFIXES,
                List.of("com.vicmatskiv.pointblank.", "com.tacz.guns.entity."),
                "Префиксы пакетов для распознавания снарядов аддонов через запятую.",
                "Comma-separated package prefixes used as a fallback for addon projectiles.");

        bool(
                "smartChunkLoading",
                ChunkLoadingConfig.SMART_CHUNK_LOADING,
                true,
                "Ставить тикет только если чанк ещё не тикает сущности (экономит тикеты).",
                "Only place a ticket when the chunk is not entity-ticking yet (saves tickets).");

        bool(
                "adaptiveLookahead",
                ChunkLoadingConfig.ADAPTIVE_LOOKAHEAD,
                true,
                "Упреждение растёт со скоростью снаряда (скорость × интервал × множитель).",
                "Lookahead grows with projectile speed (speed x interval x multiplier).");

        integer(
                "ticketIntervalTicks",
                ChunkLoadingConfig.TICKET_INTERVAL_TICKS,
                2,
                1,
                20,
                "Не продлевать тикет одного чанка чаще, чем раз в N тиков.",
                "Do not refresh the same chunk ticket more often than once per N ticks.");

        integer(
                "lookaheadBlocks",
                ChunkLoadingConfig.LOOKAHEAD_BLOCKS,
                16,
                4,
                128,
                "Базовое упреждение в блоках, если adaptiveLookahead выключен.",
                "Base lookahead in blocks when adaptiveLookahead is disabled.");

        integer(
                "ticketTTLTicks",
                ChunkLoadingConfig.TICKET_TTL_TICKS,
                200,
                40,
                1200,
                "Сколько тиков держать в кэше неактивную запись тикета (TTL).",
                "How many ticks an inactive ticket cache entry is kept (TTL).");

        number(
                "predictionMultiplier",
                ChunkLoadingConfig.PREDICTION_MULTIPLIER,
                1.5,
                1.0,
                4.0,
                "Множитель упреждения: скорость × интервал × множитель.",
                "Prediction multiplier: speed x interval x multiplier.");

        integer(
                "corridorWidth",
                ChunkLoadingConfig.CORRIDOR_WIDTH,
                1,
                1,
                3,
                "Ширина коридора в чанках: 1 = линия, 2 = линия + слой соседей.",
                "Corridor width in chunks: 1 = line, 2 = line plus one neighbour layer.");

        bool(
                "debug",
                ChunkLoadingConfig.DEBUG,
                false,
                "Периодически писать статистику трекинга в лог сервера.",
                "Periodically write tracking statistics to the server log.");

        integer(
                "maxTrackDistanceBlocks",
                ChunkLoadingConfig.MAX_TRACK_DISTANCE_BLOCKS,
                2000,
                256,
                8192,
                "Максимальная дальность трека от точки спавна (блоки, по XZ).",
                "Maximum tracking distance from the spawn point (blocks, XZ).");

        integer(
                "maxTrackAgeTicks",
                ChunkLoadingConfig.MAX_TRACK_AGE_TICKS,
                1200,
                100,
                72000,
                "Максимальное время трека одного снаряда в тиках.",
                "Maximum lifetime of one tracked projectile in ticks.");

        integer(
                "maxTrackedProjectiles",
                ChunkLoadingConfig.MAX_TRACKED_PROJECTILES,
                300,
                1,
                1000,
                "Максимум одновременно отслеживаемых снарядов.",
                "Maximum number of concurrently tracked projectiles.");

        integer(
                "maxActiveTickets",
                ChunkLoadingConfig.MAX_ACTIVE_TICKETS,
                512,
                1,
                4096,
                "Максимум чанков, удерживаемых тикетами одновременно.",
                "Maximum number of chunks held by tickets at once.");

        integer(
                "stationaryThresholdUpdates",
                ChunkLoadingConfig.STATIONARY_THRESHOLD,
                10,
                2,
                100,
                "Снять снаряд после N обновлений подряд с почти нулевой скоростью.",
                "Drop a projectile after N consecutive updates with near-zero speed.");

        bool(
                "trackDrones",
                ChunkLoadingConfig.TRACK_DRONES,
                true,
                "Держать чанки дронов SBW в воздухе (uncomplicated-fpv, дроны PWP) — связь не рвётся.",
                "Keep chunks of airborne SBW drones loaded (uncomplicated-fpv, PWP drones).");

        integer(
                "drone.interval",
                ChunkLoadingConfig.DRONE_INTERVAL,
                10,
                2,
                40,
                "Интервал обновления дронов в тиках.",
                "Drone update interval in ticks.");

        integer(
                "drone.lookahead",
                ChunkLoadingConfig.DRONE_LOOKAHEAD,
                16,
                8,
                128,
                "Упреждение дрона в блоках.",
                "Drone lookahead in blocks.");

        integer(
                "maxTrackedDrones",
                ChunkLoadingConfig.MAX_TRACKED_DRONES,
                8,
                1,
                64,
                "Максимум одновременно отслеживаемых дронов.",
                "Maximum number of concurrently tracked drones.");
    }

    private ConfigRegistry() {}

    /** All settings in TOML order. */
    public static Collection<ConfigSetting> all() {
        return SETTINGS.values();
    }

    public static ConfigSetting find(String key) {
        if (key == null) return null;
        return SETTINGS.get(key.trim().toLowerCase(Locale.ROOT));
    }

    public static ConfigSetting require(String key) {
        ConfigSetting setting = find(key);
        if (setting == null) {
            throw new IllegalArgumentException(
                    "§cнеизвестный ключ/unknown key: §f" + key + "§7. Список: §f/sbwchunkload list");
        }
        return setting;
    }

    /** Applies, validates and saves one value immediately. */
    public static ConfigSetting set(String key, String raw) {
        ConfigSetting setting = require(key);
        setting.apply(raw);
        ProjectileClassifier.clearCache();
        return setting;
    }

    public static ConfigSetting reset(String key) {
        ConfigSetting setting = require(key);
        setting.reset();
        ProjectileClassifier.clearCache();
        return setting;
    }

    /** Restores every key to its default value (used by /sbwcl reset all). */
    public static void resetAll() {
        for (ConfigSetting setting : SETTINGS.values()) {
            setting.reset();
        }
        ProjectileClassifier.clearCache();
    }

    private static void bool(
            String key, ForgeConfigSpec.BooleanValue value, boolean defaultValue, String ru, String en) {
        register(new ConfigSetting(key, ConfigSetting.Type.BOOLEAN, value, defaultValue, null, null, ru, en));
    }

    private static void integer(
            String key, ForgeConfigSpec.IntValue value, int defaultValue, int min, int max, String ru, String en) {
        register(new ConfigSetting(key, ConfigSetting.Type.INTEGER, value, defaultValue, min, max, ru, en));
    }

    private static void number(
            String key,
            ForgeConfigSpec.DoubleValue value,
            double defaultValue,
            double min,
            double max,
            String ru,
            String en) {
        register(new ConfigSetting(key, ConfigSetting.Type.DOUBLE, value, defaultValue, min, max, ru, en));
    }

    private static void list(
            String key,
            ForgeConfigSpec.ConfigValue<List<? extends String>> value,
            List<String> defaultValue,
            String ru,
            String en) {
        register(new ConfigSetting(
                key, ConfigSetting.Type.STRING_LIST, value, List.copyOf(defaultValue), null, null, ru, en));
    }

    private static void register(ConfigSetting setting) {
        SETTINGS.put(setting.normalizedKey(), setting);
    }
}
