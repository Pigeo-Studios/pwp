package com.shumai.taczpip.client;

import com.shumai.taczpip.PrototypeConfig;

/**
 * PWP: прицел от бедра. Без прицеливания линза показывает увеличенную картинку того, что под перекрестием,
 * через маленький «туннель» (выходной зрачок, как при взгляде в оптику издалека); в ADS туннель раскрывается
 * до полной линзы. Картинка всегда привязана к центру линзы ({@link #offset}), не к центру экрана.
 *
 * <p>Центр линзы берётся с прошлого кадра: второй проход мира рисуется до рук, а положение линзы известно
 * только после отрисовки модели прицела.
 */
public final class HipLens {
    private static float centerX = .5f, centerY = .5f;
    private static boolean known;
    /** Центр линзы (доли экрана), под который нарисован текущий кадр мира в линзе. */
    private static float renderedX = .5f, renderedY = .5f;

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
     * Сдвиг картинки в NDC: точка под перекрестием (туда TaCZ пускает пулю — по взгляду) встаёт в центр линзы, где
     * модель рисует сетку. И от бедра, и в ADS: стоя окуляр в ADS почти в центре экрана и сдвиг около нуля, а при
     * приседе и лёжа ганпак наклоняет ствол (состояние «slide», TaCZ Tweaks), окуляр уходит из центра — у оригинала
     * (в ADS сдвиг ноль) сетка тогда показывала ниже точки попадания, «пули летят выше».
     */
    public static float[] offset() {
        float x = known ? clamp(centerX * 2 - 1) : 0, y = known ? clamp(centerY * 2 - 1) : 0;
        renderedX = (x + 1) / 2;
        renderedY = (y + 1) / 2;
        return new float[] {x, y};
    }

    /**
     * Досдвиг выборки картинки при наложении (доли экрана, {@code ImageShift} шейдера): мир рисуется до рук по
     * центру линзы прошлого кадра ({@link #offset}), а линза этого кадра уже сместилась (раскачка, отдача, вход в
     * ADS). Без досдвига картинка отстаёт на кадр и сетка на миг показывает мимо точки попадания.
     */
    public static float[] imageShift(LensBounds b) {
        if (b == null || !b.valid() || !Float.isFinite(b.x()) || !Float.isFinite(b.y())) return new float[] {0, 0};
        return new float[] {renderedX - unit(b.x()), renderedY - unit(b.y())};
    }

    /** Первая годная линза кадра — для наложения без эффектов линзы (один проход на все окуляры). */
    public static float[] imageShift(LensBounds[] bounds) {
        if (bounds != null) {
            for (LensBounds b : bounds) {
                if (b != null && b.valid() && Float.isFinite(b.x()) && Float.isFinite(b.y())) return imageShift(b);
            }
        }
        return new float[] {0, 0};
    }

    private static float unit(float v) {
        return Math.max(0, Math.min(1, v));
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
