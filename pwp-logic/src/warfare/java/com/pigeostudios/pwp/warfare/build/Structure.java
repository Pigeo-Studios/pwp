package com.pigeostudios.pwp.warfare.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Каталог построек лидера отряда (этап 17c, как в Squad): одна таблица вместо магических чисел в радиалках,
 * в клиенте предпросмотра и в серверной обработке. {@link #wireId} — номер в пакете {@code PacketBuildRequest}
 * (не менять: это формат сети). Цена — материалы ФОБа/ящика; {@link #CONFIG_COST} — цена из Forge-конфига
 * (РЭБ). {@link #perFob} — сколько таких рядом с одним ФОБом (0 — без лимита).
 */
public enum Structure {
    WALL_1X1(10, Category.DEFENSE, 5, 0),
    WALL_2X2(11, Category.DEFENSE, 10, 0),
    WALL_3X3(12, Category.DEFENSE, 15, 0),
    EMBRASURE(16, Category.DEFENSE, 20, 0),
    BUNKER(17, Category.DEFENSE, 50, 0),
    WIRE(13, Category.OBSTACLE, 25, 0),
    WALL_WIRE(15, Category.OBSTACLE, 25, 0),
    MORTAR(22, Category.EMPLACEMENT, 300, 2),
    TOW(23, Category.EMPLACEMENT, 200, 2),
    /** Пулемёт M2 и станковый гранатомёт АГС-30; боеприпасы к ним берут у ФОБа. */
    M2(20, Category.EMPLACEMENT, 100, 2),
    AGS(21, Category.EMPLACEMENT, 150, 1),
    REB(24, Category.EMPLACEMENT, Structure.CONFIG_COST, 0),
    REB_MINI(25, Category.EMPLACEMENT, Structure.CONFIG_COST, 0),
    /**
     * Установки Frontline Combat Pack (сущности {@code fcp:empl_*}): АГС-17, «Корнет», ДШК. Цена — из конфига; рядом с
     * одним ФОБом — не больше {@code perFob} каждой. Строить их можно, только если мод FCP стоит на сервере.
     */
    FCP_AGS(26, Category.EMPLACEMENT, Structure.CONFIG_COST, 1),
    FCP_ATGM(27, Category.EMPLACEMENT, Structure.CONFIG_COST, 1),
    FCP_MG(28, Category.EMPLACEMENT, Structure.CONFIG_COST, 2),
    /**
     * Ретранслятор связи дронов (сущность {@code uncomplicatedfpv:drone_relay}): свои дроны держат связь через мачту —
     * дальше и без помех РЭБ у мачты. Каркас — блок стройки РЭБ со свойством {@code relay}. Один на ФОБ.
     */
    DRONE_RELAY(29, Category.EMPLACEMENT, Structure.CONFIG_COST, 1),
    /**
     * Спавн-бункер ФОБа (HAB, как в Squad): без него на ФОБе не появляются ({@link FobSpawn}). Один на ФОБ. Цена 500
     * — как в Squad (~500 стройки) и ровно столько стройки, сколько везёт грузовик в раскладе по умолчанию
     * ({@link TruckSupply#half} от {@link TruckSupply#CAPACITY}): один рейс логистики — один бункер.
     */
    HAB(19, Category.LOGISTICS, 500, 1),
    VEHICLE_STATION(18, Category.LOGISTICS, 100, 1);

    /** Цена берётся из конфига сервера. */
    public static final int CONFIG_COST = -1;

    /** Разделы радиалки стройки — в этом порядке. */
    public enum Category {
        DEFENSE,
        OBSTACLE,
        EMPLACEMENT,
        LOGISTICS;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public final int wireId;
    public final Category category;
    public final int cost;
    public final int perFob;

    Structure(int wireId, Category category, int cost, int perFob) {
        this.wireId = wireId;
        this.category = category;
        this.cost = cost;
        this.perFob = perFob;
    }

    /** Ключ подписи: {@code gui.pwpwarfare.radial.item.<id>}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Structure byWireId(int wireId) {
        for (Structure s : values()) if (s.wireId == wireId) return s;
        return null;
    }

    public static List<Structure> of(Category c) {
        List<Structure> out = new ArrayList<>();
        for (Structure s : values()) if (s.category == c) out.add(s);
        return out;
    }
}
