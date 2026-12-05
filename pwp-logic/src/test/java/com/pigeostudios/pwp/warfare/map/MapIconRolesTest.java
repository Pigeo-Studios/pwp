package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.ui.color.TeamPalette;
import com.pwp.coreclient.ui.color.TeamShape.Relation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class MapIconRolesTest {
    private static final Path DIR = Path.of("../pwp-game/src/main/resources/assets/pwpwarfare/textures/gui/map_icons");

    @Test
    void parsesIndexLines() {
        List<MapIconRoles.Entry> es = MapIconRoles.parse(List.of(
                "# комментарий", "tank_r enemy tank tank_x", "hub_icon plate_friendly hub_icon", "bad", "x unknown y"));
        assertEquals(2, es.size());
        assertEquals(Relation.ENEMY, es.get(0).slot());
        assertEquals("tank_x", es.get(0).roleFor(true));
        assertEquals("tank", es.get(0).roleFor(false));
        assertTrue(es.get(1).plate());
        assertNull(es.get(1).shapedRole());
    }

    @Test
    void composeReproducesBodyWhiteAndRim() {
        int body = 0xFF3D8EF0;
        assertEquals(body, MapIconRoles.compose(0xFFFF0000, body, false));
        assertEquals(0xFFFFFFFF, MapIconRoles.compose(0xFF00FF00, body, false));
        assertEquals(TeamPalette.rimOf(body), MapIconRoles.compose(0xFF0000FF, body, false));
        assertEquals(0, MapIconRoles.compose(0x00FF0000, body, false));
        // символ на светлой плашке — тёмный
        assertEquals(MapIconRoles.DARK_SYMBOL, MapIconRoles.compose(0xFF00FF00, 0xFFFFF596, true));
    }

    @Test
    void generatedIndexPointsToExistingFiles() throws IOException {
        List<MapIconRoles.Entry> es =
                MapIconRoles.parse(Files.readAllLines(DIR.resolve("roles/index.txt"), StandardCharsets.UTF_8));
        assertTrue(es.size() > 80, "индекс генератора пуст: " + es.size());
        boolean enemyShaped = false;
        for (MapIconRoles.Entry e : es) {
            assertTrue(Files.isRegularFile(DIR.resolve(e.target() + ".png")), "нет значка " + e.target());
            assertTrue(Files.isRegularFile(DIR.resolve("roles/" + e.role() + ".png")), "нет роли " + e.role());
            if (e.shapedRole() != null) {
                assertEquals(Relation.ENEMY, e.slot(), "форма-ромб только у врага: " + e.target());
                assertTrue(Files.isRegularFile(DIR.resolve("roles/" + e.shapedRole() + ".png")));
                enemyShaped = true;
            }
        }
        assertTrue(enemyShaped, "у вражеских значков нет варианта-ромба");
    }
}
