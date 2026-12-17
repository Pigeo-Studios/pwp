package com.pwp.coreclient.chat;

import com.pwp.api.chat.ChatChannel;
import com.pwp.api.chat.ChatMentions;
import com.pwp.api.chat.ChatRelation;
import com.pwp.api.social.Avatar;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.TeamColors;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.social.ClientClan;
import com.pwp.coreclient.ui.UISound;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.GuiMessageTag;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

/**
 * Чат PWP на клиенте (волна 3): выбранный канал строки ввода (один на сессию — и ванильный чат T, и чат меню K),
 * одна история строк (её же рисует чат меню K) и сборка строки из {@link ChatNet.Line}: аватарка (глиф шрифта
 * {@link AvatarGlyphs}), плашка канала, тег клана, ник цветом стороны (клик — профиль), текст. Строка уходит в
 * ванильный {@code ChatComponent}: позиция ({@code Hud.onChatPosition}), прокрутка, затухание и глубина — его.
 */
public final class ClientChat {
    private ClientChat() {}

    public static final int HISTORY = 50;

    /** Свой отряд в бою — ставит pwp-game (клиентские отряды); по умолчанию — нет. */
    public static volatile BooleanSupplier squadProbe = () -> false;

    private static ChatChannel chosen;
    private static final List<Component> HISTORY_LINES = new ArrayList<>();

    // ───────────────────────────── канал ─────────────────────────────

