package com.pwp.coreclient.gui.devtest;

import com.pwp.api.chat.ChatChannel;
import com.pwp.api.chat.ChatRelation;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.chat.ChatInputHooks;
import com.pwp.coreclient.chat.ChatNet;
import com.pwp.coreclient.chat.ClientChat;
import com.pwp.coreclient.gui.theme.PWPTheme;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * Галерея чата PWP (волна 3, «не снято»): {@code core.chat.lines} — строки всех каналов и сторон (аватарка нашивкой,
 * ролью и нейтральная, тег клана, упоминание, Discord); {@code core.chat.input} — строка ввода с плашкой каждого
 * канала. Строки собирает тот же {@link ClientChat#format}, что и в бою; пакетов не шлёт.
 */
public final class ChatPreviewScreen extends Screen {
    private final boolean input;

    private ChatPreviewScreen(boolean input) {
        super(Component.empty());
        this.input = input;
    }

    public static void register() {
        UiGallery.register("core.chat.lines", () -> new ChatPreviewScreen(false));
        UiGallery.register("core.chat.input", () -> new ChatPreviewScreen(true));
    }

    static List<ChatNet.Line> lines(boolean longStrings) {
        String clan = TagStyle.DEFAULT.encode();
        String fancy = TagStyle.solid(0xFFE07A2E).encode();
        String nick = longStrings ? "Very_Long_Nick_16" : "Alpha";
        String text = longStrings
                ? "Очень длинная строка чата, чтобы проверить перенос по словам и то, что аватарка, плашка и тег не наезжают на текст"
                : "медик, сюда, я у забора";
        List<ChatNet.Line> out = new ArrayList<>();
        out.add(line(ChatChannel.ALL, nick, text, "PWP", clan, ChatRelation.NONE, "p:shield", 0));
        out.add(line(ChatChannel.ALL, "Bravo", "gg, хорошая игра", "RED", fancy, ChatRelation.ENEMY, "", 0));
        out.add(line(ChatChannel.TEAM, "Charlie", "танк на B, нужен HAT", "", "", ChatRelation.FRIENDLY, "r:lat", 0));
        out.add(line(
                ChatChannel.SQUAD,
                "Delta",
                "@Me ставь ралли за домом",
                "PWP",
                clan,
                ChatRelation.SQUAD,
                "p:medic_1",
                0));
        out.add(line(ChatChannel.CLAN, "Echo", "кто в бой через 10 минут?", "PWP", clan, ChatRelation.NONE, "", 0));
        out.add(line(
                ChatChannel.CLAN,
                "foxtrot#0001",
                "буду вечером",
                "PWP",
                clan,
                ChatRelation.NONE,
                "",
                ChatNet.FLAG_DISCORD));
        out.add(line(ChatChannel.DM_IN, "Golf", "в пати?", "", "", ChatRelation.NONE, "p:star", 0));
        out.add(line(ChatChannel.DM_OUT, "Golf", "да, зову", "", "", ChatRelation.NONE, "p:star", 0));
        // волна 3Б: строки, написанные вне игры, — с пометкой источника
        out.add(line(
                ChatChannel.DM_IN,
                "India",
                "зайду через 5 минут",
                "",
                "",
                ChatRelation.NONE,
                "",
                ChatNet.FLAG_LAUNCHER));
        out.add(line(
                ChatChannel.CLAN,
                "Juliet",
                "собираемся в 20:00",
                "PWP",
                clan,
                ChatRelation.NONE,
                "",
                ChatNet.FLAG_SITE));
        out.add(line(ChatChannel.STAFF, "Hotel", "проверьте жалобу на Bravo", "", "", ChatRelation.NONE, "", 0));
        return out;
    }

    private static ChatNet.Line line(
            ChatChannel ch,
            String nick,
            String text,
            String tag,
            String style,
            ChatRelation rel,
            String avatar,
            int flags) {
        String uuid = flags == ChatNet.FLAG_DISCORD
                ? ""
                : "00000000-0000-0000-0000-00000000000" + Math.abs(nick.hashCode() % 10);
        return new ChatNet.Line(ch.ordinal(), uuid, nick, text, tag, style, rel.ordinal(), avatar, flags);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        com.pwp.coreclient.gui.screens.PWPRotatingBackground.renderImage(g, 0, 0, width, height); // «мир»
        // вид «лента» (ChatPanel): панель тона темы под строками, канал — полоса слева, как в живом HUD-чате
        int chatW = Math.min(320, width - 8);
        int bottom = input ? height - 16 * 4 - 8 : height - 40;
        List<FormattedCharSequence> rows = new ArrayList<>();
        List<Integer> stripes = new ArrayList<>();
        for (ChatNet.Line l : lines(UiGallery.longStrings())) {
            boolean mention = l.text().contains("@Me");
            int stripe = ClientChat.tag(l, mention).indicatorColor() | 0xFF000000;
            for (FormattedCharSequence r : font.split(ClientChat.format(l, mention, false), chatW - 4)) {
                rows.add(r);
                stripes.add(stripe);
            }
        }
        int bg = com.pwp.coreclient.ui.hud.ChatPanel.lineBackground(0x7F000000, 0.5, input);
        int y = bottom - rows.size() * 9;
        for (int i = 0; i < rows.size(); i++) {
            g.fill(0, y, chatW + 8, y + 9, bg);
            g.fill(0, y, com.pwp.coreclient.ui.hud.ChatPanel.STRIPE_W, y + 9, stripes.get(i));
            g.drawString(font, rows.get(i), 4, y + 1, PWPTheme.Text.BODY, true);
            y += 9;
        }
        if (input) {
            // строка ввода каждого канала (Tab по кругу); нижняя — как на экране
            ChatChannel[] chans = {
                ChatChannel.ALL, ChatChannel.TEAM, ChatChannel.SQUAD, ChatChannel.PARTY, ChatChannel.CLAN
            };
            int right = com.pwp.coreclient.ui.hud.ChatPanel.inputRight(chatW, width, 160);
            int bar = com.pwp.coreclient.ui.hud.ChatPanel.INPUT_ALPHA << 24 | com.pwp.coreclient.ui.hud.ChatPanel.TONE;
            for (int i = 0; i < chans.length; i++) {
                int h = height - (chans.length - 1 - i) * 16;
                g.fill(2, h - 14, right, h - 2, bar);
                g.fill(2, h - 3, right, h - 2, ClientChat.color(chans[i]) | 0xFF000000);
                ChatInputHooks.drawPlate(g, font, h, chans[i]);
                int x = 4 + 8 + plateText();
                g.drawString(font, i == 4 ? "/msg Alpha" : "@Alpha прикрой", x, h - 11, PWPTheme.Text.BODY, false);
                Component hint = Component.translatable("pwp_core.chat.tab_hint");
                g.drawString(font, hint, right - font.width(hint) - 4, h - 11, PWPTheme.Text.MUTED, false);
            }
        }
    }

    private int plateText() {
        int w = 0;
        for (ChatChannel ch : ChatChannel.values())
            if (ch.selectable()) w = Math.max(w, font.width(ClientChat.label(ch)));
        return w;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
