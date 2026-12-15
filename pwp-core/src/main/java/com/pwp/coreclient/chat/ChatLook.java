package com.pwp.coreclient.chat;

import com.pwp.api.chat.ChatChannel;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.hud.ChatPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.joml.Vector4f;

/**
 * Рисование HUD-чата «лентой» ({@link ChatPanel}) по вызовам {@code ChatComponentStyleMixin}: подложки строк
 * складываются в одну панель со скруглёнными углами, полоса канала — {@link ChatPanel#STRIPE_W} px, над панелью —
 * «T — чат» (закрыт) или подпись цветов каналов (открыт).
 *
 * <p>Ванильный чат рисует строки снизу вверх: первая подложка кадра — нижняя строка. Сколько строк будет, заранее не
 * знаем — берём число из прошлого кадра (строка появилась — один кадр без верхнего скругления, глазу не видно).
 */
@OnlyIn(Dist.CLIENT)
public final class ChatLook {
    private ChatLook() {}

    private static int index;
    private static int lastCount;
    private static boolean curTop;
    private static boolean curBottom;
    /** Верх панели на экране (GUI-px) и видимость верхней строки — для подсказки над панелью. */
    private static float topX;

    private static float topY = Float.NaN;
    private static float topFade;

    public static void begin() {
        index = 0;
        topY = Float.NaN;
    }

    /** Подложка строки (вместо ванильной чёрной). Координаты — в пикселях чата (pose со шкалой чата). */
    public static void line(GuiGraphics g, int x1, int y1, int x2, int y2, int vanillaColor) {
        index++;
        Minecraft mc = Minecraft.getInstance();
        double op = mc.options.textBackgroundOpacity().get();
        curBottom = index == 1;
        curTop = index == lastCount;
        Vector4f v = new Vector4f(x1, y1, 0, 1);
        g.pose().last().pose().transform(v);
        if (Float.isNaN(topY) || v.y() < topY) {
            topX = v.x();
            topY = v.y();
            topFade = ChatPanel.fade(vanillaColor, op);
        }
        int c = ChatPanel.lineBackground(vanillaColor, op, mc.screen instanceof ChatScreen);
        if (c != 0) rounded(g, x1, y1, x2, y2, c, curTop, curBottom);
    }

    /** Полоса канала строки (метка {@code ClientChat.tag}); метка без цвета (системная) — без полосы. */
    public static void stripe(GuiGraphics g, int x1, int y1, int x2, int y2, int color) {
        if ((color & 0xFFFFFF) == 0) return;
        rounded(g, x1, y1, x1 + ChatPanel.STRIPE_W, y2, color, curTop, curBottom);
    }

    /** Прямоугольник со скруглением сверху/снизу; правый край у полосы не скругляется (она уже панели). */
    private static void rounded(GuiGraphics g, int x1, int y1, int x2, int y2, int c, boolean top, boolean bottom) {
        boolean full = x2 - x1 > ChatPanel.STRIPE_W;
        int tr = top ? ChatPanel.RADIUS : 0;
        int br = bottom ? ChatPanel.RADIUS : 0;
        for (int r = 0; r < tr; r++) {
            int in = ChatPanel.cornerInset(r);
            g.fill(x1 + in, y1 + r, full ? x2 - in : x2, y1 + r + 1, c);
        }
        for (int r = 0; r < br; r++) {
            int in = ChatPanel.cornerInset(r);
            g.fill(x1 + in, y2 - r - 1, full ? x2 - in : x2, y2 - r, c);
        }
        if (y2 - br > y1 + tr) g.fill(x1, y1 + tr, x2, y2 - br, c);
    }

    /** Конец кадра чата: запомнить число строк и нарисовать подсказку над панелью. */
    public static void end(GuiGraphics g) {
        lastCount = index;
        if (Float.isNaN(topY) || index == 0) return;
        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        int x = Math.max(2, Math.round(topX));
        int y = Math.round(topY) - 11;
        g.pose().pushPose();
        g.pose().last().pose().identity();
        g.pose().translate(0, 0, 50);
        if (mc.screen instanceof ChatScreen) {
            legend(g, font, x, y);
        } else if (topFade > 0.05F) {
            Component hint = Component.translatable("pwp_core.chat.open_hint", KeyNames.of(mc.options.keyChat));
            g.drawString(font, hint, x + 1, y + 2, UIDraw.fade(PWPTheme.Text.MUTED, topFade), true);
        }
        g.pose().popPose();
    }

    /** Подпись цветов каналов: язычок панели над чатом, выбранный канал — ярче. */
    private static void legend(GuiGraphics g, Font font, int x, int y) {
        ChatChannel current = ClientChat.channel();
        int maxRight = Minecraft.getInstance().getWindow().getGuiScaledWidth() - 2;
        int w = 4;
        for (ChatChannel ch : ClientChat.available()) {
            w += ChatPanel.STRIPE_W + 3 + font.width(ClientChat.label(ch)) + 6;
        }
        int right = Math.min(maxRight, x + w);
        int bg = ChatPanel.ALPHA_OPEN << 24 | ChatPanel.TONE;
        rounded(g, x, y, right, y + 11, bg, true, false);
        int cx = x + 4;
        for (ChatChannel ch : ClientChat.available()) {
            Component label = ClientChat.label(ch);
            int iw = ChatPanel.STRIPE_W + 3 + font.width(label);
            if (cx + iw > right) break;
            g.fill(cx, y + 2, cx + ChatPanel.STRIPE_W, y + 9, ClientChat.color(ch) | 0xFF000000);
            int tc = ch == current ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED;
            g.drawString(font, label, cx + ChatPanel.STRIPE_W + 3, y + 2, tc, false);
            cx += iw + 6;
        }
    }
}
