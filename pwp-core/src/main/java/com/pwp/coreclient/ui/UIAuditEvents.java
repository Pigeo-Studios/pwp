package com.pwp.coreclient.ui;

import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Кадры проверки {@link UIAudit}: экран — от {@code ScreenEvent.Render.Pre} (первым) до {@code Render.Post} (последним,
 * после тостов), HUD без экрана — от {@code RenderGuiEvent.Pre} до {@code Post}. Живой режим {@code Ctrl+Shift+G}
 * (UI_DESIGN_SYSTEM, раздел 25 п. 5): рамки проблемных мест красным поверх экрана и сводка в чат клиента. Всё — только
 * при {@link UIAudit#ON}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpcore", value = Dist.CLIENT)
public final class UIAuditEvents {
    private UIAuditEvents() {}

    /** Глубина рамок проверки: поверх всего, кроме ванильных подсказок. */
    private static final float Z = 600F;

    private static boolean announce;

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onScreenPre(ScreenEvent.Render.Pre e) {
        if (!UIAudit.wanted()) return;
        UIAudit.begin(
                e.getScreen().width,
                e.getScreen().height,
                true,
                e.getScreen().getClass().getSimpleName());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenPost(ScreenEvent.Render.Post e) {
        if (!UIAudit.ON) return;
        UIAudit.end();
        if (UIAudit.live()) overlay(e.getGuiGraphics());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHudPre(RenderGuiEvent.Pre e) {
        if (!UIAudit.wanted() || Minecraft.getInstance().screen != null) return;
        var w = e.getWindow();
        UIAudit.beginHud(w.getGuiScaledWidth(), w.getGuiScaledHeight());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHudPost(RenderGuiEvent.Post e) {
        if (!UIAudit.ON || Minecraft.getInstance().screen != null) return;
        UIAudit.end();
        if (UIAudit.live()) overlay(e.getGuiGraphics());
    }

    /** Ctrl+Shift+G на экране. */
    @SubscribeEvent
    public static void onScreenKey(ScreenEvent.KeyPressed.Pre e) {
        if (toggleKey(e.getKeyCode(), e.getModifiers())) e.setCanceled(true);
    }

    /** Ctrl+Shift+G в бою (без экрана). */
    @SubscribeEvent
    public static void onKey(InputEvent.Key e) {
        if (e.getAction() != GLFW.GLFW_PRESS || Minecraft.getInstance().screen != null) return;
        toggleKey(e.getKey(), e.getModifiers());
    }

    private static boolean toggleKey(int key, int mods) {
        if (!UIAudit.ON || key != GLFW.GLFW_KEY_G) return false;
        int need = GLFW.GLFW_MOD_CONTROL | GLFW.GLFW_MOD_SHIFT;
        if ((mods & need) != need) return false;
        UIAudit.setLive(!UIAudit.live());
        announce = UIAudit.live();
        return true;
    }

    /** Рамки нарушений: первый элемент — красный, второй (с кем конфликт) — акцент; код рядом. */
    private static void overlay(GuiGraphics g) {
        List<LayoutAudit.Violation> list = UIAudit.lastViolations();
        var font = Minecraft.getInstance().font;
        g.flush();
        g.pose().pushPose();
        g.pose().translate(0F, 0F, Z);
        try {
            for (LayoutAudit.Violation v : list) {
                int c = v.severity() == LayoutAudit.Severity.P3 ? Styles.Audit.P3 : Styles.Audit.P1;
                UIDraw.outline(g, v.a().rect(), c);
                if (v.b() != null) UIDraw.outline(g, v.b().rect(), Styles.Audit.SECOND);
                Rect r = v.a().rect();
                String code = v.code().name();
                g.fill(r.x(), r.y() - font.lineHeight, r.x() + font.width(code) + 2, r.y(), Styles.Audit.LABEL_BG);
                g.drawString(font, code, r.x() + 1, r.y() - font.lineHeight + 1, c, false);
            }
        } finally {
            g.flush();
            g.pose().popPose();
        }
        if (announce) {
            announce = false;
            var chat = Minecraft.getInstance().gui.getChat();
            var cnt = LayoutAudit.count(list);
            chat.addMessage(Component.translatable(
                    "pwp_ui.audit.summary",
                    cnt.get(LayoutAudit.Severity.P1),
                    cnt.get(LayoutAudit.Severity.P2),
                    cnt.get(LayoutAudit.Severity.P3)));
            for (int i = 0; i < Math.min(5, list.size()); i++)
                chat.addMessage(
                        Component.translatable("pwp_ui.audit.line", list.get(i).line()));
        }
    }
}
