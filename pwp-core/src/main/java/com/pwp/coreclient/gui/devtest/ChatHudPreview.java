package com.pwp.coreclient.gui.devtest;

import com.pwp.coreclient.chat.ChatNet;
import com.pwp.coreclient.chat.ClientChat;
import com.pwp.coreclient.gui.screens.PWPRotatingBackground;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Живой HUD-чат в галерее (вид «лента»: {@code ChatLook}, {@code ChatComponentStyleMixin}): настоящий
 * {@link ChatComponent} с фикстурными строками поверх картинки «мира». {@code core.chat.hud} — чат закрыт (над
 * панелью «T — чат»), {@code core.chat.hud.open} — открыт настоящим {@link ChatScreen} (подпись каналов, строка
 * ввода). Строки кладутся в настоящий чат клиента — только для стенда с галереей.
 */
public final class ChatHudPreview {
    private static final Logger LOG = LoggerFactory.getLogger(ChatHudPreview.class);

    private ChatHudPreview() {}

    public static void register() {
        UiGallery.register("core.chat.hud", Closed::new);
        UiGallery.register("core.chat.hud.open", Open::new);
    }

    /** Строки как в бою: сервер, все, команда, отряд (упоминание), клан. */
    private static void fill() {
        ChatComponent chat = Minecraft.getInstance().gui.getChat();
        chat.clearMessages(false);
        if (UiGallery.emptyData()) return;
        chat.addMessage(Component.translatable("pwp_lobby.msg.layer_winner", "Такмачка · RAAS"));
        List<ChatNet.Line> lines = ChatPreviewScreen.lines(UiGallery.longStrings());
        for (int i : new int[] {0, 1, 2, 3, 4, 5}) {
            if (i >= lines.size()) break;
            ChatNet.Line l = lines.get(i);
            boolean mention = l.text().contains("@Me");
            chat.addMessage(ClientChat.format(l, mention, false), null, ClientChat.tag(l, mention));
        }
    }

    /**
     * Чат там же, где его рисует HUD без PWP-сдвига: ваниль сама ставит низ на {@code guiHeight - 40}, Forge
     * поднимает ещё на 8 (низ на {@code height - 48}).
     */
    private static void renderChat(GuiGraphics g, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        g.pose().pushPose();
        g.pose().translate(0, -8, 0);
        mc.gui.getChat().render(g, mc.gui.getGuiTicks(), mx, my);
        g.pose().popPose();
    }

    private static final class Closed extends Screen {
        Closed() {
            super(Component.empty());
        }

        @Override
        protected void init() {
            fill();
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            PWPRotatingBackground.renderImage(g, 0, 0, width, height);
            renderChat(g, mx, my);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }

    private static final class Open extends ChatScreen {
        Open() {
            super("иду к тебе, прикрой");
        }

        @Override
        protected void init() {
            try {
                super.init();
            } catch (NullPointerException e) {
                // подсказки команд просят соединение с сервером — в галерее его нет; поле ввода уже создано
                LOG.debug("[PWPUI] чат в галерее без сервера: {}", e.toString());
            }
            fill();
        }

        @Override
        public void resize(Minecraft mc, int w, int h) {
            try {
                super.resize(mc, w, h);
            } catch (NullPointerException e) {
                // смена масштаба шутером: ваниль после init обновляет подсказки команд — им нужен сервер
                LOG.debug("[PWPUI] чат в галерее без сервера (resize): {}", e.toString());
            }
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            PWPRotatingBackground.renderImage(g, 0, 0, width, height);
            renderChat(g, mx, my);
            super.render(g, mx, my, pt);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
