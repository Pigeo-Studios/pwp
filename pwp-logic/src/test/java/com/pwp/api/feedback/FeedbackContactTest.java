package com.pwp.api.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FeedbackContactTest {

    @Test
    void telegramAcceptsNickWithAtOrLink() {
        assertEquals("tg:pigeo_dev", FeedbackContact.pack("tg", " @pigeo_dev "));
        assertEquals("tg:pigeo_dev", FeedbackContact.pack("tg", "https://t.me/pigeo_dev"));
        assertEquals("tg:pigeo_dev", FeedbackContact.pack("tg", "t.me/pigeo_dev"));
        assertEquals("", FeedbackContact.pack("tg", "abc")); // короче 5
        assertEquals("", FeedbackContact.pack("tg", "ник с пробелом"));
        assertEquals("", FeedbackContact.pack("tg", "+79990001122"));
    }

    @Test
    void discordAcceptsNewAndOldNicks() {
        assertEquals("ds:cool.name_1", FeedbackContact.pack("ds", "cool.name_1"));
        assertEquals("ds:Old#1234", FeedbackContact.pack("ds", "@Old#1234"));
        assertEquals("", FeedbackContact.pack("ds", "a"));
        assertEquals("", FeedbackContact.pack("ds", "<script>"));
        assertEquals("", FeedbackContact.pack("vk", "someone"));
    }

    @Test
    void packedFormIsChecked() {
        assertTrue(FeedbackContact.valid("tg:pigeo_dev"));
        assertFalse(FeedbackContact.valid("tg:@pigeo_dev"));
        assertFalse(FeedbackContact.valid("pigeo_dev"));
        assertFalse(FeedbackContact.valid(""));
        assertEquals("ds", FeedbackContact.type("ds:nick"));
        assertEquals("nick", FeedbackContact.nick("ds:nick"));
    }

    @Test
    void onlyBugsNeedContact() {
        assertNotNull(FeedbackRules.contactError("bug", ""));
        assertNull(FeedbackRules.contactError("bug", "ds:nick"));
        assertNull(FeedbackRules.contactError("idea", ""));
    }

    @Test
    void statuses() {
        assertEquals(FeedbackStatus.WORK, FeedbackStatus.parse("work"));
        assertNull(FeedbackStatus.parse("nope"));
        assertFalse(FeedbackStatus.OPEN.settable());
        assertFalse(FeedbackStatus.CLOSED.settable());
        assertTrue(FeedbackStatus.DONE.finished());
        assertFalse(FeedbackStatus.PLANNED.finished());
        for (FeedbackStatus s : FeedbackStatus.values()) assertTrue(s.code().length() <= 8, s.code());
    }
}
