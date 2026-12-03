package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.finish.GunParts;
import com.pigeostudios.pwp.warfare.finish.GunParts.Material;
import com.pwp.api.cosmetics.GunFinish;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Какой ствол с отделкой сейчас рисует TaCZ: миксин рендера ствола ({@code TaczGunFinishMixin}) ставит отделку и
 * разметку модели ({@link GunFinishParts}) перед моделью и снимает после, миксин кубиков ({@code TaczCubeTintMixin})
 * спрашивает {@link #tint}. Тонируются только размеченные кубики ствола, чей материал отделка красит
 * ({@link GunParts#paints}); насадки и гильзы, которые TaCZ рисует внутри ствола, — нет. Только поток рендера.
 *
 * <p>Отладка разметки: {@code -Dpwp.finish.debugParts=true} — кубики ствола с любой отделкой красятся цветом материала
 * ({@link Material#debugRgb}: корпус синий, дерево зелёное, металл красный, магазин жёлтый, прицельные фиолетовые).
 */
@OnlyIn(Dist.CLIENT)
public final class GunFinishRender {
    public static final boolean DEBUG_PARTS = Boolean.getBoolean("pwp.finish.debugParts");

    /** Отделка, износ, время кадра и разметка модели (null — модель не размечена, ничего не тонируем). */
    public record Ctx(GunFinish finish, int wear, double t, GunFinishParts.Parts parts) {}

    private static Ctx current;
    /** Цвет последнего кубика: TaCZ спрашивает 4 раза подряд (r, g, b, свет) — считаем один раз. */
    private static Object lastCube;

    private static Ctx lastCtx;
    private static GunFinish.CubeTint lastTint;

    private GunFinishRender() {}

    /** Начать рисование ствола: отделка из NBT и разметка модели (нет отделки — пусто). */
    public static void begin(ItemStack stack, GunFinishParts.Parts parts) {
        current = null;
        if (stack == null || !stack.hasTag()) return;
        GunFinish f = GunFinish.of(stack.getTag().getString(GunFinish.TAG));
        if (f == null) return;
        int wear = Math.max(0, Math.min(999, stack.getTag().getInt(GunFinish.WEAR_TAG)));
        current = new Ctx(f, wear, net.minecraft.Util.getMillis() / 1000.0, parts);
    }

    public static void end() {
        current = null;
    }

    public static Ctx current() {
        return current;
    }

    /**
     * Цвет кубика {@code cube} с границами в системе его кости или null — не трогать (нет отделки, не кубик ствола,
     * материал отделка не красит).
     */
    public static GunFinish.CubeTint tint(Object cube, float x0, float y0, float z0, float x1, float y1, float z1) {
        Ctx ctx = current;
        if (ctx == null || ctx.parts() == null) return null;
        if (cube == lastCube && ctx == lastCtx) return lastTint;
        GunFinishParts.Info info = ctx.parts().get(cube);
        GunFinish.CubeTint res;
        if (info == null) res = null;
        else if (DEBUG_PARTS) {
            int c = info.material().debugRgb;
            res = new GunFinish.CubeTint(((c >> 16) & 0xFF) / 255F, ((c >> 8) & 0xFF) / 255F, (c & 0xFF) / 255F, false);
        } else if (!GunParts.paints(ctx.finish(), info.material())) res = null;
        else {
            double minSide = Math.min(Math.abs(x1 - x0), Math.min(Math.abs(y1 - y0), Math.abs(z1 - z0)));
            res = ctx.finish()
                    .cube(
                            info.ox() + (x0 + x1) * 0.5,
                            info.oy() + (y0 + y1) * 0.5,
                            info.oz() + (z0 + z1) * 0.5,
                            minSide,
                            ctx.t(),
                            ctx.wear());
        }
        lastCube = cube;
        lastCtx = ctx;
        lastTint = res;
        return res;
    }
}
