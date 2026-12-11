package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.PathCache;
import com.pigeostudios.pwp.warfare.map.MapMarks;
import com.pigeostudios.pwp.warfare.match.SupportRequests;
import com.pigeostudios.pwp.warfare.network.PacketPlaceMapMarker;
import com.pigeostudios.pwp.warfare.network.PacketPlaceMarker;
import com.pigeostudios.pwp.warfare.network.PacketPlacePath;
import com.pigeostudios.pwp.warfare.network.PacketRemoveMarker;
import com.pigeostudios.pwp.warfare.network.PacketRemovePath;
import com.pigeostudios.pwp.warfare.network.PacketSquadMarker;
import com.pigeostudios.pwp.warfare.world.MapMarker;
import com.pigeostudios.pwp.warfare.world.PathPoint;
import com.pwp.api.util.Parse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Ввод меток и путей на карте — один для карты M ({@link SquadMapScreen}) и карты деплоя ({@link DeployScreen}):
 * ПКМ → меню меток ({@link SquadContextMenu}), ПКМ по метке или пути → корзина, рисование пути (ЛКМ или Enter —
 * поставить, Esc — отмена). Правила (цвет, право, срок) — {@link MapMarks}, решает сервер ({@code MarkerManager}).
 */
public final class MapMarkInput {
    private final SquadMapRenderer map;
    private final SquadContextMenu menu;
    private final Consumer<Object> send;

    /** Рисуемый путь (первая точка; конец — {@code map.previewEnd} под мышью) или null. */
    private List<PathPoint> drawing;

    private String drawingType;
    private int drawingSquad = -1;

    /**
     * @param send отправка пакета на сервер (в превью экрана — ничего)
     */
    public MapMarkInput(SquadMapRenderer map, SquadContextMenu menu, Consumer<Object> send) {
        this.map = map;
        this.menu = menu;
        this.send = send;
    }

    /** Командир своей команды (лидер отряда-штаба) — как на сервере ({@code MarkerManager.isCommander}). */
    public static boolean isCommander(LocalPlayer p) {
        if (p == null) return false;
        String name = p.getScoreboardName();
        String team = p.getTeam() != null ? p.getTeam().getName().toUpperCase(Locale.ROOT) : "";
        int cmdId = team.contains("BLUE") ? ClientData.blueCMDId : ClientData.redCMDId;
        if (cmdId == -1) return false;
        for (var sq : ClientData.clientSquads) if (sq.id == cmdId && name.equals(sq.leader)) return true;
        return false;
    }

    // ───── ПКМ ─────

