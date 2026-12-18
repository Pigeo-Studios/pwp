package ru.lavafrai.uncomplicatedfpv.registry;

import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.UncomplicatedFpv;

public final class ModSounds {
    @NotNull
    public static final ModSounds INSTANCE = new ModSounds();

    @NotNull
    public static final DeferredRegister<SoundEvent> SOUNDS;

    @NotNull
    public static final RegistryObject<SoundEvent> FPV_DRONE_ENGINE;

    @NotNull
    public static final RegistryObject<SoundEvent> FPV_DRONE_ENGINE_INT;

    @NotNull
    public static final RegistryObject<SoundEvent> FPV_SIGNAL_LOST;

    @NotNull
    public static final RegistryObject<SoundEvent> FPV_SIGNAL_LOW;

    @NotNull
    public static final RegistryObject<SoundEvent> FPV_SIGNAL_CRITICAL;

    @NotNull
    public static final RegistryObject<SoundEvent> MAVIC_SIGNAL_CRITICAL;

    @NotNull
    public static final RegistryObject<SoundEvent> REB_PLACEMENT_01;

    @NotNull
    public static final RegistryObject<SoundEvent> REB_PLACEMENT_02;

    @NotNull
    public static final RegistryObject<SoundEvent> REB_TOGGLE_ON;

    @NotNull
    public static final RegistryObject<SoundEvent> REB_TOGGLE_OFF;

    @NotNull
    public static final RegistryObject<SoundEvent> SHAHED136_START;

    @NotNull
    public static final RegistryObject<SoundEvent> SHAHED136_ENGINE;

    @NotNull
    public static final RegistryObject<SoundEvent> SHAHED136_DIVE;

    @NotNull
    public static final RegistryObject<SoundEvent> SHAHED136_ENGINE_END;

    @NotNull
    public static final RegistryObject<SoundEvent> SHAHED136_FLYBY;

    /** PWP: писк разряда батареи (файлы lowbat*.ogg были в оригинале, но не подключены). */
    @NotNull
    public static final RegistryObject<SoundEvent> FPV_LOW_BATTERY;

    @NotNull
    public static final RegistryObject<SoundEvent> MAVIC_LOW_BATTERY;

    /** PWP: шипение «снега» в очках FPV при обрыве картинки (сгенерировано ffmpeg, свой файл). */
    @NotNull
    public static final RegistryObject<SoundEvent> FPV_FEED_STATIC;

    private ModSounds() {}

    public static final void register(@NotNull IEventBus eventBus) {
        SOUNDS.register(eventBus);
    }

