package com.pwp.coreclient.chat;

import com.pwp.api.chat.ChatChannel;
import com.pwp.api.chat.ChatText;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.coreserver.chat.ChatLines;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;

/**
 * Пакеты чата PWP (волна 3, docs/LAUNCH_PROGRAM.md): строка чата структурой и «сказать в канал». Сервер шлёт
 * {@link Line} каждому читателю отдельно — с тем, что этому читателю можно знать (сторона, аватарка); клиент сам
 * собирает строку ({@link ClientChat}). Системные строки игры остаются ванильными.
 */
public final class ChatNet {
    private ChatNet() {}

    public static final int MAX_TEXT = 512;
    public static final int MAX_NICK = 64;

    /** Флаг {@link Line#flags}: строка клана из Discord. */
    public static final int FLAG_DISCORD = 1;
    /** Флаги {@link Line#flags} (волна 3Б): строка написана на сайте / в лаунчере. */
    public static final int FLAG_SITE = 2;

    public static final int FLAG_LAUNCHER = 4;

    /** Флаг по источнику строки core ({@code ds}, {@code site}, {@code launcher}; пусто — игра). */
    public static int sourceFlag(String source) {
        return switch (source == null ? "" : source) {
            case "ds" -> FLAG_DISCORD;
            case "site" -> FLAG_SITE;
            case "launcher" -> FLAG_LAUNCHER;
            default -> 0;
        };
    }

    /**
     * Строка чата: канал ({@link ChatChannel}), автор (uuid — пусто у Discord и консоли), текст, тег клана и его вид
     * ({@code TagStyle.encode}), кем автор приходится читателю ({@code ChatRelation}) и аватарка ({@code Avatar.encode}).
     */
    public record Line(
            int channel,
            String uuid,
            String nick,
            String text,
            String tag,
            String tagStyle,
            int relation,
            String avatar,
            int flags)
            implements Net.S2C {
        public static void encode(Line m, FriendlyByteBuf b) {
            b.writeByte(m.channel);
            b.writeUtf(m.uuid, 36);
            b.writeUtf(m.nick, MAX_NICK);
            b.writeUtf(m.text, MAX_TEXT);
            b.writeUtf(m.tag, 16);
            b.writeUtf(m.tagStyle, 64);
            b.writeByte(m.relation);
            b.writeUtf(m.avatar, 80);
            b.writeByte(m.flags);
        }

        public static Line decode(FriendlyByteBuf b) {
            return new Line(
                    b.readByte(),
                    b.readUtf(36),
                    b.readUtf(MAX_NICK),
                    b.readUtf(MAX_TEXT),
                    b.readUtf(16),
                    b.readUtf(64),
                    b.readByte(),
                    b.readUtf(80),
                    b.readByte());
        }

        @Override
        public void handleClient() {
            ClientChat.receive(this);
        }
    }

    /** «Сказать» в выбранный канал строки ввода (Tab по кругу). Можно ли — проверяет сервер. */
    public record Say(int channel, String text) implements Net.C2S {
        public static void encode(Say m, FriendlyByteBuf b) {
            b.writeByte(m.channel);
            b.writeUtf(m.text, ChatText.MAX_LENGTH);
        }

        public static Say decode(FriendlyByteBuf b) {
            return new Say(b.readByte(), b.readUtf(ChatText.MAX_LENGTH));
        }

        @Override
        public String validate() {
            if (channel < 0
                    || channel >= ChatChannel.values().length
                    || !ChatChannel.byId(channel).selectable()) return "channel: " + channel;
            return Validate.text("text", text, ChatText.MAX_LENGTH);
        }

        @Override
        public void handle(ServerPlayer sender) {
            ChatLines.say(sender, ChatChannel.byId(channel), text);
        }
    }
}
