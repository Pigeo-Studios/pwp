package com.pigeostudios.pwp.warfare.vehicles;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Какие пункты меню техники {@code J} стоят на первом кольце, а какие уходят в папки (этап 3.1 UI_PLAN, UI_SPEC UI-30,
 * SQUAD_BUILD_LOGISTICS.md §6.1, кадр A_1850_vehicle_radial). У Squad на кольце грузовика шесть действий снабжения;
 * закрепление, пассажиры, ответы на запросы и админ-пункты — вторым уровнем. Пункты по-прежнему присылает сервер
 * ({@code VehicleActionService}); это правило только раскладывает их.
 *
 * <ul>
 *   <li>первое кольцо: двигатель, сесть, пополнить кит, сменить роль, погрузка и выгрузка, «Загрузить в мейне»
 *       (папка с пропорциями), на «Стрельбище» — «Починить и пополнить» и «Вернуть на площадку»;
 *   <li>папки: «Закрепление» (закрепить, только мой отряд, открыть, открепить, запросить вождение), «Пассажиры»
 *       (пересадить/высадить каждого), «Запросы» (разрешить/отказать), «Админ»;
 *   <li>папка из одного пункта не открывается — пункт встаёт на кольцо сам (SQUAD_UI.md §18 п. 3);
 *   <li>на кольце больше {@link #MAX_TOP} пунктов — погрузка и выгрузка уходят в папку «Логистика».
 * </ul>
 */
public final class VehicleRadialPlan {
    private VehicleRadialPlan() {}

    /** Больше пунктов на первом кольце не ставим (свод: 6–8 секторов, Squad G_0252 — до 10). */
    public static final int MAX_TOP = 10;

    /** Папки второго уровня. */
    public enum Group {
        SPLIT,
        LOGISTICS,
        CLAIM,
        PASSENGERS,
        REQUESTS,
        ADMIN
    }

    /**
     * Пункт кольца: действие сервера ({@code action}) или папка ({@code group} и её действия {@code children}).
     * Действия с целью — {@code "move_seat:<uuid>"}, {@code "eject:<uuid>"}, {@code "approve:<uuid>"}, {@code
     * "deny:<uuid>"}.
     */
    public record Node(String action, Group group, List<String> children) {
        public static Node of(String action) {
            return new Node(action, null, List.of());
        }

        public boolean isGroup() {
            return group != null;
        }
    }

    /** Порядок первого кольца по часовой с 12 часов (как A_1850: руль и пополнение сверху, снабжение по кругу). */
    public static final List<String> MAIN = List.of(
            "engine",
            "enter",
            "rearm",
            "roles",
            "load_build",
            "unload_build",
            "unload_ammo",
            "load_ammo",
            "unload_all",
            "load_split",
            // «Стрельбище» (только режим training): починить и вернуть — на первом кольце, их там всего два
            "range_repair",
            "range_reset");

    public static final Set<String> LOGISTICS =
            Set.of("load_build", "unload_build", "load_ammo", "unload_ammo", "unload_all");
    public static final List<String> CLAIM = List.of("claim", "lock", "unlock", "release", "request_drive");
    public static final List<String> ADMIN = List.of("admin_return", "admin_respawn");

    /**
     * @param actions действия от сервера (порядок не важен)
     * @param engine есть ли пункт двигателя (раздел {@code engine} ответа сервера)
     * @param passengers uuid пассажиров, которых можно пересадить/высадить
     * @param requests uuid просивших вождение (если среди действий есть {@code approve})
     */
    public static List<Node> plan(
            List<String> actions, boolean engine, List<String> passengers, List<String> requests) {
        List<Node> main = new ArrayList<>();
        for (String a : MAIN) {
            if (a.equals("engine")) {
                if (engine) main.add(Node.of(a));
            } else if (a.equals("load_split")) {
                if (actions.contains(a)) main.add(new Node(a, Group.SPLIT, List.of(a)));
            } else if (actions.contains(a)) main.add(Node.of(a));
        }
        List<Node> folders = new ArrayList<>();
        addGroup(folders, Group.CLAIM, pick(actions, CLAIM));
        List<String> ps = new ArrayList<>();
        for (String uuid : passengers) {
            ps.add("move_seat:" + uuid);
            ps.add("eject:" + uuid);
        }
        addGroup(folders, Group.PASSENGERS, ps);
        List<String> rq = new ArrayList<>();
        if (actions.contains("approve"))
            for (String uuid : requests) {
                rq.add("approve:" + uuid);
                rq.add("deny:" + uuid);
            }
        addGroup(folders, Group.REQUESTS, rq);
        addGroup(folders, Group.ADMIN, pick(actions, ADMIN));

        if (main.size() + folders.size() > MAX_TOP) {
            List<String> logi = new ArrayList<>();
            List<Node> rest = new ArrayList<>();
            for (Node n : main) {
                if (!n.isGroup() && LOGISTICS.contains(n.action())) logi.add(n.action());
                else rest.add(n);
            }
            if (logi.size() > 1) {
                main = rest;
                main.add(new Node(null, Group.LOGISTICS, List.copyOf(logi)));
            }
        }
        List<Node> out = new ArrayList<>(main);
        out.addAll(folders);
        return out;
    }

    private static List<String> pick(List<String> actions, List<String> order) {
        List<String> out = new ArrayList<>();
        for (String a : order) if (actions.contains(a)) out.add(a);
        return out;
    }

    /** Папка из одного пункта не открывается: пункт встаёт на кольцо сам; пустая — не нужна. */
    private static void addGroup(List<Node> out, Group g, List<String> children) {
        if (children.isEmpty()) return;
        if (children.size() == 1) out.add(Node.of(children.get(0)));
        else out.add(new Node(null, g, List.copyOf(children)));
    }
}
