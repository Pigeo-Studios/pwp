package com.pigeostudios.pwp.warfare.director;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class DirectorSceneTest {
    @Test
    void roundTrip() {
        DirectorScene s = new DirectorScene();
        s.name = "Колонна 1";
        s.vehicles.add(new DirectorScene.Vehicle("u-1", "superbwarfare:bmp_2", "{Health:100f}", 1, 64, 2, 90));
        s.vehicles.add(new DirectorScene.Vehicle("u-2", "superbwarfare:t_72", "{}", 1, 64, 18, 90));
        s.actors.add(new DirectorScene.Actor("Bot_01", "BLUE", "rifleman", 3.5, 64, 7.25, 45, -5, 0, 0, "{inv:[]}"));
        s.actors.add(new DirectorScene.Actor("Bot_02", "BLUE", "", 4, 64, 8, 0, 0, -1, -1, ""));
        s.route.add(new double[] {0, 64, 0});
        s.route.add(new double[] {0, 64, 100});
        s.column.add(1);
        s.column.add(0);
        s.gunner = DirectorScene.GUNNER_POINT;
        s.gunnerTarget = new double[] {10, 70, 120};
        s.strike = new double[] {5, 64, 130};
        s.time = "sunset";

        DirectorScene back = DirectorScene.fromJson(
                JsonParser.parseString(s.toJson().toString()).getAsJsonObject());
        assertEquals("Колонна 1", back.name);
        assertEquals(2, back.actors.size());
        assertEquals(s.actors.get(0), back.actors.get(0));
        assertEquals(s.vehicles.get(1), back.vehicles.get(1));
        assertEquals(2, back.route.size());
        assertEquals(100, back.route.get(1)[2]);
        assertEquals(java.util.List.of(1, 0), back.column);
        assertEquals(120, back.gunnerTarget[2]);
        assertNull(back.infantryGoal);
        assertEquals("sunset", back.time);
        assertTrue(back.taken());
    }

    @Test
    void brokenFieldsAreSkipped() {
        DirectorScene s = DirectorScene.fromJson(JsonParser.parseString(
                        "{\"actors\":[{\"name\":\"Bot_01\"},5],\"column\":[7,\"x\"],\"speedKmh\":999,\"route\":[[1,2]]}")
                .getAsJsonObject());
        assertTrue(s.actors.isEmpty());
        assertTrue(s.column.isEmpty());
        assertTrue(s.route.isEmpty());
        assertEquals(120, s.speedKmh);
        assertFalse(s.taken());
    }

    @Test
    void selections() {
        assertEquals(DirectorSelect.Kind.TEAM, DirectorSelect.parse("RED").kind());
        DirectorSelect squad = DirectorSelect.parse("SQUAD:BLUE:3");
        assertTrue(squad.matches("Bot_01", "BLUE", 3));
        assertFalse(squad.matches("Bot_01", "RED", 3));
        assertTrue(DirectorSelect.parse("BOT:Bot_07").matches("bot_07", "RED", 0));
        assertNull(DirectorSelect.parse("BOT:../x"));
        assertNull(DirectorSelect.parse("SQUAD:BLUE:0"));
        assertNull(DirectorSelect.parse("GREEN"));
        assertEquals("SQUAD:RED:2", DirectorSelect.parse("SQUAD:RED:2").spec());
        assertEquals("штурм_1.json", DirectorSelect.fileName(DirectorSelect.cleanName(" Штурм 1 ")));
        assertNull(DirectorSelect.cleanName("../../etc"));
    }
}
