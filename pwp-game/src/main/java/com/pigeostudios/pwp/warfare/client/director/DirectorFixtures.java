package com.pigeostudios.pwp.warfare.client.director;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Пример съёмки для галереи UI ({@code warfare.director.*}): 10 ботов, две машины, снятая сцена. */
@OnlyIn(Dist.CLIENT)
final class DirectorFixtures {
    private DirectorFixtures() {}

    static final String STATE = "{\"bots\":["
            + "{\"n\":\"Bot_01\",\"t\":\"BLUE\",\"sq\":1,\"kit\":\"Squad Leader\",\"d\":4},"
            + "{\"n\":\"Bot_02\",\"t\":\"BLUE\",\"sq\":1,\"kit\":\"Rifleman\",\"veh\":\"entity.superbwarfare.bmp_2\",\"seat\":0,\"d\":12},"
            + "{\"n\":\"Bot_03\",\"t\":\"BLUE\",\"sq\":1,\"kit\":\"Crewman\",\"veh\":\"entity.superbwarfare.bmp_2\",\"seat\":1,\"d\":12},"
            + "{\"n\":\"Bot_04\",\"t\":\"BLUE\",\"sq\":1,\"kit\":\"Medic\",\"veh\":\"entity.superbwarfare.bmp_2\",\"seat\":2,\"d\":12},"
            + "{\"n\":\"Bot_05\",\"t\":\"BLUE\",\"sq\":2,\"kit\":\"LAT\",\"d\":20},"
            + "{\"n\":\"Bot_06\",\"t\":\"RED\",\"sq\":1,\"kit\":\"Rifleman\",\"d\":64},"
            + "{\"n\":\"Bot_07\",\"t\":\"RED\",\"sq\":1,\"kit\":\"Machine Gunner\",\"d\":66},"
            + "{\"n\":\"Bot_08\",\"t\":\"RED\",\"sq\":1,\"kit\":\"Grenadier\",\"dead\":true,\"d\":70},"
            + "{\"n\":\"Bot_09\",\"t\":\"RED\",\"sq\":2,\"kit\":\"Crewman\",\"veh\":\"entity.superbwarfare.lav_25\",\"seat\":0,\"d\":90},"
            + "{\"n\":\"Bot_10\",\"t\":\"RED\",\"sq\":2,\"kit\":\"Crewman\",\"veh\":\"entity.superbwarfare.lav_25\",\"seat\":1,\"d\":90}],"
            + "\"kits\":{\"BLUE\":[\"Crewman\",\"LAT\",\"Machine Gunner\",\"Medic\",\"Rifleman\",\"Squad Leader\"],"
            + "\"RED\":[\"Crewman\",\"Grenadier\",\"Machine Gunner\",\"Rifleman\",\"Squad Leader\"]},"
            + "\"loadouts\":[\"Штурмовик с РПГ\",\"Снайпер\"],\"scenes\":[\"Колонна у моста\",\"Штурм фермы\"],"
            + "\"scene\":\"Колонна у моста\",\"taken\":true,\"actors\":10,\"vehicles\":2,\"rolling\":%s,\"rollSec\":12,"
            + "\"route\":5,\"column\":2,\"speed\":30,\"gap\":16,\"gunner\":\"point\",\"goal\":true,\"fire\":\"enemy\","
            + "\"strike\":true,\"strikeDelay\":6,\"time\":\"sunset\",\"weather\":\"clear\",\"immortal\":true,"
            + "\"armor\":false,\"shooting\":true,\"invertSteer\":false,"
            + "\"pointed\":\"entity.superbwarfare.bmp_2\",\"seats\":8,\"taken_seats\":3}";

    static String state(boolean rolling) {
        return String.format(STATE, rolling);
    }
}
