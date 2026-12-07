package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.build.BuildStages;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Полоса стройки/разбора без ступенек: сервер шлёт ход раз в несколько тиков, а показанное значение догоняет его
 * каждый кадр ({@link BuildStages#smooth}). Взгляд на другую постройку — сразу её значение.
 */
@OnlyIn(Dist.CLIENT)
public final class BuildProgressView {
    private BuildProgressView() {}

    private static BlockPos pos;
    private static float shown = -1F;
    private static long lastNanos;

    /** Плавное значение 0..1 для постройки {@code at}; {@code target} — ход с сервера (−1 — нет полосы). */
    public static float of(BlockPos at, float target) {
        long now = System.nanoTime();
        float dt = lastNanos == 0L ? 0F : (now - lastNanos) / 1_000_000_000F;
        lastNanos = now;
        if (target < 0F || at == null) {
            pos = null;
            shown = -1F;
            return target;
        }
        if (!at.equals(pos)) {
            pos = at.immutable();
            shown = target;
            return target;
        }
        shown = BuildStages.smooth(shown, target, dt);
        return shown;
    }
}
