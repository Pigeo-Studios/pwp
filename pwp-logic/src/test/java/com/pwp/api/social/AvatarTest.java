package com.pwp.api.social;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class AvatarTest {
    @Test
    void patchThenRoleThenNeutral() {
        assertEquals(new Avatar(Avatar.Kind.PATCH, "shield"), Avatar.choose("shield", "Medic", true, false));
        assertEquals(new Avatar(Avatar.Kind.ROLE, "medic"), Avatar.choose("", "Medic", true, false));
        assertEquals(Avatar.NEUTRAL, Avatar.choose("", "none", true, false));
        assertEquals(Avatar.NEUTRAL, Avatar.choose("", "", true, false));
        // лобби, сайт, лаунчер: роли нет — нашивка или нейтральный
        assertEquals(new Avatar(Avatar.Kind.PATCH, "star"), Avatar.choose("star", "Medic", false, false));
        assertEquals(Avatar.NEUTRAL, Avatar.choose(null, "Medic", false, false));
    }

    @Test
    void enemyInFightIsNeutral() {
        // нашивку и роль врага в бою никто не видит (CosmeticLooks — только своей команде)
        assertEquals(Avatar.NEUTRAL, Avatar.choose("shield", "Medic", true, true));
    }

    @Test
    void wireFormatRoundTripsAndRejectsJunk() {
        for (Avatar a : new Avatar[] {
            new Avatar(Avatar.Kind.PATCH, "rally_1"), new Avatar(Avatar.Kind.ROLE, "Rifleman"), Avatar.NEUTRAL
        }) assertEquals(a, Avatar.parse(a.encode()));
        assertEquals(Avatar.NEUTRAL, Avatar.parse("p:../../etc"));
        assertEquals(Avatar.NEUTRAL, Avatar.parse("x:shield"));
        assertEquals(Avatar.NEUTRAL, Avatar.parse("p:§c"));
    }
}
