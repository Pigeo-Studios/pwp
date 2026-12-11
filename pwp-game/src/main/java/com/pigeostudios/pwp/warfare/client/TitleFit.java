package com.pigeostudios.pwp.warfare.client;

import com.pwp.coreclient.ui.layout.TextFit;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Заголовок по центру экрана (/title: «ВРАЖЕСКАЯ ОСНОВНАЯ БАЗА» при входе во вражеский мейн) не выходит за края:
 * ваниль рисует его в 4 раза крупнее строки без переноса, и при GUI 3–4 длинный заголовок обрезался краями экрана
 * (перепроверка 30.11). Текст ловит {@code GuiOverlayMessageMixin} на {@code Gui.setTitle/setSubtitle}; перед
 * ванильной отрисовкой ({@link VanillaGuiOverlay#TITLE_TEXT}) весь блок ужимается вокруг центра экрана
 * ({@link TextFit#fitScale}), после — масштаб снимается.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class TitleFit {
    /** Масштабы ванили: заголовок ×4, подзаголовок ×2. */
    private static final int TITLE_SCALE = 4;

    private static final int SUBTITLE_SCALE = 2;
    /** Поля от краёв экрана, GUI-пиксели. */
    private static final int EDGE = 8;

    private static Component title = Component.empty();
    private static Component subtitle = Component.empty();
    private static boolean pushed;

    private TitleFit() {}

    public static void onTitle(Component c) {
        title = c == null ? Component.empty() : c;
    }

    public static void onSubtitle(Component c) {
        subtitle = c == null ? Component.empty() : c;
    }

    /**
     * Вход на сервер (переброс лобби ↔ матч): заголовок прошлого сервера не переезжает. «Игра на паузе» висит
     * 999999 тиков — без сброса она оставалась поверх нового матча (живая проверка 11.12).
     */
    @SubscribeEvent
    public static void onLogin(net.minecraftforge.client.event.ClientPlayerNetworkEvent.LoggingIn e) {
        Minecraft.getInstance().gui.clear();
        title = Component.empty();
        subtitle = Component.empty();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPre(RenderGuiOverlayEvent.Pre e) {
        if (!e.getOverlay().id().equals(VanillaGuiOverlay.TITLE_TEXT.id())) return;
        var font = Minecraft.getInstance().font;
        int content = Math.max(font.width(title) * TITLE_SCALE, font.width(subtitle) * SUBTITLE_SCALE);
        int sw = e.getWindow().getGuiScaledWidth();
        float k = TextFit.fitScale(content, sw - 2 * EDGE);
        if (k >= 1F) return;
        int sh = e.getWindow().getGuiScaledHeight();
        var pose = e.getGuiGraphics().pose();
        pose.pushPose();
        pose.translate(sw / 2F, sh / 2F, 0F);
        pose.scale(k, k, 1F);
        pose.translate(-sw / 2F, -sh / 2F, 0F);
        pushed = true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPost(RenderGuiOverlayEvent.Post e) {
        if (!pushed || !e.getOverlay().id().equals(VanillaGuiOverlay.TITLE_TEXT.id())) return;
        pushed = false;
        e.getGuiGraphics().pose().popPose();
    }
}
