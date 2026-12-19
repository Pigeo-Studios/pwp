package ru.lavafrai.uncomplicatedfpv.config;

import net.minecraftforge.common.ForgeConfigSpec.BooleanValue;
import net.minecraftforge.common.ForgeConfigSpec.Builder;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;
import net.minecraftforge.common.ForgeConfigSpec.IntValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public final class ServerConfig {
    @NotNull
    public static final ServerConfig INSTANCE = new ServerConfig();

    @Nullable
    public static BooleanValue FPV_ENABLE_NOISE_EFFECT;

    @Nullable
    public static DoubleValue FPV_NOISE_START_FRACTION;

    @Nullable
    public static DoubleValue FPV_NOISE_FULL_FRACTION;

    @Nullable
    public static DoubleValue FPV_NOISE_INTENSITY_MULTIPLIER;

    @Nullable
    public static DoubleValue FPV_NOISE_ANIMATION_SPEED;

    @Nullable
    public static DoubleValue FPV_NOISE_CHANGE_SPEED;

    @Nullable
    public static DoubleValue FPV_NOISE_SCALE;

    @Nullable
    public static IntValue FPV_NOISE_TILE_SIZE;

    @Nullable
    public static DoubleValue FPV_MAX_DISTANCE;

    @Nullable
    public static DoubleValue NOISE_BLACKOUT_DISTANCE_PERCENT;

    @Nullable
    public static BooleanValue SIGNAL_OBSTRUCTIONS_ENABLED;

    @Nullable
    public static IntValue SIGNAL_RECALC_INTERVAL_TICKS;

    @Nullable
    public static DoubleValue SIGNAL_OBSTRUCTION_LOSS_MULTIPLIER;

    @Nullable
    public static DoubleValue SIGNAL_LINK_MARGIN_DB;

    @Nullable
    public static DoubleValue SIGNAL_FADE_RANGE_DB;

    @Nullable
    public static DoubleValue SIGNAL_QUALITY_SMOOTHING;

    @Nullable
    public static DoubleValue SIGNAL_FREQUENCY_MHZ;

    @Nullable
    public static IntValue SIGNAL_BASE_RAY_COUNT;

    @Nullable
    public static IntValue SIGNAL_MAX_RAY_SEGMENTS;

    @Nullable
    public static BooleanValue SIGNAL_DIFFRACTION_ENABLED;

    @Nullable
    public static DoubleValue SIGNAL_DIFFRACTION_PENALTY_DB;

    @Nullable
    public static DoubleValue SIGNAL_DIFFRACTION_OFFSET_BLOCKS;

    @Nullable
    public static BooleanValue SMOOTH_VERTICAL_FLIGHT;

    @Nullable
    public static DoubleValue MAVIC_MAX_DISTANCE;

    @Nullable
    public static DoubleValue MAVIC_SIGNAL_LOSS_FRACTION;

    // PWP: ретранслятор связи дронов (DroneRelayEntity, RelayRules)
    @Nullable
    public static DoubleValue RELAY_RANGE_FRACTION;

    @Nullable
    public static DoubleValue RELAY_OPERATOR_RADIUS;

    @Nullable
    public static DoubleValue RELAY_ANTENNA_HEIGHT;

    @Nullable
    public static DoubleValue RELAY_SHIELD_RADIUS;

    @Nullable
    public static DoubleValue RELAY_REB_SUPPRESSION;

    @Nullable
    public static DoubleValue REB_RADIUS;

    @Nullable
    public static DoubleValue REB_MINI_RADIUS;

    @Nullable
    public static DoubleValue REB_CUBE_SIZE;

    @Nullable
    public static DoubleValue REB_MINI_CUBE_SIZE;

    @Nullable
    public static DoubleValue REB_BACKPACK_CUBE_SIZE;

    @Nullable
    public static DoubleValue REB_SIGNAL_LOSS_DB;

    @Nullable
    public static DoubleValue REB_MINI_SIGNAL_LOSS_DB;

    @Nullable
    public static DoubleValue REB_BACKPACK_SIGNAL_LOSS_DB;

    @Nullable
    public static DoubleValue SHAHED136_MAX_DISTANCE;

    @Nullable
    public static DoubleValue SHAHED136_EXPLOSION_DAMAGE;

    @Nullable
    public static DoubleValue SHAHED136_EXPLOSION_RADIUS;

    @Nullable
    public static DoubleValue SHAHED136_MIN_SPEED_KMH;

    @Nullable
    public static DoubleValue SHAHED136_MAX_SPEED_KMH;

    @Nullable
    public static DoubleValue SHAHED136_MIN_ALTITUDE;

    @Nullable
    public static DoubleValue SHAHED136_MAX_ALTITUDE;

    @Nullable
    public static DoubleValue SHAHED136_CRUISE_ALTITUDE;

    private ServerConfig() {}

    /** Значение конфига или запасное, пока конфиг не загружен (клиент до входа, ранний тик). */
    public static double doubleOr(@Nullable DoubleValue value, double fallback) {
        if (value == null) return fallback;
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static int intOr(@Nullable IntValue value, int fallback) {
        if (value == null) return fallback;
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static boolean boolOr(@Nullable BooleanValue value, boolean fallback) {
        if (value == null) return fallback;
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return fallback;
        }
    }

    public static final void init(@NotNull Builder builder) {
        builder.push("fpv_drone");
        builder.comment("Enable noise interference effect based on FPV drone distance");
        FPV_ENABLE_NOISE_EFFECT = builder.define("enable_noise_effect", true);
        builder.comment(
                "PWP: share of link range (0..1) where analog noise starts (was noise_min_distance = 20 blocks)");
        FPV_NOISE_START_FRACTION = builder.defineInRange("noise_start_fraction", 0.10, 0.0, 1.0);
        builder.comment(
                "PWP: share of link range (0..1) where analog noise is at full intensity (was noise_max_distance = 220 blocks)");
        FPV_NOISE_FULL_FRACTION = builder.defineInRange("noise_full_fraction", 0.85, 0.0, 1.0);
        builder.comment("Multiplier for noise intensity for FPV drone (0.0 - 2.0)");
        FPV_NOISE_INTENSITY_MULTIPLIER = builder.defineInRange("noise_intensity_multiplier", 1.0, 0.0, 2.0);
        builder.comment("Animation speed for noise effect for FPV drone (higher = faster)");
        FPV_NOISE_ANIMATION_SPEED = builder.defineInRange("noise_animation_speed", 40.0, 1.0, 500.0);
        builder.comment("Speed of noise pattern change for FPV drone (higher = faster pattern change, 0.1 - 10.0)");
        FPV_NOISE_CHANGE_SPEED = builder.defineInRange("noise_change_speed", 0.5, 0.1, 10.0);
        builder.comment("Scale of noise pattern for FPV drone (higher = finer grain, 0.5 - 5.0)");
        FPV_NOISE_SCALE = builder.defineInRange("noise_scale", 1.0, 0.5, 5.0);
        builder.comment("Tile size for noise texture for FPV drone (pixels)");
        FPV_NOISE_TILE_SIZE = builder.defineInRange("noise_tile_size", 64, 16, 256);
        builder.comment(
                "PWP: distance in open air where the FPV link drops, blocks (old key max_distance = 250, capped at 500, is ignored)");
        FPV_MAX_DISTANCE = builder.defineInRange("link_range_blocks", 600.0, 50.0, 3000.0);
        builder.pop();
        builder.push("drone_signal");
        builder.comment(
                "Last percent of max signal distance where analog noise becomes nearly opaque before signal loss");
        NOISE_BLACKOUT_DISTANCE_PERCENT = builder.defineInRange("blackout_distance_percent", 15.0, 0.0, 25.0);
        builder.comment("Enable straight-line signal attenuation from blocks between operator and drone");
        SIGNAL_OBSTRUCTIONS_ENABLED = builder.define("obstructions_enabled", true);
        builder.comment(
                "PWP: how often controlled drones recalculate signal quality on the server, in ticks (old key recalc_interval_ticks = 1 is ignored)");
        SIGNAL_RECALC_INTERVAL_TICKS = builder.defineInRange("signal_recalc_ticks", 4, 1, 100);
        builder.comment("Multiplier for block obstruction losses in dB");
        SIGNAL_OBSTRUCTION_LOSS_MULTIPLIER = builder.defineInRange("obstruction_loss_multiplier", 1.0, 0.0, 10.0);
        builder.comment(
                "Extra dB reserve before total signal loss; helps short obstructions degrade signal instead of killing it instantly");
        SIGNAL_LINK_MARGIN_DB = builder.defineInRange("link_margin_db", 4.0, 0.0, 40.0);
        builder.comment("dB span used to map remaining link budget into signal quality");
        SIGNAL_FADE_RANGE_DB = builder.defineInRange("fade_range_db", 20.0, 1.0, 80.0);
        builder.comment("How quickly displayed and server-side signal quality moves toward newly calculated values");
        SIGNAL_QUALITY_SMOOTHING = builder.defineInRange("signal_smoothing", 0.6, 0.0, 1.0);
        builder.comment("Radio frequency used for Fresnel-zone sampling, in MHz");
        SIGNAL_FREQUENCY_MHZ = builder.defineInRange("frequency_mhz", 2400.0, 300.0, 6000.0);
        builder.comment("Minimum number of Fresnel rays per signal calculation");
        SIGNAL_BASE_RAY_COUNT = builder.defineInRange("base_ray_count", 5, 1, 9);
        builder.comment("Hard cap for ray segments per signal calculation; detour paths use two segments each");
        SIGNAL_MAX_RAY_SEGMENTS = builder.defineInRange("max_ray_segments", 13, 1, 25);
        builder.comment("Enable cheap diffraction-style detour paths around heavy obstructions");
        SIGNAL_DIFFRACTION_ENABLED = builder.define("diffraction_enabled", true);
        builder.comment("Extra dB penalty applied to detour paths around obstructions");
        SIGNAL_DIFFRACTION_PENALTY_DB = builder.defineInRange("diffraction_penalty_db", 8.0, 0.0, 40.0);
        builder.comment("Minimum waypoint offset in blocks for detour paths around obstructions");
        SIGNAL_DIFFRACTION_OFFSET_BLOCKS = builder.defineInRange("diffraction_offset_blocks", 8.0, 1.0, 64.0);
        builder.pop();
        builder.push("flight");
        builder.comment(
                "PWP: cap climb/descent speed, add vertical inertia and a soft touchdown (SBW climbs without a limit)");
        SMOOTH_VERTICAL_FLIGHT = builder.define("smooth_vertical_flight", true);
        builder.pop();
        builder.push("mavic_drone");
        builder.comment(
                "PWP: distance in open air where the Mavic link drops, blocks (old key max_distance = 200, capped at 500, is ignored)");
        MAVIC_MAX_DISTANCE = builder.defineInRange("link_range_blocks", 450.0, 50.0, 3000.0);
        builder.comment(
                "PWP: share of link range (0..1) where the Mavic picture starts breaking up (was signal_loss_distance = 150 of 200)");
        MAVIC_SIGNAL_LOSS_FRACTION = builder.defineInRange("signal_loss_fraction", 0.75, 0.0, 1.0);
        builder.pop();
        builder.push("drone_relay");
        builder.comment(
                "Relay link range as a fraction of the drone's own link range (FPV 600 * 1.5 = 900 blocks from the mast)");
        RELAY_RANGE_FRACTION = builder.defineInRange("relay_range_fraction", 1.5, 0.05, 4.0);
        builder.comment(
                "The relay serves only an operator standing this close to the mast base, in blocks (\"wired\" to it)");
        RELAY_OPERATOR_RADIUS = builder.defineInRange("relay_operator_radius", 15.0, 1.0, 100.0);
        builder.comment("Height of the relay antenna above its base in blocks (signal source point)");
        RELAY_ANTENNA_HEIGHT = builder.defineInRange("relay_antenna_height", 4.5, 0.5, 16.0);
        builder.comment("Radius in blocks around the relay where enemy REB loss on the relay path is suppressed");
        RELAY_SHIELD_RADIUS = builder.defineInRange("relay_shield_radius", 80.0, 0.0, 500.0);
        builder.comment("Share of REB loss removed inside relay_shield_radius (1 = no jamming, 0 = relay ignores REB)");
        RELAY_REB_SUPPRESSION = builder.defineInRange("relay_reb_suppression", 1.0, 0.0, 1.0);
        builder.pop();
        builder.push("reb");
        builder.comment("Legacy large REB radius value kept for old configs; signal uses reb_cube_size");
        REB_RADIUS = builder.defineInRange("reb_radius", 100.0, 10.0, 500.0);
        builder.comment("Legacy mini REB radius value kept for old configs; signal uses reb_mini_cube_size");
        REB_MINI_RADIUS = builder.defineInRange("reb_mini_radius", 50.0, 5.0, 100.0);
        builder.comment("Full side length in blocks of the large REB full-block cubic interference zone");
        REB_CUBE_SIZE = builder.defineInRange("reb_cube_size", 50.0, 1.0, 500.0);
        builder.comment("Full side length in blocks of the mini REB full-block cubic interference zone");
        REB_MINI_CUBE_SIZE = builder.defineInRange("reb_mini_cube_size", 20.0, 1.0, 100.0);
        builder.comment("Full side length in blocks of the Warborn REB backpack full-block cubic interference zone");
        REB_BACKPACK_CUBE_SIZE = builder.defineInRange("reb_backpack_cube_size", 7.0, 1.0, 100.0);
        builder.comment("Maximum extra signal loss in dB applied by a large REB at point blank range");
        REB_SIGNAL_LOSS_DB = builder.defineInRange("reb_signal_loss_db", 25.0, 0.0, 120.0);
        builder.comment("Maximum extra signal loss in dB applied by a mini REB at point blank range");
        REB_MINI_SIGNAL_LOSS_DB = builder.defineInRange("reb_mini_signal_loss_db", 25.0, 0.0, 120.0);
        builder.comment(
                "Maximum extra signal loss in dB applied by an active Warborn REB backpack inside its full-block cube");
        REB_BACKPACK_SIGNAL_LOSS_DB = builder.defineInRange("reb_backpack_signal_loss_db", 25.0, 0.0, 120.0);
        builder.pop();
        builder.push("shahed136");
        builder.comment("Maximum flight distance (blocks) for Shahed 136 from spawn point");
        SHAHED136_MAX_DISTANCE = builder.defineInRange("max_distance", 5000.0, 500.0, 30000.0);
        builder.comment("Explosion damage for Shahed 136");
        SHAHED136_EXPLOSION_DAMAGE = builder.defineInRange("explosion_damage", 300.0, 10.0, 1000.0);
        builder.comment("Explosion radius (blocks) for Shahed 136");
        SHAHED136_EXPLOSION_RADIUS = builder.defineInRange("explosion_radius", 15.0, 2.0, 30.0);
        builder.comment("Minimum speed (km/h) for Shahed 136 input validation");
        SHAHED136_MIN_SPEED_KMH = builder.defineInRange("min_speed_kmh", 150.0, 50.0, 500.0);
        builder.comment("Maximum speed (km/h) for Shahed 136 input validation");
        SHAHED136_MAX_SPEED_KMH = builder.defineInRange("max_speed_kmh", 200.0, 100.0, 1000.0);
        builder.comment("Minimum altitude (blocks) for Shahed 136 input validation");
        SHAHED136_MIN_ALTITUDE = builder.defineInRange("min_altitude", -100.0, -200.0, 320.0);
        builder.comment("Maximum altitude (blocks) for Shahed 136 input validation");
        SHAHED136_MAX_ALTITUDE = builder.defineInRange("max_altitude", 1000.0, 100.0, 5000.0);
        builder.comment("Default Cruise altitude (blocks above target) for Shahed 136");
        SHAHED136_CRUISE_ALTITUDE = builder.defineInRange("cruise_altitude", 80.0, -200.0, 5000.0);
        builder.pop();
    }
}
