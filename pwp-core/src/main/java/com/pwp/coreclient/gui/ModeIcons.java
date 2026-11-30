package com.pwp.coreclient.gui;

import com.pwp.api.match.GameModes;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Значки игровых режимов (голосование, «Главная» лобби, итоги, подвал карты M): свои картинки 32x32 и 64x64
 * ({@code tools/generate_mode_icons.py}), имя — {@link GameModes#icon} (неизвестный режим — значок AAS). Размер файла
 * — по реальным пикселям на экране: мелкий значок из 32x32, крупный из 64x64 (меньше ступенек при nearest).
 */
@OnlyIn(Dist.CLIENT)
public final class ModeIcons {
    /** До стольких реальных пикселей стороны берётся 32x32, крупнее — 64x64. */
    private static final int SMALL_MAX_PX = 40;

    private ModeIcons() {}

    /** Значок режима ({@code id} или подпись лобби) для стороны {@code guiPx} в координатах GUI. */
    public static ResourceLocation of(String modeIdOrName, int guiPx) {
        double scale = 1.0;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getWindow() != null) scale = mc.getWindow().getGuiScale();
        return of(modeIdOrName, guiPx * scale <= SMALL_MAX_PX);
    }

    /** Значок режима: {@code small} — 32x32, иначе 64x64. */
    public static ResourceLocation of(String modeIdOrName, boolean small) {
        String file = GameModes.icon(modeIdOrName) + (small ? "_32" : "_64");
        return CACHE.computeIfAbsent(
                file, f -> new ResourceLocation("pwp_core_client", "textures/gui/modes/" + f + ".png"));
    }

    /** Покадровая отрисовка не создаёт ResourceLocation заново. */
    private static final java.util.Map<String, ResourceLocation> CACHE = new java.util.concurrent.ConcurrentHashMap<>();
}