    private static final SoundEvent FPV_DRONE_ENGINE$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_drone_engine"), 48.0F);
    }

    private static final SoundEvent FPV_DRONE_ENGINE_INT$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_drone_engine_int"), 8.0F);
    }

    private static final SoundEvent FPV_SIGNAL_LOST$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_signal_lost"), 8.0F);
    }

    private static final SoundEvent FPV_SIGNAL_LOW$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_signal_low"), 8.0F);
    }

    private static final SoundEvent FPV_SIGNAL_CRITICAL$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_signal_critical"), 8.0F);
    }

    private static final SoundEvent MAVIC_SIGNAL_CRITICAL$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("mavic_signal_critical"), 8.0F);
    }

    private static final SoundEvent REB_PLACEMENT_01$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("reb_placement_01"), 16.0F);
    }

    private static final SoundEvent REB_PLACEMENT_02$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("reb_placement_02"), 16.0F);
    }

    private static final SoundEvent REB_TOGGLE_ON$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("reb_toggle_on"), 16.0F);
    }

    private static final SoundEvent REB_TOGGLE_OFF$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("reb_toggle_off"), 16.0F);
    }

    private static final SoundEvent SHAHED136_START$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("shahed136_start"), 96.0F);
    }

    private static final SoundEvent SHAHED136_ENGINE$lambda$0() {
        return SoundEvent.createVariableRangeEvent(UncomplicatedFpv.Companion.id("shahed136_engine"));
    }

    private static final SoundEvent SHAHED136_DIVE$lambda$0() {
        return SoundEvent.createVariableRangeEvent(UncomplicatedFpv.Companion.id("shahed136_dive"));
    }

    private static final SoundEvent SHAHED136_ENGINE_END$lambda$0() {
        return SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("shahed136_engine_end"), 96.0F);
    }

    private static final SoundEvent SHAHED136_FLYBY$lambda$0() {
        return SoundEvent.createVariableRangeEvent(UncomplicatedFpv.Companion.id("shahed136_flyby"));
    }

    static {
        DeferredRegister var10000 = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, "uncomplicatedfpv");
        SOUNDS = var10000;
        RegistryObject var0 = SOUNDS.register("fpv_drone_engine", ModSounds::FPV_DRONE_ENGINE$lambda$0);
        FPV_DRONE_ENGINE = var0;
        RegistryObject var1 = SOUNDS.register("fpv_drone_engine_int", ModSounds::FPV_DRONE_ENGINE_INT$lambda$0);
        FPV_DRONE_ENGINE_INT = var1;
        RegistryObject var2 = SOUNDS.register("fpv_signal_lost", ModSounds::FPV_SIGNAL_LOST$lambda$0);
        FPV_SIGNAL_LOST = var2;
        RegistryObject var3 = SOUNDS.register("fpv_signal_low", ModSounds::FPV_SIGNAL_LOW$lambda$0);
        FPV_SIGNAL_LOW = var3;
        RegistryObject var4 = SOUNDS.register("fpv_signal_critical", ModSounds::FPV_SIGNAL_CRITICAL$lambda$0);
        FPV_SIGNAL_CRITICAL = var4;
        RegistryObject var5 = SOUNDS.register("mavic_signal_critical", ModSounds::MAVIC_SIGNAL_CRITICAL$lambda$0);
        MAVIC_SIGNAL_CRITICAL = var5;
        RegistryObject var6 = SOUNDS.register("reb_placement_01", ModSounds::REB_PLACEMENT_01$lambda$0);
        REB_PLACEMENT_01 = var6;
        RegistryObject var7 = SOUNDS.register("reb_placement_02", ModSounds::REB_PLACEMENT_02$lambda$0);
        REB_PLACEMENT_02 = var7;
        RegistryObject var8 = SOUNDS.register("reb_toggle_on", ModSounds::REB_TOGGLE_ON$lambda$0);
        REB_TOGGLE_ON = var8;
        RegistryObject var9 = SOUNDS.register("reb_toggle_off", ModSounds::REB_TOGGLE_OFF$lambda$0);
        REB_TOGGLE_OFF = var9;
        RegistryObject var10 = SOUNDS.register("shahed136_start", ModSounds::SHAHED136_START$lambda$0);
        SHAHED136_START = var10;
        RegistryObject var11 = SOUNDS.register("shahed136_engine", ModSounds::SHAHED136_ENGINE$lambda$0);
        SHAHED136_ENGINE = var11;
        RegistryObject var12 = SOUNDS.register("shahed136_dive", ModSounds::SHAHED136_DIVE$lambda$0);
        SHAHED136_DIVE = var12;
        RegistryObject var13 = SOUNDS.register("shahed136_engine_end", ModSounds::SHAHED136_ENGINE_END$lambda$0);
        SHAHED136_ENGINE_END = var13;
        RegistryObject var14 = SOUNDS.register("shahed136_flyby", ModSounds::SHAHED136_FLYBY$lambda$0);
        SHAHED136_FLYBY = var14;
        FPV_LOW_BATTERY = SOUNDS.register(
                "fpv_low_battery",
                () -> SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_low_battery"), 8.0F));
        MAVIC_LOW_BATTERY = SOUNDS.register(
                "mavic_low_battery",
                () -> SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("mavic_low_battery"), 8.0F));
        FPV_FEED_STATIC = SOUNDS.register(
                "fpv_feed_static",
                () -> SoundEvent.createFixedRangeEvent(UncomplicatedFpv.Companion.id("fpv_feed_static"), 8.0F));
    }
}