    public static boolean hasTeam() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null
                && mc.player.getTeam() != null
                && !"NEUTRAL".equals(mc.player.getTeam().getName());
    }

    public static boolean hasClan() {
        return ClientClan.state().clan() != null;
    }

    /** В пати и пати работает здесь (лобби) — канал «Пати». */
    public static boolean hasParty() {
        var st = com.pwp.coreclient.social.ClientParty.state();
        return st.lobby() && st.inParty();
    }

    public static List<ChatChannel> available() {
        return ChatChannel.selectable(hasTeam(), squadProbe.getAsBoolean(), hasParty(), hasClan());
    }

    /** Канал, в который сейчас уйдёт строка: выбранный, если он есть, иначе по умолчанию (в бою — команда). */
    public static ChatChannel channel() {
        return ChatChannel.effective(chosen, hasTeam(), squadProbe.getAsBoolean(), hasParty(), hasClan());
    }

    /** Tab: следующий доступный (выбор помнится до выхода из игры). */
    public static ChatChannel cycle() {
        chosen = ChatChannel.next(channel(), available());
        UISound.click();
        return chosen;
    }

    public static Component label(ChatChannel ch) {
        return Component.translatable("pwp_core.chat.channel." + ch.id());
    }

    /** Цвет канала: свои — цвет команды, отряд — цвет отряда ({@code TeamPalette}); клан, ЛС, персонал — тема. */
    public static int color(ChatChannel ch) {
        return switch (ch) {
            case ALL -> PWPTheme.Text.MUTED;
            case TEAM -> TeamColors.friendly();
            case SQUAD, PARTY -> TeamColors.squad();
            case CLAN -> PWPTheme.Colors.INFO;
            case DM_IN, DM_OUT -> PWPTheme.Colors.ACCENT;
            case STAFF -> PWPTheme.Text.DANGER;
        };
    }

    /** Отправить строку в выбранный канал (строка ввода T и чат меню K). */
    public static void say(String text) {
        if (text == null || text.isBlank() || Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new ChatNet.Say(channel().ordinal(), text));
    }

    // ───────────────────────────── строки ─────────────────────────────

    /** Одна история на ванильный чат и чат меню K: новые сверху. */
    public static List<Component> history() {
        return Collections.unmodifiableList(HISTORY_LINES);
    }

    /** Системная строка игры (ванильная) — тоже в историю меню K. */
    public static void remember(Component line) {
        HISTORY_LINES.add(0, line);
        while (HISTORY_LINES.size() > HISTORY) HISTORY_LINES.remove(HISTORY_LINES.size() - 1);
    }

    /** Выход с сервера: история чата меню K — как ванильный чат, с чистого листа. */
    public static void clearHistory() {
        HISTORY_LINES.clear();
    }

    static void receive(ChatNet.Line line) {
        Minecraft mc = Minecraft.getInstance();
        String me = mc.player == null ? "" : mc.player.getGameProfile().getName();
        boolean mention = !line.nick().equalsIgnoreCase(me) && ChatMentions.mentions(line.text(), me);
        // HUD-чат — «лентой»: канал — цветная полоса строки (метка), без «[КАНАЛ]»; история меню K и деплоя полосы
        // не рисует — там строка с плашкой канала
        mc.gui.getChat().addMessage(format(line, mention, false), null, tag(line, mention));
        remember(format(line, mention, true));
        if (mention) UISound.mention();
    }

    /** Строка чата с плашкой «[КАНАЛ]» — для истории меню K и деплоя. */
    public static Component format(ChatNet.Line line, boolean mention) {
        return format(line, mention, true);
    }

    /**
     * Метка строки HUD-чата: её цвет ванильный чат рисует полосой слева от строки — это и есть канал (вид «лента»,
     * {@code ChatPanel}); упоминание меня — полоса акцентом. Наведение на полосу в открытом чате — имя канала.
     */
    public static GuiMessageTag tag(ChatNet.Line line, boolean mention) {
        ChatChannel ch = ChatChannel.byId(line.channel());
        int color = mention ? PWPTheme.Colors.ACCENT : color(ch);
        return new GuiMessageTag(rgb(color), null, plate(line, ch), "PWP");
    }

    private static Component plate(ChatNet.Line line, ChatChannel ch) {
        return (line.flags() & ChatNet.FLAG_DISCORD) != 0
                ? Component.translatable("pwp_core.chat.channel.clan_ds")
                : label(ch);
    }

    /**
     * Строка чата из пакета (её же собирает галерея {@code core.chat.lines}). {@code withPlate} — с «[КАНАЛ]» и «▌»
     * упоминания (история); без — для HUD-чата, где канал и упоминание показывает полоса ({@link #tag}).
     */
    public static Component format(ChatNet.Line line, boolean mention, boolean withPlate) {
        ChatChannel ch = ChatChannel.byId(line.channel());
        ChatRelation rel = ChatRelation.byId(line.relation());
        int nickColor = nickColor(rel);
        MutableComponent out = Component.empty();
        if (mention && withPlate) {
            out.append(Component.literal("▌").withStyle(s -> s.withColor(rgb(PWPTheme.Colors.ACCENT))));
        }
        out.append(AvatarIcon.of(Avatar.parse(line.avatar()), nickColor));
        out.append(" ");
        if (withPlate) {
            out.append(Component.literal("[")
                    .append(plate(line, ch))
                    .append("] ")
                    .withStyle(s -> s.withColor(rgb(color(ch)))));
        }
        if (!line.tag().isEmpty()) {
            out.append(tag(TagStyle.parse(line.tagStyle(), 0xFFFFFF), line.tag()));
            out.append(" ");
        }
        MutableComponent nick = Component.literal(line.nick()).withStyle(s -> s.withColor(rgb(nickColor)));
        if (!line.uuid().isEmpty()) {
            String cmd = "/pwpplayer " + line.uuid() + " " + line.nick().replaceAll("[^A-Za-z0-9_]", "");
            nick.withStyle(s -> s.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, cmd))
                    .withHoverEvent(new HoverEvent(
                            HoverEvent.Action.SHOW_TEXT, Component.translatable("pwp_core.chat.nick_hover"))));
        }
        out.append(nick);
        // откуда строка, если не из игры (волна 3Б): «· сайт», «· лаунчер»
        String from = (line.flags() & ChatNet.FLAG_SITE) != 0
                ? "site"
                : (line.flags() & ChatNet.FLAG_LAUNCHER) != 0
                        ? "launcher"
                        : !withPlate && (line.flags() & ChatNet.FLAG_DISCORD) != 0 ? "discord" : null;
        if (from != null)
            out.append(Component.literal(" · ")
                    .append(Component.translatable("pwp_core.chat.from." + from))
                    .withStyle(s -> s.withColor(rgb(PWPTheme.Text.MUTED))));
        out.append(Component.literal(": ").withStyle(s -> s.withColor(rgb(PWPTheme.Text.MUTED))));
        int textColor = mention ? PWPTheme.Colors.ACCENT : PWPTheme.Text.BODY;
        out.append(Component.literal(line.text()).withStyle(s -> s.withColor(rgb(textColor))));
        return out;
    }

    /** Ник цветом стороны: отряд, свои, враг — {@code TeamPalette}; вне матча — обычный текст. */
    static int nickColor(ChatRelation rel) {
        return switch (rel) {
            case SQUAD -> TeamColors.squad();
            case FRIENDLY -> TeamColors.friendly();
            case ENEMY -> TeamColors.enemy();
            case NONE -> PWPTheme.Text.BODY;
        };
    }

    /** Тег в рамке вида клана — застывший кадр (как {@code ClanService.tagComponent}); анимацию чат не рисует. */
    static MutableComponent tag(TagStyle style, String tag) {
        String s = style.framed(tag);
        int len = s.codePointCount(0, s.length());
        MutableComponent out = Component.empty();
        int i = 0;
        for (int off = 0; off < s.length(); i++) {
            int cp = s.codePointAt(off);
            int rgb = style.rgbAt(i, len, 0, true);
            out.append(
                    Component.literal(new String(Character.toChars(cp))).withStyle(st -> st.withColor(rgb & 0xFFFFFF)));
            off += Character.charCount(cp);
        }
        return out;
    }

    private static int rgb(int argb) {
        return argb & 0xFFFFFF;
    }
}
