package com.pwp.coreclient.gui.devtest;

import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.GridGuide;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Сетка-наложение тест-стенда (свод UI_DESIGN_SYSTEM, раздел 20; пункт проверки 16): поверх любого экрана при
 * {@link UiGallery#grid()} — шаг 4 (каждые 16 ярче), поля 1,5 %, шапка 15 % и нижняя панель с 94 %, колонки шаблона А
 * (заливка), граница шаблона Б (линия) и шесть якорей с номерами. Разметка — {@link GridGuide} (pwp-logic), та же, что
 * у экранов. Включается {@code -Dpwp.uitest.grid=true} (шутер снимает с сеткой) или клавишей {@code G} в галерее.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpcore", value = Dist.CLIENT)
public final class UiGalleryGrid {
    private UiGalleryGrid() {}

    /** Глубина наложения: поверх экранов и тостов. */
    private static final float Z = 500F;

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post e) {
        if (!UiGallery.enabled() || !UiGallery.grid()) return;
        Screen s = e.getScreen();
        if (s == null) return;
        GuiGraphics g = e.getGuiGraphics();
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0F, 0F, Z);
        // сетка — не часть экрана: проверка наложений её не пишет
        com.pwp.coreclient.ui.UIAudit.suspend(true);
        try {
            draw(g, Minecraft.getInstance().font, s.width, s.height);
        } finally {
            com.pwp.coreclient.ui.UIAudit.suspend(false);
            g.flush();
            g.pose().popPose();
        }
    }

    /** Ctrl+G на любом экране стенда — включить/выключить сетку (без Ctrl не мешает полям ввода). */
    @SubscribeEvent
    public static void onKey(ScreenEvent.KeyPressed.Pre e) {
        if (!UiGallery.enabled()) return;
        // Ctrl+Shift+G — проверка наложений (UIAuditEvents), не сетка
        if (e.getKeyCode() == org.lwjgl.glfw.GLFW.GLFW_KEY_G
                && (e.getModifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL) != 0
                && (e.getModifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) == 0) {
            UiGallery.setGrid(!UiGallery.grid());
            e.setCanceled(true);
        }
    }

    /** Нарисовать сетку на экране {@code w × h}. */
    public static void draw(GuiGraphics g, Font font, int w, int h) {
        // шаг 4 по вертикали (ритм), каждые 16 ярче
        for (int y = 0; y < h; y += GridGuide.STEP) {
            g.fill(0, y, w, y + 1, y % (4 * GridGuide.STEP) == 0 ? Styles.GridGuide.STEP_MAJOR : Styles.GridGuide.STEP);
        }
        // колонки шаблона А
        for (Rect c : GridGuide.columnsA(w, h)) {
            UIDraw.rect(g, c, Styles.GridGuide.COLUMN);
            UIDraw.outline(g, c, Styles.GridGuide.COLUMN_EDGE);
        }
        // граница шаблона Б (65 / 35)
        Rect[] b = GridGuide.columnsB(w, h);
        if (b.length == 2) {
            int bx = b[1].x();
            for (int y = b[1].y(); y < b[1].bottom(); y += 2 * GridGuide.STEP)
                g.fill(bx, y, bx + 1, Math.min(b[1].bottom(), y + GridGuide.STEP), Styles.GridGuide.BAND);
        }
        // поля 1,5 %
        int m = GridGuide.margin(w);
        g.fill(m, 0, m + 1, h, Styles.GridGuide.MARGIN);
        g.fill(w - m - 1, 0, w - m, h, Styles.GridGuide.MARGIN);
        g.fill(0, m, w, m + 1, Styles.GridGuide.MARGIN);
        g.fill(0, h - m - 1, w, h - m, Styles.GridGuide.MARGIN);
        // шапка 15 % и нижняя панель 94 %
        g.fill(0, GridGuide.headerBottom(h), w, GridGuide.headerBottom(h) + 1, Styles.GridGuide.BAND);
        g.fill(0, GridGuide.footerTop(h), w, GridGuide.footerTop(h) + 1, Styles.GridGuide.BAND);
        // шесть якорей
        int[][] anchors = GridGuide.anchors(w, h);
        for (int i = 0; i < anchors.length; i++) {
            int ax = anchors[i][0], ay = anchors[i][1];
            g.fill(ax - 4, ay, ax + 5, ay + 1, Styles.GridGuide.ANCHOR);
            g.fill(ax, ay - 4, ax + 1, ay + 5, Styles.GridGuide.ANCHOR);
            String n = String.valueOf(i + 1);
            int tx = i % 3 == 2 ? ax - 6 - font.width(n) : ax + 3;
            g.fill(tx - 1, ay + 2, tx + font.width(n) + 1, ay + 3 + font.lineHeight, Styles.GridGuide.LABEL_BG);
            g.drawString(font, n, tx, ay + 3, Styles.GridGuide.ANCHOR, false);
        }
        // легенда внизу слева над полем
        Component legend = Component.translatable("pwp_ui.grid.legend", m, w, h);
        int ly = h - m - font.lineHeight - 2;
        g.fill(m + 2, ly - 1, m + 4 + font.width(legend), ly + font.lineHeight, Styles.GridGuide.LABEL_BG);
        UIDraw.text(g, font, legend, m + 3, ly, Styles.GridGuide.LABEL, false);
    }
}
