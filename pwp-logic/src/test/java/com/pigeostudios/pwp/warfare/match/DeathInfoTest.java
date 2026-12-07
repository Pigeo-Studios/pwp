package com.pigeostudios.pwp.warfare.match;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.match.DeathInfo.Cause;
import org.junit.jupiter.api.Test;

class DeathInfoTest {
    @Test
    void classify() {
        assertEquals(Cause.STRIKE, DeathInfo.classify(false, true, true, true, false, false));
        assertEquals(Cause.SELF, DeathInfo.classify(false, true, false, true, true, false));
        assertEquals(Cause.VEHICLE, DeathInfo.classify(false, false, false, true, false, true));
        assertEquals(Cause.WEAPON, DeathInfo.classify(false, false, false, true, false, false));
        // граната с владельцем — стрелок
        assertEquals(Cause.WEAPON, DeathInfo.classify(false, true, false, true, false, false));
        assertEquals(Cause.FALL, DeathInfo.classify(true, false, false, false, false, false));
        assertEquals(Cause.EXPLOSION, DeathInfo.classify(false, true, false, false, false, false));
        assertEquals(Cause.OTHER, DeathInfo.classify(false, false, false, false, false, false));
        assertEquals(Cause.OTHER, Cause.of(99));
        assertEquals(Cause.FALL, Cause.of(Cause.FALL.ordinal()));
    }

    @Test
    void enemyMainZoneHasOwnCause() {
        // зона мейна противника убивает «kill()» без стрелка — своя причина, а не «Ранение» (OTHER)
        assertEquals(Cause.ENEMY_MAIN, DeathInfo.classify(true, false, false, false, false, false, false));
        assertEquals(Cause.OTHER, DeathInfo.classify(false, false, false, false, false, false, false));
        // номер в пакете — в конце (старый клиент получит OTHER, а не чужую причину)
        assertEquals(Cause.values().length - 1, Cause.ENEMY_MAIN.ordinal());
        assertEquals(Cause.ENEMY_MAIN, Cause.of(Cause.ENEMY_MAIN.ordinal()));
        assertFalse(DeathInfo.showBearing(Cause.ENEMY_MAIN));
        assertFalse(DeathInfo.showWeapon(Cause.ENEMY_MAIN));
        assertFalse(DeathInfo.revealName(Cause.ENEMY_MAIN, true));
    }

    @Test
    void visibilityEnemyIsAnonymous() {
        // враг: без ника, но оружие и направление — как метка «враг здесь»
        assertFalse(DeathInfo.revealName(Cause.WEAPON, false));
        assertTrue(DeathInfo.showBearing(Cause.WEAPON));
        assertTrue(DeathInfo.showWeapon(Cause.VEHICLE));
        // тимкилл — ник своего при любой причине, где виноват союзник (как в Squad)
        assertTrue(DeathInfo.revealName(Cause.WEAPON, true));
        assertTrue(DeathInfo.revealName(Cause.VEHICLE, true));
        assertTrue(DeathInfo.revealName(Cause.EXPLOSION, true)); // его мина/C4
        assertTrue(DeathInfo.revealName(Cause.STRIKE, true)); // удар своего командира
        // врагу командира не раскрываем никогда
        assertFalse(DeathInfo.revealName(Cause.STRIKE, false));
        assertFalse(DeathInfo.revealName(Cause.EXPLOSION, false));
        // удар командира: без направления (командир не там, откуда прилетело)
        assertFalse(DeathInfo.showBearing(Cause.STRIKE));
        assertFalse(DeathInfo.showBearing(Cause.FALL));
        assertFalse(DeathInfo.revealName(Cause.SELF, true));
    }

    @Test
    void bearingAndCompass() {
        // север — -Z, восток — +X
        assertEquals(0, DeathInfo.bearing(0, -10));
        assertEquals(90, DeathInfo.bearing(10, 0));
        assertEquals(180, DeathInfo.bearing(0, 10));
        assertEquals(270, DeathInfo.bearing(-10, 0));
        assertEquals(45, DeathInfo.bearing(10, -10));
        assertEquals(0, DeathInfo.compass8(0));
        assertEquals(0, DeathInfo.compass8(359));
        assertEquals(1, DeathInfo.compass8(45));
        assertEquals(2, DeathInfo.compass8(90));
        assertEquals(4, DeathInfo.compass8(180));
        assertEquals(7, DeathInfo.compass8(320));
    }

    @Test
    void relativeToView() {
        // смотрит на север (yaw 180), стрелок на востоке — справа
        assertEquals(90, DeathInfo.relative(90, 180F));
        assertEquals(2, DeathInfo.arrow8(DeathInfo.relative(90, 180F)));
        // смотрит на юг (yaw 0), стрелок на севере — сзади
        assertEquals(180, Math.abs(DeathInfo.relative(0, 0F)));
        assertEquals(4, DeathInfo.arrow8(DeathInfo.relative(0, 0F)));
        // смотрит на восток (yaw -90), стрелок на севере — слева
        assertEquals(-90, DeathInfo.relative(0, -90F));
        assertEquals(6, DeathInfo.arrow8(DeathInfo.relative(0, -90F)));
        // yaw за пределами 360 (Minecraft не нормализует)
        assertEquals(0, DeathInfo.relative(0, 180F + 720F));
    }

    @Test
    void meters() {
        assertEquals(85, DeathInfo.meters(84.6));
        assertEquals(1, DeathInfo.meters(0.2));
        assertEquals(1, DeathInfo.meters(Double.NaN));
        assertEquals(100_000, DeathInfo.meters(1e9));
    }
}
