package com.pigeostudios.pwp.warfare.match;

import com.pigeostudios.pwp.warfare.hud.WorldMarks;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Тактическая радиалка — «коммо-роза» как в Squad (этап 17d): одна клавиша, пункты по роли и ситуации.
 * Клиент строит меню по этому правилу; сервер всё равно проверяет каждое действие сам.
 *
 * <ul>
 *   <li>боец отряда: {@link Item#REQUESTS} — медик, патроны, транспорт (сообщение отряду);
 *   <li>лидер отряда или фаертима: {@link Item#SPOT} — «враг здесь» (метка команде; метки ставят только лидеры,
 *       {@code WorldMarks.canPlace}), {@link Item#ORDERS} — приказы отряду (двигаться/атаковать/оборонять/строить);
 *   <li>лидер отряда: {@link Item#BUILD} — ралли, ФОБ и стройка по разделам (радиалка рации);
 *   <li>рядом своя техника: {@link Item#VEHICLE} — действия с техникой;
 *   <li>командир: {@link Item#COMMANDER} — разведка, сброс, авиаудар.
 * </ul>
 */
public final class TacticalRose {
    public enum Item {
        SPOT,
        REQUESTS,
        ORDERS,
        BUILD,
        VEHICLE,
        COMMANDER;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** Запросы отряду. */
    public enum Request {
        MEDIC,
        AMMO,
        RIDE;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Request parse(String s) {
            if (s == null) return null;
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /** Кулдаун на метку врага и на каждый запрос, тиков (против спама). */
    public static final int SPOT_COOLDOWN_TICKS = 20 * 8;

    public static final int REQUEST_COOLDOWN_TICKS = 20 * 20;
    /** Дальность метки врага, блоков (как дальность пинга лидера). */
    public static final int SPOT_RANGE = 300;

    public record Context(
            boolean inTeam,
            boolean inSquad,
            boolean squadLeader,
            boolean fireteamLeader,
            boolean commander,
            boolean vehicleNearby) {}

    private TacticalRose() {}

    /**
     * Пункт первого кольца «как Squad» (этап 3.2 UI_PLAN, SQUAD_UI.md §24, кадр G_0252_sl_radial_root): у лидера всё
     * на одном кольце — ралли, ФОБ, приказы и «враг здесь» без второго уровня; папки — только стройка, запросы,
     * техника и командир.
     */
    public enum Slot {
        RALLY(false),
        SPOT(false),
        ORDER_BUILD(false),
        ORDER_MOVE(false),
        ORDER_DEFEND(false),
        ORDER_ATTACK(false),
        ORDER_CLEAR(false),
        REQUESTS(true),
        VEHICLE(true),
        COMMANDER(true),
        BUILD(true),
        FOB(false);

        private final boolean folder;

        Slot(boolean folder) {
            this.folder = folder;
        }

        /** Пункт открывает подуровень (вид «папка»). */
        public boolean folder() {
            return folder;
        }

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Первое кольцо по часовой с 12 часов (порядок Squad G_0252: ралли сразу справа от верха, «враг» — правее, приказы —
     * по низу, запрос поддержки — слева снизу, папка построек и радио — слева сверху).
     *
     * <ul>
     *   <li>лидер отряда: ралли, враг, четыре приказа, «снять приказ», запросы, [техника], [командир], стройка, ФОБ;
     *   <li>лидер звена: враг, приказы, «снять приказ», запросы, [техника];
     *   <li>боец: запросы, [техника]; если остались одни запросы — меню сразу открывает их ({@link #directRequests}).
     * </ul>
     */
    public static List<Slot> ring(Context c) {
        List<Slot> out = new ArrayList<>();
        if (!c.inTeam()) return out;
        boolean leader = WorldMarks.canPlace(c.squadLeader(), c.fireteamLeader());
        if (c.squadLeader()) out.add(Slot.RALLY);
        if (leader) {
            out.add(Slot.SPOT);
            out.add(Slot.ORDER_BUILD);
            out.add(Slot.ORDER_MOVE);
            out.add(Slot.ORDER_DEFEND);
            out.add(Slot.ORDER_ATTACK);
            out.add(Slot.ORDER_CLEAR);
        }
        if (c.inSquad()) out.add(Slot.REQUESTS);
        if (c.vehicleNearby()) out.add(Slot.VEHICLE);
        if (c.commander()) out.add(Slot.COMMANDER);
        if (c.squadLeader()) {
            out.add(Slot.BUILD);
            out.add(Slot.FOB);
        }
        return out;
    }

    /** Рядовому кольцо из одних «Запросов» не показывать: сразу медик, патроны, транспорт (UI_SPEC UI-27). */
    public static boolean directRequests(Context c) {
        return ring(c).equals(List.of(Slot.REQUESTS));
    }

    public static List<Item> items(Context c) {
        List<Item> out = new ArrayList<>();
        if (!c.inTeam()) return out;
        boolean leader = WorldMarks.canPlace(c.squadLeader(), c.fireteamLeader());
        if (leader) out.add(Item.SPOT);
        if (c.inSquad()) out.add(Item.REQUESTS);
        if (leader) out.add(Item.ORDERS);
        if (c.squadLeader()) out.add(Item.BUILD);
        if (c.vehicleNearby()) out.add(Item.VEHICLE);
        if (c.commander()) out.add(Item.COMMANDER);
        return out;
    }
}
