package com.pwp.coreclient.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.social.Avatar;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AvatarGlyphsTest {
    static final Path RES = Path.of("..", "pwp-core", "src", "main", "resources", "assets");
    static final Path GAME = Path.of("..", "pwp-game", "src", "main", "resources", "assets");

    @Test
    void glyphsFollowTheLists() {
        assertEquals(AvatarGlyphs.NEUTRAL, AvatarGlyphs.glyph(Avatar.NEUTRAL));
        assertEquals(
                AvatarGlyphs.PATCH_BASE,
                AvatarGlyphs.glyph(new Avatar(Avatar.Kind.PATCH, CosmeticRules.PATCH_ICONS.get(0))));
        assertEquals(AvatarGlyphs.ROLE_BASE + 3, AvatarGlyphs.glyph(new Avatar(Avatar.Kind.ROLE, "medic")));
        assertEquals(AvatarGlyphs.NEUTRAL, AvatarGlyphs.glyph(new Avatar(Avatar.Kind.ROLE, "nobody")));
        assertFalse(AvatarGlyphs.tinted(new Avatar(Avatar.Kind.PATCH, "shield")));
        assertTrue(AvatarGlyphs.tinted(new Avatar(Avatar.Kind.ROLE, "medic")));
        assertTrue(CosmeticRules.PATCH_ICONS.size() < 0x100 && AvatarGlyphs.ROLE_ICONS.size() < 0x100);
    }

    /** Шрифт совпадает со списками, PNG на месте. Не сходится — {@code py -3 tools/generate_avatar_font.py}. */
    @Test
    void fontMatchesListsAndFilesExist() throws Exception {
        JsonObject font = JsonParser.parseString(
                        Files.readString(RES.resolve("pwp_core_client/font/avatar.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        Map<Integer, String> byChar = new HashMap<>();
        for (JsonElement e : font.getAsJsonArray("providers")) {
            JsonObject p = e.getAsJsonObject();
            JsonArray chars = p.getAsJsonArray("chars");
            byChar.put(chars.get(0).getAsString().codePointAt(0), p.get("file").getAsString());
        }
        String fix = " — py -3 tools/generate_avatar_font.py";
        assertEquals("pwpwarfare:gui/kits/none.png", byChar.get(AvatarGlyphs.NEUTRAL), "нейтральный" + fix);
        for (int i = 0; i < CosmeticRules.PATCH_ICONS.size(); i++) {
            String icon = CosmeticRules.PATCH_ICONS.get(i);
            assertEquals("pwp_cosmetics:patch/" + icon + ".png", byChar.get(AvatarGlyphs.PATCH_BASE + i), icon + fix);
        }
        for (int i = 0; i < AvatarGlyphs.ROLE_ICONS.size(); i++) {
            String role = AvatarGlyphs.ROLE_ICONS.get(i);
            assertEquals("pwpwarfare:gui/kits/" + role + ".png", byChar.get(AvatarGlyphs.ROLE_BASE + i), role + fix);
        }
        assertEquals(
                1 + CosmeticRules.PATCH_ICONS.size() + AvatarGlyphs.ROLE_ICONS.size(),
                byChar.size(),
                "лишние глифы" + fix);
        for (String f : byChar.values()) {
            String ns = f.substring(0, f.indexOf(':'));
            Path root = ns.equals("pwpwarfare") ? GAME : RES;
            Path png = root.resolve(ns).resolve("textures").resolve(f.substring(f.indexOf(':') + 1));
            assertTrue(Files.isRegularFile(png), "нет " + png);
        }
    }

    @Test
    void relationFromTeams() {
        assertEquals(com.pwp.api.chat.ChatRelation.NONE, com.pwp.api.chat.ChatRelation.of(null, "BLUE", false));
        assertEquals(com.pwp.api.chat.ChatRelation.NONE, com.pwp.api.chat.ChatRelation.of("BLUE", "NEUTRAL", false));
        assertEquals(com.pwp.api.chat.ChatRelation.ENEMY, com.pwp.api.chat.ChatRelation.of("RED", "BLUE", false));
        assertEquals(com.pwp.api.chat.ChatRelation.FRIENDLY, com.pwp.api.chat.ChatRelation.of("blue", "BLUE", false));
        assertEquals(com.pwp.api.chat.ChatRelation.SQUAD, com.pwp.api.chat.ChatRelation.of("BLUE", "BLUE", true));
    }
}
