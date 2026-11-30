package com.pwp.api.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** «Баг или идея»: хвост лога без секретов, проверка текста, кулдаун. */
class FeedbackRulesTest {

    private static String r(String s) {
        return FeedbackRules.redactLine(s);
    }

    @Test
    void secretsAreRedacted() {
        assertFalse(r("--accessToken abc.def.ghi --version 1.20.1").contains("abc.def"));
        assertTrue(r("--accessToken abc.def.ghi --version 1.20.1").contains("--version 1.20.1"));
        assertFalse(r("Authorization: Bearer sk_live_1234567890abcdef").contains("sk_live"));
        assertFalse(r("{\"apiKey\": \"s3cr3t-value\"}").contains("s3cr3t"));
        assertFalse(r("token=abcdef123&x=1").contains("abcdef123"));
        assertFalse(r("password: hunter2").contains("hunter2"));
        assertFalse(r("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTYifQ.abcdefghijk").contains("eyJ"));
        assertFalse(r("session 0123456789abcdef0123456789abcdef ok").contains("0123456789abcdef0123"));
        assertFalse(r("mail me: player.one@example.com").contains("example.com"));
    }

    @Test
    void addressesAndUserPathsAreRedacted() {
        assertFalse(r("Connecting to 192.168.1.20:25565").contains("192.168"));
        assertFalse(r("Core API http://127.0.0.1:8080/api").contains("127.0.0.1"));
        assertFalse(r("bound to fe80::1ff:fe23:4567:890a").contains("fe80::1ff"));
        String p = r("Loading C:\\Users\\Ivan Petrov\\AppData\\Roaming\\.minecraft\\mods\\a.jar");
        assertFalse(p.contains("Ivan"), p);
        assertTrue(p.contains("\\Users\\<user>\\AppData"), p);
        assertFalse(r("/home/ivan/.minecraft/logs").contains("ivan"));
    }

    @Test
    void ordinaryLinesStay() {
        String line = "[12:00:01] [Render thread/INFO] [pwpwarfare/]: Deploy screen opened 1.20.1-47.3.0";
        assertEquals(line, r(line));
        String stack = "\tat com.pigeostudios.pwp.warfare.client.gui.VictoryScreen.render(VictoryScreen.java:200)";
        assertEquals(stack, r(stack));
        String mixin = "Mixing com/pigeostudios/pwp/warfare/mixin/RespawnTimerMixin into net/minecraft/x/Y";
        assertEquals(mixin, r(mixin));
    }

    /** Стенд 30.11: «minecraft:&lt;скрыто&gt;.png» — путь текстуры съедал шаблон base64 (40+ символов с цифрой). */
    @Test
    void resourceIdsStay() {
        String tex =
                "[Render thread/WARN]: Missing texture minecraft:textures/entity/player/wide/steve_skin_variant_2.png";
        assertEquals(tex, r(tex));
        String model = "Unable to load model: 'pwpwarfare:item/weapons/rifle_ak74m_scope_variant_1x4#inventory'";
        assertTrue(r(model).contains("pwpwarfare:item/weapons/rifle_ak74m_scope_variant_1x4"), r(model));
        String skin = "Downloading minecraft:skins/0123456789abcdef0123456789abcdef01234567";
        assertEquals(skin, r(skin));
        assertEquals(
                "tacz:ak47 and pwp_core_client:textures/gui/hub/icon_12.png",
                r("tacz:ak47 and pwp_core_client:textures/gui/hub/icon_12.png"));
    }

    @Test
    void secretsInsideResourceShapedTextStillRedacted() {
        // токен по ключу, адрес с портом, URL и «ключ» в виде ns:hex — не ресурсы
        assertFalse(r("token:abcdef1234567890").contains("abcdef1234"));
        assertFalse(r("server localhost:8080 and 127.0.0.1:8080").contains("127.0.0.1"));
        assertFalse(r("sid:0123456789abcdef0123456789abcdef").contains("0123456789abcdef0123"));
        assertFalse(r("GET http://example.org/AbCdEf0123456789AbCdEf0123456789AbCdEf0123")
                .contains("AbCdEf0123456789AbCd"));
        assertFalse(r("--username Ivan --version 1.20.1").contains("Ivan"));
        String p = r("Loading c:/users/ivan/appdata/.minecraft/mods");
        assertFalse(p.contains("ivan"), p);
        // заглушка не протекает в текст
        assertFalse(r("a minecraft:stone b").contains("\u0001"));
    }

    @Test
    void longLineIsCutAndControlCharsRemoved() {
        String s = r("x".repeat(1000) + "\u0007");
        assertEquals(FeedbackRules.MAX_LINE + 1, s.length());
        assertFalse(r("a\u0000b").contains("\u0000"));
    }

    @Test
    void tailKeepsLastLinesWithinLimit() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 500; i++) lines.add("line " + i + " " + "y".repeat(200));
        String t = FeedbackRules.tail(lines);
        assertTrue(t.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= FeedbackRules.MAX_LOG_BYTES);
        String ru = FeedbackRules.tail(java.util.Collections.nCopies(200, "кириллица ".repeat(20)));
        assertTrue(ru.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= FeedbackRules.MAX_LOG_BYTES);
        assertTrue(t.contains("line 499 "), "свежие строки на месте");
        assertFalse(t.contains("line 299 "), "старше 200 последних — нет");
        assertTrue(t.startsWith("line "), "строки целиком, без обрывков");
        assertEquals("", FeedbackRules.tail(List.of()));
        assertFalse(FeedbackRules.clean("ip 10.0.0.1\npassword=x").contains("10.0.0.1"));
    }

    @Test
    void textAndKindChecked() {
        assertNull(FeedbackRules.textError("bug", "Карта не открывается после смерти"));
        assertNull(FeedbackRules.textError("IDEA", "Добавить ночной режим карты"));
        assertEquals("pwp_core.feedback.error.kind", FeedbackRules.textError("spam", "достаточно длинный текст"));
        assertEquals("pwp_core.feedback.error.short", FeedbackRules.textError("bug", "  коротко  "));
        assertEquals("pwp_core.feedback.error.long", FeedbackRules.textError("bug", "x".repeat(501)));
    }

    @Test
    void cooldown() {
        assertEquals(0, FeedbackRules.waitSeconds(null, 1000));
        long last = 1_000_000;
        assertEquals(300, FeedbackRules.waitSeconds(last, last));
        assertEquals(1, FeedbackRules.waitSeconds(last, last + 299_500));
        assertEquals(0, FeedbackRules.waitSeconds(last, last + 300_000));
    }
}
