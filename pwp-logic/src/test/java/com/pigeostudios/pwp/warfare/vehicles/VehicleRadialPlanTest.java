package com.pigeostudios.pwp.warfare.vehicles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pigeostudios.pwp.warfare.vehicles.VehicleRadialPlan.Group;
import com.pigeostudios.pwp.warfare.vehicles.VehicleRadialPlan.Node;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Меню техники J: снабжение на первом кольце (A_1850), прочее — папками; папка из одного пункта не открывается. */
class VehicleRadialPlanTest {
    private static List<String> ids(List<Node> nodes) {
        return nodes.stream()
                .map(n -> n.isGroup() ? n.group().name() : n.action())
                .toList();
    }

    @Test
    void truckAtFobLikeSquad() {
        // грузовик у ФОБа: пять действий снабжения + пополнить кит + сменить роль — на одном кольце (Squad: шесть)
        List<Node> plan = VehicleRadialPlan.plan(
                List.of("unload_all", "unload_build", "unload_ammo", "load_build", "load_ammo", "rearm", "roles"),
                false,
                List.of(),
                List.of());
        assertEquals(
                List.of("rearm", "roles", "load_build", "unload_build", "unload_ammo", "load_ammo", "unload_all"),
                ids(plan));
        assertTrue(plan.stream().noneMatch(Node::isGroup));
    }

    @Test
    void rangeActionsStayOnRing() {
        // «Стрельбище»: починить и вернуть — на первом кольце, а не теряются (план кладёт только известные действия)
        List<Node> plan = VehicleRadialPlan.plan(
                List.of("enter", "range_repair", "range_reset", "claim"), true, List.of(), List.of());
        assertEquals(List.of("engine", "enter", "range_repair", "range_reset", "claim"), ids(plan));
    }

    @Test
    void splitIsFolderEvenAlone() {
        List<Node> plan = VehicleRadialPlan.plan(List.of("load_split", "enter"), false, List.of(), List.of());
        assertEquals(List.of("enter", "SPLIT"), ids(plan));
        assertEquals(List.of("load_split"), plan.get(1).children());
    }

    @Test
    void claimAndAdminGoToFolders() {
        List<Node> plan = VehicleRadialPlan.plan(
                List.of("enter", "claim", "lock", "request_drive", "admin_return", "admin_respawn"),
                true,
                List.of(),
                List.of());
        assertEquals(List.of("engine", "enter", "CLAIM", "ADMIN"), ids(plan));
        assertEquals(List.of("claim", "lock", "request_drive"), plan.get(2).children());
    }

    @Test
    void singleItemFolderIsInlined() {
        // только «Запросить вождение» — сразу на кольце, без папки «Закрепление»
        List<Node> plan = VehicleRadialPlan.plan(List.of("request_drive"), false, List.of(), List.of());
        assertEquals(List.of("request_drive"), ids(plan));
        // один пассажир — папка из двух пунктов (пересадить, высадить)
        List<Node> p = VehicleRadialPlan.plan(List.of(), false, List.of("u1"), List.of());
        assertEquals(List.of("PASSENGERS"), ids(p));
        assertEquals(List.of("move_seat:u1", "eject:u1"), p.get(0).children());
    }

    @Test
    void requestsOnlyWithApproveRight() {
        assertTrue(VehicleRadialPlan.plan(List.of(), false, List.of(), List.of("r1"))
                .isEmpty());
        List<Node> plan = VehicleRadialPlan.plan(List.of("approve"), false, List.of(), List.of("r1", "r2"));
        assertEquals(List.of("REQUESTS"), ids(plan));
        assertEquals(4, plan.get(0).children().size());
    }

    @Test
    void overflowFoldsLogistics() {
        List<Node> plan = VehicleRadialPlan.plan(
                List.of(
                        "enter",
                        "rearm",
                        "roles",
                        "unload_all",
                        "unload_build",
                        "unload_ammo",
                        "load_build",
                        "load_ammo",
                        "load_split",
                        "claim",
                        "lock",
                        "admin_return",
                        "admin_respawn",
                        "approve"),
                true,
                List.of("p1"),
                List.of("r1"));
        assertTrue(plan.size() <= VehicleRadialPlan.MAX_TOP, "на кольце " + plan.size());
        Node logi = plan.stream()
                .filter(n -> n.group() == Group.LOGISTICS)
                .findFirst()
                .orElseThrow();
        assertEquals(5, logi.children().size());
        assertFalse(ids(plan).contains("unload_all"));
    }
}
