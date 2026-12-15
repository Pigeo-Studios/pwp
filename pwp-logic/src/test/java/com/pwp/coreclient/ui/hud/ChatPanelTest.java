package com.pwp.coreclient.ui.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ChatPanelTest {
    @Test
    void panelKeepsLineFadeButUsesOwnToneAndCeiling() {
        // ванильный фон 0.5 → альфа 127 у свежей строки
        assertEquals(ChatPanel.ALPHA_CLOSED << 24 | ChatPanel.TONE, ChatPanel.lineBackground(127 << 24, 0.5, false));
        assertEquals(ChatPanel.ALPHA_OPEN << 24 | ChatPanel.TONE, ChatPanel.lineBackground(127 << 24, 0.5, true));
        // угасающая строка — вполовину
        int half = ChatPanel.lineBackground(64 << 24, 0.5, false) >>> 24;
        assertTrue(Math.abs(half - ChatPanel.ALPHA_CLOSED / 2) <= 1, "половина: " + half);
    }

    @Test
    void offInSettingsMeansNoBackground() {
        assertEquals(0, ChatPanel.lineBackground(0, 0.5, true));
        assertEquals(0, ChatPanel.lineBackground(127 << 24, 0.0, true));
    }

    @Test
    void inputIsChatWideButFitsScreen() {
        assertEquals(2 + 328, ChatPanel.inputRight(320, 800, 120));
        assertEquals(398, ChatPanel.inputRight(600, 400, 120), "не шире экрана");
        assertEquals(2 + 120, ChatPanel.inputRight(40, 800, 120), "не уже минимума");
    }

    @Test
    void roundedCornersTwoRows() {
        assertEquals(2, ChatPanel.cornerInset(0));
        assertEquals(1, ChatPanel.cornerInset(1));
        assertEquals(0, ChatPanel.cornerInset(2));
        assertEquals(0, ChatPanel.cornerInset(-1));
    }

    @Test
    void hintFadesWithLine() {
        assertEquals(1F, ChatPanel.fade(127 << 24, 0.5), 0.01F);
        assertEquals(0.5F, ChatPanel.fade(63 << 24, 0.5), 0.02F);
        assertEquals(1F, ChatPanel.fade(0, 0.0), "фон выключен — подсказка не гаснет от него");
    }

    @Test
    void tabHintShrinksOnNarrowInput() {
        assertEquals(ChatPanel.TabHint.FULL, ChatPanel.tabHint(300, 70, 25));
        assertEquals(ChatPanel.TabHint.SHORT, ChatPanel.tabHint(160, 70, 25));
        assertEquals(ChatPanel.TabHint.NONE, ChatPanel.tabHint(130, 70, 25));
    }
}
