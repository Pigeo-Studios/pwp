package com.pwp.api.match.layer;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Фонарь на ствол на ночном слое ({@link Layer#flashlights}): насадка TaCZ в слоте LASER, луч — мод Open Lights
 * (клавиша фонаря). Какую насадку ставить — первая из {@link #CANDIDATES}, которую ствол принимает по правилам самого
 * TaCZ (сервер спрашивает ганпак: новый ствол покрывается без наших списков). Лазер насадки — ИК: виден только в
 * опущенном ПНВ ({@code TaczIrLaserMixin}).
 */
public final class NightLights {
    /**
     * По порядку: PEQ-15 (почти нейтральные статы, винтовки и ПП), Nightstick (единственный у пистолетов и MP5),
     * LoPro (запасной для стволов, где первых двух нет).
     */
    public static final List<String> CANDIDATES =
            List.of("tacz:laser_peq15", "tacz:laser_nightstick", "tacz:laser_lopro");

    private NightLights() {}

    /**
     * Насадка для ствола.
     *
     * @param laserTaken слот LASER уже занят (насадка кита) — не трогаем
     * @param allowed принимает ли ствол насадку с этим id (правило TaCZ)
     * @return id насадки или пусто — ставить нечего
     */
    public static Optional<String> pick(boolean laserTaken, Predicate<String> allowed) {
        if (laserTaken) return Optional.empty();
        for (String id : CANDIDATES) if (allowed.test(id)) return Optional.of(id);
        return Optional.empty();
    }
}
