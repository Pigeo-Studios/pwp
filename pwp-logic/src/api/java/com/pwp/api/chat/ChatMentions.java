package com.pwp.api.chat;

import java.util.Locale;

/**
 * Упоминание {@code @ник} в строке чата: подсветка строки и тихий звук у того, кого упомянули. Ник — целым словом
 * (символы ника Minecraft: латиница, цифры, «_»), без учёта регистра; своё собственное сообщение не упоминание.
 */
public final class ChatMentions {
    private ChatMentions() {}

    public static boolean mentions(String text, String nick) {
        if (text == null || nick == null || nick.isBlank() || text.length() <= nick.length()) return false;
        String t = text.toLowerCase(Locale.ROOT);
        String n = "@" + nick.toLowerCase(Locale.ROOT);
        for (int i = t.indexOf(n); i >= 0; i = t.indexOf(n, i + 1)) {
            boolean startOk = i == 0 || !nickChar(t.charAt(i - 1));
            int end = i + n.length();
            boolean endOk = end >= t.length() || !nickChar(t.charAt(end));
            if (startOk && endOk) return true;
        }
        return false;
    }

    static boolean nickChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || (c >= 'A' && c <= 'Z');
    }
}
