package com.pwp.coreclient.gui.animations;

public class Easing {

    private Easing() {}

    // t = progress 0..1
    public static float easeInCubic(float t) {
        return t * t * t;
    }

    public static float easeOutCubic(float t) {
        return (--t) * t * t + 1;
    }

    // Back (с перелётом)
    public static float easeOutBack(float t) {
        float c1 = 1.70158f;
        float c3 = c1 + 1;
        return (float) (1 + c3 * Math.pow(t - 1, 3) + c1 * Math.pow(t - 1, 2));
    }
}
