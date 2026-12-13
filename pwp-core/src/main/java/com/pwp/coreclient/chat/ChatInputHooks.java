package com.pwp.coreclient.chat;

import com.pwp.api.chat.ChatChannel;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.mixin.ChatScreenAccessor;
import com.pwp.coreclient.social.ClientClan;
import com.pwp.coreclient.ui.hud.ChatPanel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientChatEvent;
import net.minecraftforge.client.event.ClientChatReceivedEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Строка ввода ванильного чата (T): плашка канала слева от поля, Tab — следующий канал (строка с «/» — ванильное
 * дополнение команд), Enter — в выбранный канал ({@link ClientChat#say}). Системные строки игры — в общую историю.
 */
@Mod.EventBusSubscriber(
        modid = com.pwp.api.PwpCoreMod.MODID,
        value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ChatInputHooks {
    private ChatInputHooks() {}

    /** Плашка одной ширины на все каналы: поле не прыгает при Tab. */
    static int plateWidth(Font font) {
        int w = 0;
        for (ChatChannel ch : ChatChannel.values()) {
            if (ch.selectable()) w = Math.max(w, font.width(ClientChat.label(ch)));
        }
        return w + 8;
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post e) {
        if (!(e.getScreen() instanceof ChatScreen cs)) return;
        EditBox input = ((ChatScreenAccessor) cs).pwp$input();
        if (input == null) return;
        int pw = plateWidth(Minecraft.getInstance().font);
        input.setX(4 + pw);
        // поле — шириной с чат (вид «лента», ChatPanel), подсказка «Tab — канал» справа в той же строке
        Font font = Minecraft.getInstance().font;
        Component hint = tabHint(font, inputRight(cs.width) - 4 - pw);
        int hintW = hint == null ? 0 : font.width(hint) + 8;
        input.setWidth(Math.max(40, inputRight(cs.width) - 4 - pw - hintW));
        // клан канала ещё не знаем (экран «Клан» не открывали) — спросить, к следующему Tab он будет
        if (!ClientClan.state().loaded()) ClientClan.request();
    }

    /** Правый край строки ввода: ширина чата на экране ({@link ChatPanel#inputRight}). */
    public static int inputRight(int screenW) {
        var chat = Minecraft.getInstance().gui.getChat();
        int w = (int) Math.ceil(chat.getWidth() * chat.getScale());
        return ChatPanel.inputRight(w, screenW, 160);
    }

    /** Фон строки ввода — тон панели чата. */
    public static int inputBackground() {
        return ChatPanel.INPUT_ALPHA << 24 | ChatPanel.TONE;
    }

    /** Подсказка Tab по ширине строки ввода ({@link ChatPanel#tabHint}): полная, «Tab» или никакой (null). */
    private static Component tabHint(Font font, int space) {
        Component full = Component.translatable("pwp_core.chat.tab_hint");
        Component brief = Component.translatable("pwp_core.chat.tab_hint_short");
        return switch (ChatPanel.tabHint(space, font.width(full) + 8, font.width(brief) + 8)) {
            case FULL -> full;
            case SHORT -> brief;
            case NONE -> null;
        };
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post e) {
        if (!(e.getScreen() instanceof ChatScreen cs)) return;
        GuiGraphics g = e.getGuiGraphics();
        Font font = Minecraft.getInstance().font;
        ChatChannel ch = ClientChat.channel();
        int right = inputRight(cs.width);
        // полоса канала под всей строкой ввода — тем же цветом, что полоса строк этого канала
        g.fill(2, cs.height - 3, right, cs.height - 2, ClientChat.color(ch) | 0xFF000000);
        drawPlate(g, font, cs.height, ch);
        Component hint = tabHint(font, right - 4 - plateWidth(font));
        // строка с «/» — команда: Tab там ванильный, подсказку не показываем
        EditBox input = ((ChatScreenAccessor) cs).pwp$input();
        if (hint != null && (input == null || ChatChannel.tabSwitches(input.getValue()))) {
            g.drawString(font, hint, right - font.width(hint) - 4, cs.height - 11, PWPTheme.Text.MUTED, false);
        }
    }

    /** Плашка канала у низа экрана (её же рисует галерея {@code core.chat.input}). */
    public static void drawPlate(GuiGraphics g, Font font, int height, ChatChannel ch) {
        int pw = plateWidth(font);
        int color = ClientChat.color(ch);
        int x0 = 2, y0 = height - 14, x1 = 2 + pw, y1 = height - 2;
        g.fill(x0, y0, x1, y1, PWPTheme.Colors.withAlpha(color, 0x55));
        g.fill(x0, y1 - 1, x1, y1, color);
        Component label = ClientChat.label(ch);
        g.drawString(font, label, x0 + (pw - font.width(label)) / 2, height - 11, PWPTheme.Text.BODY, false);
    }

    @SubscribeEvent
    public static void onKey(ScreenEvent.KeyPressed.Pre e) {
        if (e.getKeyCode() != GLFW.GLFW_KEY_TAB || !(e.getScreen() instanceof ChatScreen cs)) return;
        EditBox input = ((ChatScreenAccessor) cs).pwp$input();
        if (input == null || !ChatChannel.tabSwitches(input.getValue())) return;
        ClientChat.cycle();
        e.setCanceled(true);
    }

    /** Enter в ванильном чате: не ванильный пакет чата, а «сказать» в выбранный канал. */
    @SubscribeEvent
    public static void onSend(ClientChatEvent e) {
        String msg = e.getMessage();
        if (msg == null || msg.isBlank() || msg.startsWith("/")) return;
        e.setCanceled(true);
        ClientChat.say(msg);
    }

    /** Ванильные (системные) строки — в общую историю, её рисует чат меню K. */
    @SubscribeEvent
    public static void onReceived(ClientChatReceivedEvent e) {
        if (e.getMessage() != null) ClientChat.remember(e.getMessage());
    }
}
