package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TruckSupplyTest {

    @Test
    void unloadAllThatFits() {
        assertEquals(500, TruckSupply.unload(500, 0));
        assertEquals(100, TruckSupply.unload(100, 0));
        assertEquals(750, TruckSupply.splitBuild(1000, 75));
        assertEquals(0, TruckSupply.splitBuild(1000, -5));
        assertEquals(1000, TruckSupply.splitBuild(1000, 140));
        assertEquals(50, TruckSupply.unload(500, FobSupply.CAP - 50));
        assertEquals(0, TruckSupply.unload(500, FobSupply.CAP));
    }

    @Test
    void unloadAllSwitchesToAmmoWhenBuildPoolFull() {
        assertEquals(Boolean.TRUE, TruckSupply.unloadAllBuild(300, 200, 0, 0));
        // пул стройки полон — дальше патроны, а не «готово» с грузом в машине
        assertEquals(Boolean.FALSE, TruckSupply.unloadAllBuild(300, 200, FobSupply.CAP, 0));
        assertEquals(Boolean.FALSE, TruckSupply.unloadAllBuild(0, 200, 0, 0));
        assertEquals(null, TruckSupply.unloadAllBuild(300, 200, FobSupply.CAP, FobSupply.CAP));
        assertEquals(null, TruckSupply.unloadAllBuild(0, 0, 0, 0));
    }

    @Test
    void loadLimitedByRoomAndSource() {
        assertEquals(250, TruckSupply.load(0, 0, 1000, Integer.MAX_VALUE));
        assertEquals(100, TruckSupply.load(500, 400, 1000, Integer.MAX_VALUE));
        assertEquals(30, TruckSupply.load(0, 0, 1000, 30));
        assertEquals(0, TruckSupply.load(600, 400, 1000, 999));
        assertEquals(500, TruckSupply.half(1000));
    }

    @Test
    void stepsTowardsTargetAtRate() {
        assertEquals(50, TruckSupply.stepTowards(0, 250, 50));
        assertEquals(250, TruckSupply.stepTowards(230, 250, 50));
        assertEquals(450, TruckSupply.stepTowards(500, 250, 50));
        assertEquals(250, TruckSupply.stepTowards(250, 250, 50));
    }
}
