package com.pwp.api.match.layer;

import java.util.ArrayList;
import java.util.List;

/**
 * Ночной режим отложен (06.12, владелец): ночных слоёв нет в ротации, голосовании и админке слоёв (лобби отсеивает их
 * при загрузке карт), медленное время не уходит за закат, фонарей на стволах нет; на клиенте выключены своя тьма
 * ({@code NightDarkness}) и усиление луча Open Lights (удалено 07.12 вместе с модом, искать в git). Погода (гроза, дождь, туман, снег),
 * рассвет и закат остаются. Слои ночи в {@code map_config} лежат как были — вернуть ночь: {@link #SHELVED} = false.
 */
public final class NightShelf {
    public static final boolean SHELVED = true;

    private NightShelf() {}

    /** Слой отложен: ночь. */
    public static boolean shelved(Layer l, boolean shelved) {
        return shelved && l != null && l.time() == LayerTime.NIGHT;
    }

    public static boolean shelved(Layer l) {
        return shelved(l, SHELVED);
    }

    /** Слои без отложенных. */
    public static List<Layer> playable(List<Layer> in, boolean shelved) {
        List<Layer> out = new ArrayList<>(in.size());
        for (Layer l : in) if (!shelved(l, shelved)) out.add(l);
        return out;
    }

    public static List<Layer> playable(List<Layer> in) {
        return playable(in, SHELVED);
    }

    /**
     * Время слоя ({@link LayerSky#dayTime}); с полкой медленный цикл, дойдя до заката, на нём и стоит — до ночи не
     * доходит (рассвет утром идёт в день как раньше).
     */
    public static long dayTime(LayerTime time, boolean cycle, long elapsedTicks, boolean shelved) {
        long t = LayerSky.dayTime(time, cycle, elapsedTicks);
        if (!shelved || !cycle) return t;
        long inDay = Math.floorMod(t, (long) LayerSky.DAY_TICKS);
        if (inDay > LayerTime.DUSK.ticks && inDay < LayerTime.DAWN.ticks) return t - inDay + LayerTime.DUSK.ticks;
        return t;
    }

    public static long dayTime(LayerTime time, boolean cycle, long elapsedTicks) {
        return dayTime(time, cycle, elapsedTicks, SHELVED);
    }

    /** Фонари на стволах ({@link Layer#flashlights}) — только пока ночь не отложена. */
    public static boolean flashlights(Layer l, boolean shelved) {
        return !shelved && l != null && l.flashlights();
    }

    public static boolean flashlights(Layer l) {
        return flashlights(l, SHELVED);
    }
}
