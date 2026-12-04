package com.pigeostudios.pwp.warfare.vehicles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Радиальное меню техники (этап 17a, как в Squad): какие действия доступны игроку над машиной своей команды.
 * Решает сервер — и для показа пунктов, и при выполнении (клиент только просит).
 *
 * <ul>
 *   <li>{@link Action#CLAIM} — лидер отряда закрепляет свободную машину за своим отрядом;
 *   <li>{@link Action#RELEASE} — лидер отряда-владельца снимает закрепление (и замок);
 *   <li>{@link Action#LOCK}/{@link Action#UNLOCK} — «только мой отряд»: чужие не садятся даже пассажирами;
 *   <li>{@link Action#REQUEST_DRIVE} — не-лидер просит разрешения водить новую машину специалиста;
 *   <li>{@link Action#APPROVE}/{@link Action#DENY} — лидер отвечает на запросы своего отряда;
 *   <li>{@link Action#REARM} — пополнить кит из запаса машины (у кого он есть — логистика), как в Squad;
 *   <li>{@link Action#ROLES} — сменить роль у машины (бронетехника — любая, прочая — экипаж; экран на клиенте).
 * </ul>
 */
public final class VehicleActions {
    public enum Action {
        CLAIM,
        RELEASE,
        /** Водитель: запустить двигатель FCP — удержание пункта (раздел {@link EngineMenu}, не {@link #available}). */
        ENGINE,
        /** Водитель: заглушить работающий мотор FCP. */
        ENGINE_STOP,
        /** Водитель отпустил пункт до конца запуска — отмена. */
        ENGINE_CANCEL,
        /** Сесть в машину пунктом меню (правила посадки — обычные), {@link PassengerRules#canEnter}. */
        ENTER,
        /** Лидер: высадить пассажира (цель — uuid), {@link PassengerRules#canManage}. */
        EJECT,
        /** Лидер: пересадить пассажира на свободное место. */
        MOVE_SEAT,
        LOCK,
        UNLOCK,
        REQUEST_DRIVE,
        APPROVE,
        DENY,
        REARM,
        ROLES,
        UNLOAD_BUILD,
        UNLOAD_AMMO,
        LOAD_BUILD,
        LOAD_AMMO,
        UNLOAD_ALL,
        LOAD_SPLIT,
        /** Админ: убрать машину в пул (площадка ставит новую по таймеру респавна), без тикетов. */
        ADMIN_RETURN,
        /** Админ: убрать машину и сразу выставить новую на её площадке. */
        ADMIN_RESPAWN,
        /** «Стрельбище»: починить и пополнить БК по раскладке площадки — сразу, бесплатно. */
        RANGE_REPAIR,
        /** «Стрельбище»: вернуть машину на площадку — убрать без последствий, площадка сразу ставит новую. */
        RANGE_RESET;

        public String id() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Action parse(String s) {
            if (s == null) return null;
            try {
                return valueOf(s.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }

    /**
     * Состояние для решения.
     *
     * @param ownTeam машина команды игрока
     * @param squadLeader игрок — лидер отряда
     * @param playerSquad id отряда игрока, 0 — без отряда
     * @param claimSquad id отряда-владельца, 0 — не закреплена
     * @param claimAlive отряд-владелец ещё существует
     * @param locked «только мой отряд» включено
     * @param needsPermission машина специалиста ещё не выезжала — водить можно только с разрешения лидера
     * @param pendingRequests есть запросы на вождение от отряда этого лидера
     * @param commander игрок — командир своей команды (открепляет любую машину команды, как в Squad)
     * @param squadClaims сколько машин уже закреплено за отрядом игрока
     * @param engineOff игрок — водитель, у машины двигатель FCP и он заглушен (мотор — раздел {@link EngineMenu})
     */
    public record State(
            boolean ownTeam,
            boolean squadLeader,
            int playerSquad,
            int claimSquad,
            boolean claimAlive,
            boolean locked,
            boolean needsPermission,
            boolean pendingRequests,
            boolean commander,
            int squadClaims,
            boolean engineOff) {
        /** Без командира, счёта закреплений и мотора (старые вызовы и тесты). */
        public State(
                boolean ownTeam,
                boolean squadLeader,
                int playerSquad,
                int claimSquad,
                boolean claimAlive,
                boolean locked,
                boolean needsPermission,
                boolean pendingRequests) {
            this(
                    ownTeam,
                    squadLeader,
                    playerSquad,
                    claimSquad,
                    claimAlive,
                    locked,
                    needsPermission,
                    pendingRequests,
                    false,
                    0,
                    false);
        }

        boolean claimed() {
            return claimSquad != 0 && claimAlive;
        }

        boolean mine() {
            return claimed() && playerSquad == claimSquad;
        }
    }

    private VehicleActions() {}

    /** Доступные действия в порядке пунктов радиалки (сверху по часовой). */
    public static List<Action> available(State s) {
        List<Action> out = new ArrayList<>();
        if (!s.ownTeam()) return out;
        if (s.playerSquad() == 0 && !s.commander()) return out;
        if (s.squadLeader() && s.playerSquad() != 0) {
            if (!s.claimed() && VehicleClaim.canClaimMore(s.squadClaims())) out.add(Action.CLAIM);
            if (s.mine()) {
                out.add(s.locked() ? Action.UNLOCK : Action.LOCK);
                out.add(Action.RELEASE);
            }
            if (s.pendingRequests()) {
                out.add(Action.APPROVE);
                out.add(Action.DENY);
            }
        } else if (s.playerSquad() != 0 && s.needsPermission() && (!s.claimed() || s.mine())) {
            out.add(Action.REQUEST_DRIVE);
        }
        // командир снимает чужое закрепление (машина простаивает у отряда, нужна другому)
        if (s.commander() && s.claimed() && !(s.squadLeader() && s.mine())) out.add(Action.RELEASE);
        return out;
    }

    /**
     * Снабжение у своей машины — любому бойцу команды, отряд не нужен: смена роли — всегда, пополнение — если у машины
     * есть запас боеприпасов.
     */
    public static List<Action> supply(boolean ownTeam, boolean hasPool) {
        List<Action> out = new ArrayList<>();
        if (!ownTeam) return out;
        if (hasPool) out.add(Action.REARM);
        out.add(Action.ROLES);
        return out;
    }

    /**
     * Логистика (как в Squad), любому бойцу команды: у своего достроенного ФОБа — выгрузить стройку / патроны / всё и
     * забрать с ФОБа; на мейне — загрузить расклад на выбор ({@link Action#LOAD_SPLIT}: всё стройкой … всё патронами).
     */
    public static List<Action> logistics(boolean ownTeam, boolean truck, boolean nearFob, boolean inMain) {
        return logistics(ownTeam, truck, nearFob, nearFob, inMain);
    }

    /**
     * То же с недостроенным ФОБом: как в Squad, логистику выгружают у радио сразу ({@code nearFob} — свой ФОБ рядом,
     * хоть недостроенный), а забрать запас можно только с достроенного ({@code fobBuilt}). Финальная проверка 30.11:
     * у недостроенного ФОБа меню J было пустым, и игрок не понимал, что делать.
     */
    public static List<Action> logistics(
            boolean ownTeam, boolean truck, boolean nearFob, boolean fobBuilt, boolean inMain) {
        List<Action> out = new ArrayList<>();
        if (!ownTeam || !truck) return out;
        if (inMain) {
            out.add(Action.LOAD_SPLIT);
            return out;
        }
        if (nearFob) {
            out.add(Action.UNLOAD_BUILD);
            out.add(Action.UNLOAD_AMMO);
            out.add(Action.UNLOAD_ALL);
            if (fobBuilt) {
                out.add(Action.LOAD_BUILD);
                out.add(Action.LOAD_AMMO);
            }
        }
        return out;
    }

    /**
     * Админ-пункты (уровень ADMIN+ проверяет сервер): убрать в пул — любую машину PWP; пересоздать сразу — только
     * машину с площадкой (иначе её некому выставить заново).
     */
    public static List<Action> admin(boolean staff, boolean hasPad) {
        List<Action> out = new ArrayList<>();
        if (!staff) return out;
        out.add(Action.ADMIN_RETURN);
        if (hasPad) out.add(Action.ADMIN_RESPAWN);
        return out;
    }

    /**
     * «Стрельбище» (docs/VEHICLE_GUIDE.md): любому бойцу у своей машины — починить и пополнить; вернуть на площадку —
     * только машину с площадкой (иначе новую некому поставить). В остальных режимах — ничего.
     */
    public static List<Action> training(boolean trainingMode, boolean ownTeam, boolean hasPad) {
        List<Action> out = new ArrayList<>();
        if (!trainingMode || !ownTeam) return out;
        out.add(Action.RANGE_REPAIR);
        if (hasPad) out.add(Action.RANGE_RESET);
        return out;
    }

    public static boolean allowed(State s, Action a) {
        return a != null && available(s).contains(a);
    }
}
