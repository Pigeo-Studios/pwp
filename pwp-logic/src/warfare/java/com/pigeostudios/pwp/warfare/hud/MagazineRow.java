package com.pigeostudios.pwp.warfare.hud;

/**
 * Ряд магазинов на HUD, как в Squad: заряженный магазин — крупный, опустошается по остатку; запасные — мелкие,
 * последний может быть неполным. Запас в PWP — россыпь патронов TaCZ, поэтому «магазины» запаса — это запас,
 * делённый на ёмкость магазина. Не влезло в {@code maxIcons} — остаток числом «+N».
 */
public final class MagazineRow {
    private MagazineRow() {}

    /**
     * @param loaded доля заряженного магазина 0…1
     * @param full сколько полных запасных магазинов рисовать
     * @param partial доля неполного запасного (0 — его нет)
     * @param more сколько запасных магазинов не влезло (число «+N»)
     */
    public record View(float loaded, int full, float partial, int more) {
        /** Всего значков запаса (полные + неполный). */
        public int spareIcons() {
            return full + (partial > 0F ? 1 : 0);
        }
    }

    public static View of(int current, int magSize, int reserve, int maxIcons) {
        int size = Math.max(1, magSize);
        float loaded = Math.max(0F, Math.min(1F, current / (float) size));
        int res = Math.max(0, reserve);
        int full = res / size;
        float partial = (res % size) / (float) size;
        int icons = full + (partial > 0F ? 1 : 0);
        int max = Math.max(1, maxIcons);
        if (icons <= max) return new View(loaded, full, partial, 0);
        // не влезло: показываем полные, неполный уходит в «+N» вместе с лишними
        int shown = Math.min(full, max);
        return new View(loaded, shown, 0F, icons - shown);
    }
}
