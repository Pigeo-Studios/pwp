package com.pwp.cosmetics.client;

import com.pwp.api.cosmetics.GunFinish;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Образец отделки ствола для экранов (Арсенал, кейс, лента): квадрат узора {@link GunFinish#apply} поверх серого
 * «металла» с бликом — та же формула, что перекрашивает текстуру ствола в игре, поэтому образец честный.
 */
@OnlyIn(Dist.CLIENT)
public final class FinishSwatch {
    private FinishSwatch() {}

    /** Квадрат по центру {@code box}, клетка 2 px; {@code alpha} — прозрачность экрана. */
    public static void draw(GuiGraphics g, Rect box, GunFinish f, float alpha) {
        if (f == null || box.w() <= 0 || box.h() <= 0) return;
        int side = Math.min(box.w(), box.h()) * 3 / 4;
        int cell = 2;
        int n = Math.max(4, side / cell);
        int x0 = box.centerX() - n * cell / 2, y0 = box.centerY() - n * cell / 2;
        double t = f.animated ? net.minecraft.Util.getMillis() / 1000.0 : 0; // ★ живые и в меню
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                // «металл»: светлее сверху-слева — видно, как отделка ложится на объём
                int v = 150 - (x + y) * 70 / (2 * n);
                int base = 0xFF000000 | (v << 16) | (v << 8) | v;
                int c = f.apply(base, x * 2, y * 2, n * 2, n * 2, t);
                UIDraw.rect(g, Rect.of(x0 + x * cell, y0 + y * cell, cell, cell), UIDraw.fade(c, alpha));
            }
        }
        UIDraw.outline(g, Rect.of(x0 - 1, y0 - 1, n * cell + 2, n * cell + 2), UIDraw.fade(0xFF101214, alpha));
    }
}
