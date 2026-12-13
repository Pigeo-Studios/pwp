package com.pwp.coreclient.chat;

import com.pwp.api.social.Avatar;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

/**
 * Аватарка игрока одним символом шрифта {@link AvatarGlyphs#FONT} — одна картинка для чата, строки «Сообщества»
 * ({@code UIPlayerRow}) и табло. Нашивка — своими цветами, значок роли и нейтральный — цветом стороны.
 */
public final class AvatarIcon {
    private AvatarIcon() {}

    static final ResourceLocation FONT = new ResourceLocation(AvatarGlyphs.FONT);

    /** Символ аватарки; {@code tint} — цвет стороны (ARGB) для значка роли и нейтрального. */
    public static MutableComponent of(Avatar a, int tint) {
        int rgb = AvatarGlyphs.tinted(a) ? tint & 0xFFFFFF : 0xFFFFFF;
        return Component.literal(new String(Character.toChars(AvatarGlyphs.glyph(a))))
                .withStyle(s -> s.withFont(FONT).withColor(rgb));
    }

    /** Нарисовать и вернуть ширину вместе с отступом до текста. */
    public static int draw(GuiGraphics g, Font font, Avatar a, int x, int y, int tint) {
        Component c = of(a, tint);
        g.drawString(font, c, x, y, 0xFFFFFFFF, false);
        return font.width(c) + 3;
    }
}
