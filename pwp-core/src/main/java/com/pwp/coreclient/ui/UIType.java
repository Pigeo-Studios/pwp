package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Роли текста «как Squad» (этап 0.1): на экране не больше трёх размеров, масштаб шрифта Minecraft — только целый.
 *
 * <ul>
 *   <li>{@link Role#EVENT} — событие: «ПОБЕДА», «ВЫ МЕРТВЫ», имя карты на загрузке (×4, на тесном экране ×3);
 *   <li>{@link Role#TITLE} — название: заголовок экрана, имя роли (×2);
 *   <li>{@link Role#BODY} — основной текст, подписи колонок КАПСОМ, цифры (×1, почти белый);
 *   <li>{@link Role#SECONDARY} — второстепенный: лидер отряда, пояснения (×1, тёплый серый).
 * </ul>
 *
 * Размеры и цвета — {@link PWPTheme.Text}. Длинную строку роль не режет «…» сама: ширину проверяет вызывающий
 * ({@link #width}) и переносит или выбирает роль мельче.
 */
@OnlyIn(Dist.CLIENT)
public final class UIType {
    private UIType() {}

    public enum Role {
        EVENT,
        TITLE,
        BODY,
        SECONDARY
    }

    /** Масштаб роли на экране высоты {@code screenH} (единицы GUI). */
    public static int scale(Role role, int screenH) {
        return switch (role) {
            case EVENT -> screenH < PWPTheme.Text.EVENT_MIN_H
                    ? PWPTheme.Text.SCALE_EVENT_COMPACT
                    : PWPTheme.Text.SCALE_EVENT;
            case TITLE -> PWPTheme.Text.SCALE_TITLE;
            default -> PWPTheme.Text.SCALE_BODY;
        };
    }

    /** Цвет роли по умолчанию. */
    public static int color(Role role) {
        return role == Role.SECONDARY ? PWPTheme.Text.SECONDARY : PWPTheme.Text.PRIMARY;
    }

    /** Высота строки роли (без межстрочного). */
    public static int lineHeight(Font font, Role role, int screenH) {
        return font.lineHeight * scale(role, screenH);
    }

    /** Ширина текста в роли. */
    public static int width(Font font, Component text, Role role, int screenH) {
        return font.width(text) * scale(role, screenH);
    }

    /** Подпись КАПСОМ (подписи колонок и кнопки у Squad — капс, имена и строки — обычный регистр). */
    public static Component caps(Component text) {
        return Component.literal(text.getString().toUpperCase(Locale.ROOT)).withStyle(text.getStyle());
    }

    /** Нарисовать текст в роли; (x, y) — левый верх. Возвращает ширину нарисованного. */
    public static int draw(GuiGraphics g, Font font, Component text, Role role, int x, int y, int screenH, float a) {
        return draw(g, font, text, role, x, y, screenH, color(role), a);
    }

    /**
     * Нарисовать текст в роли своим цветом (команда, акцент). Без тени: на панелях текст без тени (свод, раздел 3);
     * поверх мира — {@link #drawOnWorld}.
     */
    public static int draw(
            GuiGraphics g, Font font, Component text, Role role, int x, int y, int screenH, int color, float a) {
        return draw(g, font, text, role, x, y, screenH, color, a, false);
    }

    /** Текст роли поверх мира (HUD, экран смерти): с тенью 1 px. */
    public static int drawOnWorld(
            GuiGraphics g, Font font, Component text, Role role, int x, int y, int screenH, int color, float a) {
        return draw(g, font, text, role, x, y, screenH, color, a, true);
    }

    private static int draw(
            GuiGraphics g,
            Font font,
            Component text,
            Role role,
            int x,
            int y,
            int screenH,
            int color,
            float a,
            boolean shadow) {
        int s = scale(role, screenH);
        int c = UIDraw.fade(color, a);
        if (s == 1) UIDraw.text(g, font, text, x, y, c, shadow);
        else UIDraw.textScaled(g, font, text, x, y, s, c, shadow);
        return font.width(text) * s;
    }

    /** Текст роли по центру прямоугольника (по обеим осям); нечётный остаток — вверх-влево (свод, раздел 20). */
    public static void drawCentered(
            GuiGraphics g, Font font, Component text, Role role, Rect r, int screenH, int color, float a) {
        int s = scale(role, screenH);
        int w = font.width(text) * s;
        int h = (font.lineHeight - 1) * s;
        draw(g, font, text, role, r.x() + (r.w() - w) / 2, r.y() + (r.h() - h) / 2, screenH, color, a);
    }
}
