package com.shumai.taczpip.client;

import com.shumai.taczpip.PrototypeConfig;

/**
 * PWP: прицел от бедра. Без прицеливания линза показывает увеличенную картинку того, что под перекрестием,
 * через маленький «туннель» (выходной зрачок, как при взгляде в оптику издалека); в ADS туннель раскрывается
 * до полной линзы, а картинка уходит к центру экрана, как в оригинале.
 *
 * <p>Центр линзы берётся с прошлого кадра: второй проход мира рисуется до рук, а положение линзы известно
 * только после отрисовки модели прицела.
 */
public final class HipLens {
    private static float centerX = .5f, centerY = .5f;
    private static boolean known;

    private HipLens() {}

    public static boolean enabled() {
        return PrototypeConfig.HIP_LENS.get();
    }

    /** Запомнить центр первой оптической линзы кадра (координаты от левого нижнего угла, 0..1). */
    public static void remember(LensBounds[] bounds) {
        if (bounds == null) return;
        for (LensBounds b : bounds) {
            if (b != null && b.valid() && Float.isFinite(b.x()) && Float.isFinite(b.y())) {
                centerX = b.x();
                centerY = b.y();
                known = true;
                return;
            }
        }
    }

    public static void forget() {
        known = false;
        centerX = .5f;
        centerY = .5f;
    }

    /**
     * Сдвиг картинки в NDC: точка под перекрестием встаёт в центр линзы. В полном ADS сдвиг ноль (как в оригинале).
     */
    public static float[] offset(float progress) {
        if (!enabled() || !known) return new float[] {0, 0};
        float weight = 1 - Math.max(0, Math.min(1, progress));
        float x = clamp(centerX * 2 - 1), y = clamp(centerY * 2 - 1);
        return new float[] {x * weight, y * weight};
    }

    /** «Зрачок» без прицеливания: не меньше доли {@code hipOpening} линзы, по центру линзы. */
    public static EyeBoxState eye(EyeBoxState measured, LensBounds b, int width, int height) {
        if (!enabled() || b == null || !b.valid() || width <= 0 || height <= 0) return measured;
        float opening = (float) Math.max(0, Math.min(1, PrototypeConfig.HIP_OPENING.get()));
        float radius = (Math.max(b.rx() * width, b.ry() * height) + 2) * opening;
        if (measured != null && measured.radius() >= radius) return measured;
        // Шейдер считает зрачок от центра экрана со сдвигом shift (px): ставим туннель в центр линзы
        // (тот же центр, вокруг которого PupilShape сжимает контур), иначе он вне линзы и она чёрная.
        float cx = b.x(), cy = b.y();
        var geometry = b.eye();
        if (geometry != null && geometry.visible() && geometry.finite()) {
            cx = geometry.centerX();
            cy = geometry.centerY();
        }
        return new EyeBoxState(true, radius, opening, (cx - .5f) * width, (cy - .5f) * height);
    }

    private static float clamp(float v) {
        return Math.max(-1, Math.min(1, v));
    }
}
