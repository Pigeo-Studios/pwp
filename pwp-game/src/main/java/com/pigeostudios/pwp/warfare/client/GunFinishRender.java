package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.finish.FinishBake;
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
    public record Ctx(
            GunFinish finish, int wear, int seed, double t, GunFinishParts.Parts parts, FinishBake.Plan plan) {}

    /** Подробности запекания в лог ({@code -Dpwp.finish.debug=true}): время, сколько кубиков в каком режиме. */
    public static final boolean DEBUG_LOG = DEBUG_PARTS || Boolean.getBoolean("pwp.finish.debug");

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GunFinishRender.class);
    /** Столько стволов подряд нарисовано без единого вызова миксина кубиков — он не встал. */
    private static final int TINT_STRIKES = 30;

    private static Ctx current;
    private static int tintCalls;
    private static int tintStrikes;
    private static boolean tintBroken;
    /** Цвет последнего кубика: TaCZ спрашивает 4 раза подряд (r, g, b, свет) — считаем один раз. */
    private static Object lastCube;

    private static Ctx lastCtx;
    private static GunFinish.CubeTint lastTint;

    private GunFinishRender() {}

    /** Начать рисование ствола: отделка из NBT и разметка модели (нет отделки — пусто). */
    public static void begin(ItemStack stack, GunFinishParts.Parts parts) {
        begin(stack, parts, null);
    }

    /**
     * То же с планом запекания: узор уже лежит в текстуре, вершинным цветом красятся только кубики, оставшиеся в режиме
     * {@link FinishBake.Mode#TINT}.
     */
    public static void begin(ItemStack stack, GunFinishParts.Parts parts, FinishBake.Plan plan) {
        current = null;
        if (stack == null || !stack.hasTag()) return;
        GunFinish f = GunFinish.of(stack.getTag().getString(GunFinish.TAG));
        if (f == null) return;
        int wear = Math.max(0, Math.min(999, stack.getTag().getInt(GunFinish.WEAR_TAG)));
        int seed = Math.max(0, Math.min(999, stack.getTag().getInt(GunFinish.SEED_TAG)));
        current = new Ctx(f, wear, seed, net.minecraft.Util.getMillis() / 1000.0, parts, plan);
    }

    public static void end() {
        Ctx ctx = current;
        current = null;
        // самопроверка: ствол с разметкой нарисован, а миксин кубиков (TaczCubeTintMixin, require = 0) ни разу не
        // спросил цвет — после обновления TaCZ он не встал. Тогда серая основа осталась бы серой: откатываемся
        if (ctx != null && ctx.parts() != null && !tintBroken) {
            if (tintCalls > 0) tintStrikes = 0;
            else if (++tintStrikes >= TINT_STRIKES) {
                tintBroken = true;
                LOG.warn("Отделки стволов: миксин цвета кубиков TaCZ не работает (TaCZ обновился?). Запечённые"
                        + " отделки рисуются без вершинного цвета, анимированные (★) выключены до исправления"
                        + " TaczCubeTintMixin.");
            }
        }
        tintCalls = 0;
    }

    /** Миксин кубиков спросил цвет (значит, он на месте). */
    public static void tintHookSeen() {
        tintCalls++;
    }

    /** Миксин цвета кубиков не встал — вершинным цветом красить нельзя. */
    public static boolean tintBroken() {
        return tintBroken;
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
        else if (ctx.plan() != null && ctx.plan().modes[info.index()] != FinishBake.Mode.TINT) res = null;
        else {
            double minSide = Math.min(Math.abs(x1 - x0), Math.min(Math.abs(y1 - y0), Math.abs(z1 - z0)));
            org.joml.Vector3f c = info.toModel((x0 + x1) * 0.5F, (y0 + y1) * 0.5F, (z0 + z1) * 0.5F);
            res = ctx.finish().cube(c.x, c.y, c.z, minSide, ctx.t(), ctx.wear(), ctx.seed());
        }
        lastCube = cube;
        lastCtx = ctx;
        lastTint = res;
        return res;
    }
}