    /**
     * ПКМ по карте в точке мира (wx, wz): по своей метке/пути — меню с корзиной; рядовому — причина отказа; лидеру и
     * командиру — меню меток.
     */
    public boolean rightClick(double mx, double my, int wx, int wz) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return false;
        boolean cmd = isCommander(p);
        Runnable delete = deleteAt(mx, my, p);
        if (delete != null) {
            menu.open((int) mx, (int) my, cmd, callback(wx, wz, cmd), delete);
            return true;
        }
        if (!SquadUIHelper.isSquadLeaderOrFTL(p)) {
            // рядовому — причина, а не тишина (правило проекта «отказ — всегда с причиной»; ставят SL/FTL)
            com.pwp.coreclient.ui.UIToast.show(
                    "pwp_ui_map.deny.marks_leader_only",
                    Component.translatable("pwp_ui_map.deny.marks_leader_only"),
                    com.pwp.coreclient.ui.UIToast.Kind.ERROR,
                    com.pwp.coreclient.ui.UIToast.DEFAULT_MS);
            return true;
        }
        menu.open((int) mx, (int) my, cmd, callback(wx, wz, cmd));
        return true;
    }

    /** Удаление под курсором: метка — точнее, поэтому первой; путь — как метка (автор или командир, решает сервер). */
    private Runnable deleteAt(double mx, double my, LocalPlayer p) {
        double cx = map.getCenterX(p), cz = map.getCenterZ(p);
        MapMarker hit = map.hitMarker((int) mx, (int) my, cx, cz);
        if (hit != null) return () -> send.accept(new PacketRemoveMarker(hit.id));
        UUID path = map.hitPath(mx, my, cx, cz);
        if (path != null) return () -> send.accept(new PacketRemovePath(path));
        return null;
    }

    /** Выбор в меню меток: приказ, запрос арты, путь или метка карты. */
    private BiConsumer<String, String> callback(int wx, int wz, boolean commander) {
        return (cat, icon) -> {
            if ("team".equals(cat) && icon.startsWith("order_")) {
                // приказ отряда/звена — одна система с Y → «Приказы» (метка в мире у отряда)
                send.accept(new PacketSquadMarker(wx, wz, orderType(icon)));
            } else if ("team".equals(cat) && SupportRequests.ofMenu(icon) != null) {
                // запрос поддержки лидером (арта, UAV, сброс, CAS) — командир получает окно «подтвердить / отклонить»
                send.accept(new PacketPlaceMapMarker(wx, wz, SupportRequests.ofMenu(icon).markerType));
            } else if (MapMarks.PATH_TO_SQUAD.equals(cat)) {
                int squadId = Parse.intOr(icon, Integer.MIN_VALUE);
                if (squadId != Integer.MIN_VALUE) startPath(wx, wz, MapMarks.PATH_TO_SQUAD, squadId);
            } else if ("arrow".equals(icon) || "player_self".equals(icon)) {
                // путь — того же цвета, что метка этой вкладки (MapMarks.side)
                startPath(wx, wz, MapMarks.side(cat, commander).wire, -1);
            } else {
                send.accept(
                        new PacketPlaceMarker(MapMarks.side(cat, commander).wire, cat, icon, new BlockPos(wx, 64, wz)));
            }
        };
    }

    private static int orderType(String icon) {
        return switch (icon) {
            case "order_attack" -> 1;
            case "order_defend" -> 2;
            case "order_build" -> 3;
            default -> 0;
        };
    }

    // ───── Путь ─────

    public boolean drawing() {
        return drawing != null;
    }

    private void startPath(int wx, int wz, String type, int squad) {
        PathPoint start = new PathPoint(wx, wz);
        drawing = new ArrayList<>(List.of(start));
        drawingType = type;
        drawingSquad = squad;
        map.previewStart = start;
        map.previewEnd = null;
        map.drawingType = type;
    }

    /** Мышь над картой в точке мира: конец рисуемого пути. */
    public void hover(int wx, int wz) {
        if (drawing != null) map.previewEnd = new PathPoint(wx, wz);
    }

    /** ЛКМ во время рисования — поставить путь с концом в точке клика. */
    public void click(int wx, int wz) {
        if (drawing != null) finish(new PathPoint(wx, wz));
    }

    /** Enter — поставить путь с концом под мышью. */
    public void confirm() {
        if (drawing != null) finish(map.previewEnd);
    }

    /** Esc — отменить рисование; false — нечего отменять. */
    public boolean cancel() {
        if (drawing == null) return false;
        reset();
        return true;
    }

    private void finish(PathPoint end) {
        if (end == null) {
            reset();
            return;
        }
        PathPoint start = drawing.get(drawing.size() - 1);
        double len = Math.hypot(end.x - start.x, end.z - start.z);
        LocalPlayer p = Minecraft.getInstance().player;
        if (!MapMarks.pathLengthOk(len)) {
            if (p != null)
                p.displayClientMessage(
                        Component.translatable(
                                "gui.pwpwarfare.deploy.map.path_length",
                                (int) len,
                                (int) MapMarks.PATH_MIN_LENGTH,
                                (int) MapMarks.PATH_MAX_LENGTH),
                        true);
            reset();
            return;
        }
        List<PathPoint> points = new ArrayList<>(drawing);
        points.add(end);
        UUID id = UUID.randomUUID();
        String team = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
        // сразу на карте (сервер пришлёт тот же id — заменит; откажет — путь снимется его ответом или угаснет)
        long now = Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.getGameTime()
                : 0L;
        PathCache.serverPaths.put(id, new PathCache.ServerPath(drawingType, drawingSquad, List.copyOf(points), now));
        map.animatePath(id);
        send.accept(new PacketPlacePath(id, team, drawingType, drawingSquad, points));
        reset();
    }

    private void reset() {
        drawing = null;
        drawingType = null;
        drawingSquad = -1;
        map.previewStart = null;
        map.previewEnd = null;
        map.drawingType = null;
    }
}
