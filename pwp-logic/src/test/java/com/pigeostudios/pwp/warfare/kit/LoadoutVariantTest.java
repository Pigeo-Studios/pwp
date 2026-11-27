package com.pigeostudios.pwp.warfare.kit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.pigeostudios.pwp.warfare.kit.LoadoutVariant.Kind;
import org.junit.jupiter.api.Test;

class LoadoutVariantTest {
    @Test
    void bySuffix() {
        assertEquals(Kind.RED_DOT, LoadoutVariant.of("G36K (Red Dot)", "tacz:sight_t2", null));
        assertEquals(Kind.OPTIC, LoadoutVariant.of("АК-74М (Optic)", "rfp:1p87", null));
        assertEquals(Kind.SUPPRESSED, LoadoutVariant.of("Mk14 EBR (Suppressed)", "tacz:scope_acog_ta31", null));
    }

    @Test
    void byAttachmentWithoutSuffix() {
        assertEquals(Kind.IRON, LoadoutVariant.of("G36-C", null, null));
        assertEquals(Kind.RED_DOT, LoadoutVariant.of("M4A1", "tacz:sight_okp7", null));
        assertEquals(Kind.OPTIC, LoadoutVariant.of("M4A1", "tacz:scope_acog_ta31", null));
        assertEquals(Kind.SUPPRESSED, LoadoutVariant.of("MK11", null, "tacz:muzzle_silencer_phantom_s1"));
        assertEquals(Kind.OTHER, LoadoutVariant.of("X", "mod:strange_thing", null));
    }

    @Test
    void names() {
        assertEquals("G36K", LoadoutVariant.baseName("G36K (Red Dot)"));
        assertEquals("G36-C", LoadoutVariant.baseName("G36-C"));
        assertNull(LoadoutVariant.suffix("G36-C"));
        assertEquals("gui.pwpwarfare.deploy.variant.red_dot", LoadoutVariant.langKey(Kind.RED_DOT));
        assertNull(LoadoutVariant.langKey(Kind.OTHER));
    }
}
