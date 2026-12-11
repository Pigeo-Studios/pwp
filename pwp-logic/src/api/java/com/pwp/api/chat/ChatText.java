package com.pwp.api.chat;

/**
 * Очистка строки чата от клиента: §-коды (подделка цвета и «системных» строк), управляющие символы (переводы строк
 * рисуют фальшивые строки чата) и длина как у ванильного чата. Клиенту не доверяем — пакет чата PWP читает до 32767
 * символов.
 */
public final class ChatText {
    private ChatText() {}

    /** Как ванильный чат. */
    public static final int MAX_LENGTH = 256;

    /** Очищенная строка; null — пусто после очистки (такое сообщение не шлём). */
    public static String clean(String raw) {
        if (raw == null) return null;
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_LENGTH));
        for (int i = 0; i < raw.length() && sb.length() < MAX_LENGTH; i++) {
            char c = raw.charAt(i);
            if (c == '\u00a7' || Character.isISOControl(c)) continue;
            sb.append(c);
        }
        String s = sb.toString().strip();
        return s.isEmpty() ? null : s;
    }
}
