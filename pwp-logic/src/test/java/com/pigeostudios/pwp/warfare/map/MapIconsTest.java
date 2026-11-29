package com.pigeostudios.pwp.warfare.map;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class MapIconsTest {
    @Test
    void ordersAndArtilleryHaveOwnIcons() {
        assertEquals("marker_attack", MapIcons.file("order_attack", "_g"));
        assertEquals("artillery_request_marker", MapIcons.file("art_request", "_y"));
        assertEquals("tank_r", MapIcons.file("tank", MapIcons.suffix("enemy")));
        assertEquals("infantry_y", MapIcons.file("infantry", MapIcons.suffix("team")));
        assertEquals("rally_g", MapIcons.file("rally", MapIcons.suffix("squad")));
    }
}
