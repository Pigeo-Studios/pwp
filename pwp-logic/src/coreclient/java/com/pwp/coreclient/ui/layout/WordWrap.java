package com.pwp.coreclient.ui.layout;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

/**
 * Перенос строки только по пробелам — слово (в том числе «Штурмовик-гранатомётчик» с дефисом) никогда не рвётся между
 * строками (проверка раскладки CLIP_WORD считает словом всё между пробелами, аудит slot5). Не влезло в
 * {@code maxLines} строк или одно слово шире строки — эта строка последняя и кончается «…» (последнее слово обрезано —
 * это не разрыв переноса). {@code maxLines <= 0} — без ограничения строк.
 */
public final class WordWrap {
    private WordWrap() {}

    public static List<String> wrap(String text, int maxW, int maxLines, ToIntFunction<String> width) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isBlank() || maxW <= 0) return out;
        String[] words = text.trim().split("\\s+");
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            String cand = line.length() == 0 ? w : line + " " + w;
            if (width.applyAsInt(cand) <= maxW) {
                line.setLength(0);
                line.append(cand);
                continue;
            }
            boolean lastAllowed = maxLines > 0 && out.size() == maxLines - 1;
            if (line.length() > 0 && !lastAllowed) {
                // слово — на новую строку целиком
                out.add(line.toString());
                line.setLength(0);
                i--;
                continue;
            }
            // последняя разрешённая строка или слово шире строки: хвост в эту строку с «…», дальше не идём
            String rest = line.length() == 0 ? join(words, i) : line + " " + join(words, i);
            out.add(TextFit.ellipsize(rest, maxW, width));
            return out;
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    private static String join(String[] words, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < words.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(words[i]);
        }
        return sb.toString();
    }
}
