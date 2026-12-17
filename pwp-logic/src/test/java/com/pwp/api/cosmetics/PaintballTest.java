package com.pwp.api.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class PaintballTest {
    private static final double E = 1e-6;

    @Test
    void ballFallsAndSlows() {
        double[] pos = {0, 0, 0}, vel = {Paintball.SPEED, 0, 0};
        for (int i = 0; i < 20; i++) Paintball.step(pos, vel);
        assertTrue(pos[0] > 40 && pos[0] < 50, "≈ 45 блоков за секунду");
        assertTrue(pos[1] < -3, "дуга вниз");
        assertTrue(vel[0] < Paintball.SPEED);
    }

    @Test
    void popperForAllyMarkerForVeteran() {
        assertTrue(Paintball.allowed(Paintball.CONFETTI, 1));
        assertFalse(Paintball.allowed(Paintball.PAINT, 1));
        assertTrue(Paintball.allowed(Paintball.PAINT, 2));
        assertFalse(Paintball.allowed(Paintball.CONFETTI, 0));
        assertTrue(Paintball.cooldown(Paintball.CONFETTI) > Paintball.cooldown(Paintball.PAINT));
        assertTrue(Paintball.maxTicks(Paintball.CONFETTI) < Paintball.maxTicks(Paintball.PAINT));
    }

    @Test
    void colorIsStablePerPlayer() {
        UUID id = UUID.fromString("00000000-0000-0000-0000-000000000042");
        assertEquals(Paintball.color(id), Paintball.color(id));
        boolean inPalette = false;
        for (int c : Paintball.COLORS) inPalette |= c == Paintball.color(id);
        assertTrue(inPalette);
    }

    @Test
    void splatFadesAtEnd() {
        assertEquals(1F, Paintball.alpha(0, 60_000, 1_000), E);
        assertEquals(0.5F, Paintball.alpha(0, 60_000, 57_000), 1e-3);
        assertTrue(Paintball.alpha(0, 60_000, 60_000) < 0);
    }

    @Test
    void faceSplatOverhangsOnlyWhereThePlaneGoesOn() {
        boolean[] none = {false, false, false, false};
        double[] c = Paintball.clampOnFace(0.05, 0.97, 0.8, none);
        assertEquals(0.4, c[0], E);
        assertEquals(0.6, c[1], E);
        boolean[] left = {true, false, false, false};
        assertEquals(0.05, Paintball.clampOnFace(0.05, 0.5, 0.8, left)[0], E, "слева та же плоскость — можно заходить");
    }

    @Test
    void frontHitOnChestLandsOnBodyFront() {
        // игрок смотрит на юг (+z, yaw 0), выстрел ему в грудь спереди (летит на север, −z)
        double[] m = Paintball.toModel(0, 1.2, 0.2, 0F);
        double[] d = Paintball.dirToModel(0, 0, -1, 0F);
        Paintball.BodySplat s = Paintball.onBody(m, d, false, Paintball.BODY_SIZE);
        assertEquals(Paintball.Part.BODY, s.part());
        assertEquals(2, s.axis());
        assertEquals(-1, s.sign(), "перед модели — −z");
        assertEquals(-2, s.plane(), E);
    }

    @Test
    void rightSideOfPlayerIsRightArm() {
        // смотрит на юг: правая рука — на западе (−x); выстрел с запада на восток
        double[] m = Paintball.toModel(-0.4, 1.1, 0, 0F);
        double[] d = Paintball.dirToModel(1, 0, 0, 0F);
        Paintball.BodySplat s = Paintball.onBody(m, d, false, Paintball.BODY_SIZE);
        assertEquals(Paintball.Part.RIGHT_ARM, s.part());
        assertEquals(0, s.axis());
        assertEquals(-1, s.sign(), "внешняя грань правой руки — −x");
    }

    @Test
    void headshotFromBehindTurnedPlayer() {
        // смотрит на восток (yaw −90), выстрел в затылок: летит на восток (+x)
        double[] m = Paintball.toModel(-0.25, 1.75, 0, -90F);
        double[] d = Paintball.dirToModel(1, 0, 0, -90F);
        Paintball.BodySplat s = Paintball.onBody(m, d, false, Paintball.BODY_SIZE);
        assertEquals(Paintball.Part.HEAD, s.part());
        assertEquals(2, s.axis());
        assertEquals(1, s.sign(), "затылок — +z модели");
    }

    @Test
    void splatStaysInsideNarrowFace() {
        double[] m = Paintball.toModel(-0.1, 0.3, 0.2, 0F); // голень спереди
        Paintball.BodySplat s = Paintball.onBody(m, Paintball.dirToModel(0, 0, -1, 0F), true, 10);
        assertTrue(s.size() <= 4 + E, "не шире ноги");
        assertTrue(s.part() == Paintball.Part.RIGHT_LEG || s.part() == Paintball.Part.LEFT_LEG);
    }
}
