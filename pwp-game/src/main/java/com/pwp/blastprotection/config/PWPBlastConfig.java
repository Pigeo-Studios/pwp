package com.pwp.blastprotection.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeConfigSpec.BooleanValue;
import net.minecraftforge.common.ForgeConfigSpec.Builder;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;

/**
 * {@code pwpblast.toml}: что взрывы и снаряды делают с блоками. Правило — {@code BlastRules} (pwp-logic). Ключи доли
 * уцелевших названы заново (раньше были множители): старые файлы на серверах получат новые значения по умолчанию.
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

    public static final DoubleValue SOFT_SURVIVAL = BUILDER.comment(
                    "Доля уцелевших блоков земли, песка, гравия, снега во взрыве (0 — всё сносится, 1 — ничего).")
            .defineInRange("softSurvival", 0.7, 0.0, 1.0);

    public static final DoubleValue HARD_SURVIVAL = BUILDER.comment(
                    "Доля уцелевших блоков камня, дерева, терракоты, льда и тега pwpblast:hard_blast во взрыве.")
            .defineInRange("hardSurvival", 0.85, 0.0, 1.0);

    public static final DoubleValue OTHER_SURVIVAL = BUILDER.comment(
                    "Доля уцелевших прочих блоков (бетон, кирпич, стекло, шерсть…) во взрыве.")
            .defineInRange("otherSurvival", 0.8, 0.0, 1.0);

    public static final BooleanValue DIRECT_HITS_BREAK_BLOCKS = BUILDER.comment(
                    "Прямое попадание снаряда (пушка БТР, танк, ракета, бомба, C4) выбивает блок и без взрыва.",
                    "Постройки PWP не выбивает никогда.")
            .define("directHitsBreakBlocks", false);

    static {
        SPEC = BUILDER.build();
    }
}
