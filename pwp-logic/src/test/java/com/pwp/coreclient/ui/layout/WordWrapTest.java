package com.pwp.coreclient.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

/** Перенос экрана K: слова не рвутся (CLIP_WORD аудита slot5), не влезло — «…» только в последней строке. */
class WordWrapTest {
    private static final ToIntFunction<String> W = s -> s.length() * 6;
    private static final String LONG = "Штурмовик-гранатомётчик тяжёлой огневой поддержки отряда";

    @Test
    void neverBreaksAWordAcrossLines() {
        for (int w = 60; w <= 400; w += 7) {
            for (int max : new int[] {0, 1, 2, 3}) {
                List<String> lines = WordWrap.wrap(LONG, w, max, W);
                assertFalse(LayoutAudit.wordBroken(LONG, lines), w + "/" + max + " " + lines);
                for (String l : lines) assertTrue(W.applyAsInt(l) <= w, "шире строки: " + l);
                if (max > 0) assertTrue(lines.size() <= max);
                for (int i = 0; i < lines.size() - 1; i++)
                    assertFalse(lines.get(i).endsWith(TextFit.ELLIPSIS));
            }
        }
    }

    @Test
    void fitsWithoutEllipsisWhenRoomy() {
        List<String> lines = WordWrap.wrap(LONG, 150, 0, W);
        assertEquals(String.join(" ", lines), LONG);
        assertEquals(List.of("Колючая", "проволока"), WordWrap.wrap("Колючая проволока", 60, 2, W));
    }
}
