package com.pigeostudios.pwp.warfare.hud;

/**
 * Ряд магазинов на HUD, как в Squad: заряженный магазин — крупный, опустошается по остатку; запасные — мелкие, каждый
 * со своей заливкой (недострелянные магазины в подсумке остаются неполными — {@link
 * com.pigeostudios.pwp.warfare.ammo.MagazinePouch}). Точного счёта патронов нет — только заливка. Не влезло в
 * {@code maxIcons} — остаток числом «+N».
 */
public final class MagazineRow {
    private MagazineRow() {}

    /**
     * @param loaded доля заряженного магазина 0…1
     * @param spares доли запасных магазинов 0…1, от полного к пустому
     * @param more сколько запасных магазинов не влезло (число «+N»)
     */
    public record View(float loaded, float[] spares, int more) {
        /** Всего значков запаса. */
        public int spareIcons() {
            return spares.length;
        }
    }

    /**
     * @param pouch патроны в запасных магазинах, от полного к пустому ({@code MagazinePouch.reconcile})
     */
    public static View of(int current, int magSize, int[] pouch, int maxIcons) {
        int size = Math.max(1, magSize);
        float loaded = Math.max(0F, Math.min(1F, current / (float) size));
        int count = pouch == null ? 0 : pouch.length;
        int shown = Math.min(count, Math.max(1, maxIcons));
        float[] spares = new float[shown];
        for (int i = 0; i < shown; i++) spares[i] = Math.max(0F, Math.min(1F, pouch[i] / (float) size));
        return new View(loaded, spares, count - shown);
    }
}
