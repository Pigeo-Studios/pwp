package com.pwp.blastprotection.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeConfigSpec.BooleanValue;
import net.minecraftforge.common.ForgeConfigSpec.Builder;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;

/**
 * {@code pwpblast.toml}: что взрывы и снаряды делают с блоками. Правило — {@code BlastRules} (pwp-logic). Старые ключи
 * долей уцелевших ({@code softSurvival} и др.) больше не читаются: Forge их выбросит при следующем сохранении.
 */
public class PWPBlastConfig {
    public static final Builder BUILDER = new Builder();
    public static ForgeConfigSpec SPEC;

    public static final BooleanValue ENABLED = BUILDER.comment(
                    "Главный выключатель защиты блоков от взрывов и снарядов. false — всё ломается как в модах.")
            .define("enabled", true);

    public static final BooleanValue STRUCTURES_IMMUNE = BUILDER.comment(
                    "Постройки PWP (ФОБ, стены, колючка, станции, установки) взрывы и снаряды не сносят. Ралли сносится.")
            .define("structuresImmune", true);

    public static final DoubleValue BREACH_SCALE = BUILDER.comment(
                    "Размер пробоин от взрывов в мире (1 — по умолчанию: фугас автопушки бьёт только блок, в который попал, и тот",
                    "вылетает с нескольких попаданий; танковый — дыра около 3×3, бомба — воронка; 0 — взрывы мир не ломают).")
            .defineInRange("breachScale", 1.0, 0.0, 3.0);

    public static final BooleanValue GROUND_CRATERS = BUILDER.comment(
                    "Воронки Explosion Overhaul в грунте (земля, песок, гравий, снег). Дома и камень воронки не копают.")
            .define("groundCraters", true);

    public static final BooleanValue DIRECT_HITS_BREAK_BLOCKS = BUILDER.comment(
                    "Прямое попадание снаряда (пушка БТР, танк, ракета, бомба, C4) выбивает блок и без взрыва.",
                    "Постройки PWP не выбивает никогда.")
            .define("directHitsBreakBlocks", false);

    static {
        SPEC = BUILDER.build();
    }
}
