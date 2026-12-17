package com.pwp.api.chat;

/**
 * Очистка строки чата от клиента: §-коды (подделка цвета и «системных» строк), управляющие символы (переводы строк
 * рисуют фальшивые строки чата), невидимые символы (нулевой ширины, смена направления письма, разделители строк,
 * пустой Брайль и «заполнители» хангыля — пустые на вид сообщения и подмена порядка букв) и длина как у ванильного
 * чата. Клиенту не доверяем — пакет чата PWP читает до 32767 символов.
 */
public final class ChatText {
    private ChatText() {}

    /** Как ванильный чат. */
    public static final int MAX_LENGTH = 256;

    /** Очищенная строка; null — пусто после очистки (такое сообщение не шлём). */
    public static String clean(String raw) {
        if (raw == null) return null;
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_LENGTH));
        for (int i = 0; i < raw.length() && sb.length() < MAX_LENGTH; ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (unsafe(cp)) continue;
            if (sb.length() + Character.charCount(cp) > MAX_LENGTH) break;
            sb.appendCodePoint(cp);
        }
        String s = sb.toString().strip();
        return s.isEmpty() ? null : s;
    }

    /**
     * Текст одной строкой (описание и объявление клана, «о себе», обращения): переводы строк и прочие управляющие —
     * пробел, §-коды и невидимые — прочь, края обрезаны, не длиннее {@code max}. null → пустая строка.
     */
    public static String line(String raw, int max) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), Math.max(0, max) + 16));
        for (int i = 0; i < raw.length(); ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isISOControl(cp) || cp == 0x2028 || cp == 0x2029) sb.append(' ');
            else if (!unsafe(cp)) sb.appendCodePoint(cp);
        }
        String t = sb.toString().strip();
        if (t.length() <= max) return t;
        int end = Math.max(0, max);
        // суррогатную пару не рвём
        if (end > 0 && Character.isHighSurrogate(t.charAt(end - 1))) end--;
        return t.substring(0, end);
    }

    /**
     * Символ, которому не место в тексте игрока: §, управляющие, форматирующие ({@link Character#FORMAT}: нулевой
     * ширины U+200B–200F, направление письма U+202A–202E и U+2066–2069, U+FEFF…), разделители строк U+2028/2029,
     * пустой Брайль U+2800 и пустые «заполнители» хангыля.
     */
    public static boolean unsafe(int cp) {
        return cp == '§'
                || Character.isISOControl(cp)
                || Character.getType(cp) == Character.FORMAT
                || cp == 0x2028
                || cp == 0x2029
                || cp == 0x2800
                || cp == 0x115F
                || cp == 0x1160
                || cp == 0x3164
                || cp == 0xFFA0;
    }
}
