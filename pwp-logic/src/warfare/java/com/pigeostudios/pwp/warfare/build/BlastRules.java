package com.pigeostudios.pwp.warfare.build;

/**
 * Что взрывы и снаряды делают с блоками (решение владельца 07.12: постройки PWP неразрушимы, мир ломается, но заметно
 * слабее, прямое попадание снаряда блок не выбивает). Одно правило на все пути сноса: взрыв SBW, ванильный и TaCZ,
 * воронки Explosion Overhaul, прямой удар снаряда.
 */
public final class BlastRules {
    /** Вид блока для взрыва. */
    public enum Kind {
        /** Постройка PWP (ФОБ, стены, колючка, станции, установки): взрыв её не сносит, прочность — своя. */
        STRUCTURE,
        /** Постройка, которую взрыв сносит всегда (ралли). */
        FRAGILE_STRUCTURE,
        /** Камень, дерево, терракота, лёд, тег `pwpblast:hard_blast`. */
        HARD,
        /** Земля, песок, гравий, снег. */
        SOFT,
        /** Всё прочее: бетон, кирпич, стекло, шерсть… */
        OTHER
    }

    /** Сколько блоков вида уцелеет при взрыве (доли 0..1, из конфига {@code pwpblast.toml}). */
    public record Survival(double soft, double hard, double other) {
        public double of(Kind kind) {
            return switch (kind) {
                case STRUCTURE -> 1.0;
                case FRAGILE_STRUCTURE -> 0.0;
                case HARD -> clamp(hard);
                case SOFT -> clamp(soft);
                case OTHER -> clamp(other);
            };
        }

        private static double clamp(double v) {
            return Math.max(0.0, Math.min(1.0, v));
        }
    }

    private BlastRules() {}

    /**
     * Уцелеет ли блок во взрыве.
     *
     * @param roll случайное число из [0, 1)
     */
    public static boolean survivesExplosion(Kind kind, Survival survival, double roll) {
        return roll < survival.of(kind);
    }

    /** Выбивает ли прямое попадание снаряда блок (без взрыва). Постройки — никогда. */
    public static boolean directHitBreaks(Kind kind, boolean directHitsBreakBlocks) {
        if (kind == Kind.STRUCTURE) return false;
        return directHitsBreakBlocks;
    }
}
