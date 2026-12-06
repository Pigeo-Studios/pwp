package com.pwp.core.bots;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BotOutboxTest {

    @Test
    void папкаИзНастроекВышеОкружения() {
        assertEquals(Path.of("/opt/pwp/bots/commands").toAbsolutePath().normalize(),
                BotOutbox.resolve("/opt/pwp/bots/commands", "/elsewhere"));
    }

    @Test
    void безНастройкиОкружениеИлиСоседняяПапкаБотов() {
        assertEquals(Path.of("/env/cmds").toAbsolutePath().normalize(), BotOutbox.resolve("  ", "/env/cmds"));
        assertEquals(Path.of("../bots/commands").toAbsolutePath().normalize(), BotOutbox.resolve(null, null));
    }

    @Test
    void никНеЛомаетJson() {
        Map<String, Object> cmd = new LinkedHashMap<>();
        cmd.put("action", "send");
        cmd.put("text", "Ник \"<b>\\ \n</b>");
        JsonObject o = JsonParser.parseString(BotOutbox.toJson(cmd)).getAsJsonObject();
        assertEquals("Ник \"<b>\\ \n</b>", o.get("text").getAsString());
    }

    @Test
    void безTelegramНичегоНеШлём() {
        assertFalse(BotOutbox.send(0, "test", "x"));
        assertEquals("a &lt;b&gt; &amp;", BotOutbox.escapeHtml("a <b> &"));
    }
}
