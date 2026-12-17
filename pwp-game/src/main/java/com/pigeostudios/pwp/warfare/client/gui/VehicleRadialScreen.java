package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen.Hold;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.VehicleActionService;
import com.pigeostudios.pwp.warfare.vehicles.VehicleRadialPlan;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.common.MinecraftForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Радиальное меню техники (этап 17a, как в Squad): клавиша «Действия с техникой» (по умолчанию J) в машине или
 * глядя на неё. Пункты присылает сервер ({@link VehicleActionService#DATA_TYPE}): закрепить за отрядом, «только мой
 * отряд», открепить, запросить вождение, разрешить/отказать просившим. Клик шлёт только id машины и действие.
 */
@OnlyIn(Dist.CLIENT)
public class VehicleRadialScreen extends WarfareRadialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(VehicleRadialScreen.class);
    private static final int MAX_REQUESTS = 3;

    private final int entityId;
    private JsonObject state;
    private int ticks;
    /** Удержание «Запустить двигатель»: одно на экран (entries() пересобирается каждый кадр). */
    private final EngineHold engineHold = new EngineHold();
    /** Тик, когда мотор завёлся (закрыть меню чуть позже, чтобы было видно 100%); -1 — нет. */
    private int doneAt = -1;

    public VehicleRadialScreen(int entityId) {
        super(Component.translatable("gui.pwpwarfare.vehicle_menu.title"));
        this.entityId = entityId;
    }

    /** Клавиша и ответы сервера — один раз при старте клиента. */
    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(VehicleRadialScreen::onKey);
        ClientDataResponses.listen((type, json) -> {
            if (!VehicleActionService.DATA_TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> {
                    if (Minecraft.getInstance().screen instanceof VehicleRadialScreen s
                            && o.has("entityId")
                            && o.get("entityId").getAsInt() == s.entityId) {
                        s.state = o;
                    }
                });
            } catch (RuntimeException e) {
                LOG.warn("Меню техники: битый ответ", e);
            }
        });
    }

    /**
     * Похоже на технику (для лобби, где та же клавиша — меню лобби): машины SBW и прочие неживые сущности, кроме
     * рамок, табличек-дисплеев и предметов. Точная метка машины танкодрома ({@code LOBBY_VEHICLE}) — только на сервере.
     */
    private static boolean vehicleLike(Entity e) {
        if (e instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity) return true;
        return !(e instanceof net.minecraft.world.entity.LivingEntity)
                && !(e instanceof net.minecraft.world.entity.decoration.HangingEntity)
                && !(e instanceof net.minecraft.world.entity.Display)
                && !(e instanceof net.minecraft.world.entity.item.ItemEntity);
    }

    private static void onKey(InputEvent.Key e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != 1 || mc.screen != null || mc.player == null) return;
        if (!ModKeyBindings.VEHICLE_MENU_KEY.matches(e.getKey(), e.getScanCode())) return;
        if (com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen.justClosedByKey()) return;
        // В лобби та же клавиша — меню лобби (LobbyHud.LOBBY_KEY): оно открывается в конце тика, только если экрана
        // нет, то есть меню техники не открылось. Контексты не пересекаются: техника — в машине или глядя на неё
        // (танкодром), иначе меню лобби; в лобби игрок, стойка-сиденье (SitService), рамка, моб — не техника, их
        // клавиша отдаётся меню лобби.
        boolean lobby = com.pwp.coreclient.lobby.LobbyHud.isOnLobby();
        Entity target = mc.player.getVehicle();
        if (target != null && lobby && !vehicleLike(target)) target = null;
        if (target == null && mc.hitResult instanceof EntityHitResult hit && (!lobby || vehicleLike(hit.getEntity())))
            target = hit.getEntity();
        if (target == null) {
            // пешком без техники перед собой — не молчать: что сделать (в лобби — меню лобби)
            if (!lobby) {
                mc.player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable(
                                        "gui.pwpwarfare.vehicle_menu.no_vehicle",
                                        com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY))
                                .withStyle(net.minecraft.ChatFormatting.YELLOW),
                        true);
            }
            return;
        }
        // держи → наведи → отпусти (Squad); короткое нажатие — меню для кликов
        mc.setScreen(
                new VehicleRadialScreen(target.getRootVehicle().getId()).openedBy(ModKeyBindings.VEHICLE_MENU_KEY));
    }

    @Override
    protected void init() {
        super.init();
        requestState();
    }

    /** Галерея: состояние машины из фикстуры (вместе с {@link #asPreview()} — без запросов к серверу). */
    public VehicleRadialScreen withState(JsonObject fixture) {
        this.state = fixture;
        return this;
    }

    private void requestState() {
        if (isPreview()) return; // превью не шлёт пакетов
        JsonObject q = new JsonObject();
        q.addProperty("entityId", entityId);
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                new DataRequest(VehicleActionService.DATA_TYPE, q.toString()));
    }

    /** Пока идёт запуск мотора — состояние с сервера чаще (STARTING → RUNNING), иначе раз в секунду. */
    @Override
    public void tick() {
        super.tick();
        ticks++;
        boolean starting = engineHold.pressed || "starting".equals(engineItem());
        if (ticks % (starting ? 4 : 20) == 0) requestState();
        if (engineHold.pressed && "stop".equals(engineItem()) && doneAt < 0) doneAt = ticks;
        if (doneAt >= 0 && ticks - doneAt >= 8) onClose();
    }

    private JsonObject engine() {
        return state != null && state.has("engine") ? state.getAsJsonObject("engine") : null;
    }

    private String engineItem() {
        JsonObject e = engine();
        return e == null ? "" : e.get("item").getAsString();
    }

    /**
     * Запуск мотора удержанием ЛКМ: сервер держит запуск FCP, пока игрок держит пункт; прогресс — с сервера (по
     * тикам удержания, 100% — когда FCP сказал «работает»), между ответами — плавно по своему таймеру, но не выше.
     */
    private final class EngineHold implements Hold {
        boolean pressed;
        long startedMs;

        @Override
        public void start() {
            pressed = true;
            startedMs = System.currentTimeMillis();
            PacketHandler.INSTANCE.sendToServer(new VehicleActionService.Act(entityId, "engine", ""));
            requestState();
        }

        @Override
        public void cancel() {
            if (!pressed) return;
            pressed = false;
            if (!"stop".equals(engineItem()))
                PacketHandler.INSTANCE.sendToServer(new VehicleActionService.Act(entityId, "engine_cancel", ""));
        }

        @Override
        public float progress() {
            JsonObject e = engine();
            if (e == null) return 0F;
            if ("stop".equals(engineItem())) return 1F;
            float server = e.get("progress").getAsFloat();
            if (!pressed) return server;
            int t = Math.max(1, e.get("ticks").getAsInt());
            float local = (System.currentTimeMillis() - startedMs) / (t * 50F);
            return Math.max(server, Math.min(0.95F, local));
        }

        @Override
        public boolean done() {
            return "stop".equals(engineItem()) && pressed;
        }
    }

    /** Раздел «Двигатель» — первым пунктом (как в Squad, у водителя всегда). */
    private void engineEntry(List<Entry> out) {
        JsonObject e = engine();
        if (e == null) return;
        int secs = Math.max(1, Math.round(e.get("ticks").getAsInt() / 20F));
        switch (engineItem()) {
            case "start", "starting" -> out.add(Entry.hold(t("engine"), WarfareIcon.VEHICLE, engineHold)
                    .detail(
                            "starting".equals(engineItem()) && engineHold.pressed
                                    ? t("engine.starting_detail")
                                    : t("engine.hold_detail", secs))
                    .accent(WTheme.STATUS_OK));
            case "stop" -> {
                boolean canStop = e.has("canStop") && e.get("canStop").getAsBoolean();
                if (doneAt >= 0) out.add(disabled(t("engine.running"), t("engine.started_detail")));
                else if (canStop)
                    out.add(Entry.of(t("engine.stop"), WarfareIcon.VEHICLE, act("engine_stop", ""))
                            .detail(t("engine.running_detail"))
                            .accent(WTheme.STATUS_WARN));
                else out.add(disabled(t("engine.running"), t("engine.no_stop_detail")));
            }
            case "auto" -> out.add(disabled(t("engine"), t("engine.auto_detail")));
            case "not_driver" -> out.add(disabled(t("engine"), t("engine.not_driver_detail")));
            default -> {}
        }
    }

    private static Entry disabled(Component label, Component reason) {
        return Entry.disabled(label, WarfareIcon.VEHICLE, reason);
    }

    private Runnable act(String action, String target) {
        return () -> {
            PacketHandler.INSTANCE.sendToServer(new VehicleActionService.Act(entityId, action, target));
            onClose();
        };
    }

    private int num(String k) {
        return state.has(k) ? state.get(k).getAsInt() : 0;
    }

    /** Смена роли у машины: экран ролей (бронетехника — любая, прочая — экипаж). */
    private void openRoles() {
        com.pigeostudios.pwp.warfare.build.RoleSource.Kind k;
        try {
            k = com.pigeostudios.pwp.warfare.build.RoleSource.Kind.valueOf(
                    state.has("roleSource") ? state.get("roleSource").getAsString() : "VEHICLE");
        } catch (IllegalArgumentException e) {
            k = com.pigeostudios.pwp.warfare.build.RoleSource.Kind.VEHICLE;
        }
        boolean paid = state.has("pool") && state.get("pool").getAsBoolean();
        net.minecraft.client.Minecraft.getInstance().setScreen(new RoleChangeScreen(k, paid));
    }

    private static Component t(String key, Object... args) {
        return Component.translatable("gui.pwpwarfare.vehicle_menu." + key, args);
    }

    /** Запас машины снабжения — фишками над диском (Squad A_1850: патроны и стройка с полосой). */
    @Override
    protected List<Chip> supplyChips() {
        if (state == null || num("cap") <= 0) return List.of();
        return List.of(
                new Chip(WarfareIcon.AMMO, num("ammo"), num("cap"), WTheme.HUD_DANGER),
                new Chip(
                        WarfareIcon.HAMMER,
                        num("build"),
                        num("cap"),
                        com.pwp.coreclient.gui.theme.PWPTheme.Colors.ACCENT));
    }

    @Override
    protected List<Entry> entries() {
        List<Entry> out = new ArrayList<>();
        if (state == null) {
            out.add(Entry.disabled(t("loading"), WarfareIcon.CLOCK, null));
            return out;
        }
        List<String> actions = new ArrayList<>();
        for (var el : state.getAsJsonArray("actions")) actions.add(el.getAsString());
        List<Entry> engine = new ArrayList<>();
        engineEntry(engine);
        // раскладка по кольцу и папкам — правило VehicleRadialPlan (pwp-logic, тест): снабжение на первом кольце,
        // закрепление/пассажиры/запросы/админ — папками, папка из одного пункта не открывается
        List<String> passengers = new ArrayList<>();
        if (state.has("passengers")) {
            for (var el : state.getAsJsonArray("passengers")) {
                if (passengers.size() >= MAX_REQUESTS) break;
                passengers.add(el.getAsJsonObject().get("uuid").getAsString());
            }
        }
        List<String> requests = new ArrayList<>();
        if (state.has("requests")) {
            for (var r : state.getAsJsonArray("requests")) {
                if (requests.size() >= MAX_REQUESTS) break;
                requests.add(r.getAsJsonObject().get("uuid").getAsString());
            }
        }
        for (VehicleRadialPlan.Node n : VehicleRadialPlan.plan(actions, !engine.isEmpty(), passengers, requests)) {
            if (!n.isGroup()) {
                if ("engine".equals(n.action())) out.addAll(engine);
                else {
                    Entry e = entry(n.action());
                    if (e != null) out.add(e);
                }
                continue;
            }
            List<String> kids = n.children();
            VehicleRadialPlan.Group g = n.group();
            out.add(Entry.folder(group(g), groupIcon(g), () -> {
                List<Entry> list = new ArrayList<>();
                if (g == VehicleRadialPlan.Group.SPLIT) list.addAll(splits());
                else
                    for (String a : kids) {
                        Entry e = entry(a);
                        if (e != null) list.add(e);
                    }
                return list;
            }));
        }
        if (out.isEmpty()) out.add(Entry.disabled(t("none"), WarfareIcon.VEHICLE, null));
        return out;
    }

    private static Component group(VehicleRadialPlan.Group g) {
        return Component.translatable("pwp_ui_radial.vehicle.group." + g.name().toLowerCase(java.util.Locale.ROOT));
    }

    private static WarfareIcon groupIcon(VehicleRadialPlan.Group g) {
        return switch (g) {
            case SPLIT -> WarfareIcon.CRATE;
            case LOGISTICS -> WarfareIcon.HAMMER;
            case CLAIM -> WarfareIcon.LOCK;
            case PASSENGERS -> WarfareIcon.PERSON;
            case REQUESTS -> WarfareIcon.CHAT;
            case ADMIN -> WarfareIcon.WRENCH;
        };
    }

    /** «Загрузить в мейне»: пропорции стройки и патронов (прежние пять вариантов — теперь второй уровень). */
    private List<Entry> splits() {
        List<Entry> out = new ArrayList<>();
        for (int pct : com.pigeostudios.pwp.warfare.build.TruckSupply.SPLITS) {
            int b = com.pigeostudios.pwp.warfare.build.TruckSupply.splitBuild(num("cap"), pct);
            out.add(Entry.of(
                            t("split." + pct),
                            pct >= 50 ? WarfareIcon.HAMMER : WarfareIcon.AMMO,
                            act("load_split", String.valueOf(pct)))
                    .description(t("split_detail", b, num("cap") - b)));
        }
        return out;
    }

    /** Имя по uuid из списка пассажиров или просивших. */
    private String nameOf(String key, String uuid) {
        if (!state.has(key)) return "?";
        for (var el : state.getAsJsonArray(key)) {
            JsonObject o = el.getAsJsonObject();
            if (o.get("uuid").getAsString().equals(uuid)) return o.get("name").getAsString();
        }
        return "?";
    }

    private int seatOf(String uuid) {
        if (!state.has("passengers")) return 0;
        for (var el : state.getAsJsonArray("passengers")) {
            JsonObject o = el.getAsJsonObject();
            if (o.get("uuid").getAsString().equals(uuid)) return o.get("seat").getAsInt();
        }
        return 0;
    }

    private int mats() {
        return state.has("mats") ? state.get("mats").getAsInt() : 0;
    }

    /** Пункт одного действия сервера (с целью — {@code "<действие>:<uuid>"}); неизвестное — null. */
    private Entry entry(String a) {
        int colon = a.indexOf(':');
        if (colon > 0) {
            String kind = a.substring(0, colon), uuid = a.substring(colon + 1);
            return switch (kind) {
                case "move_seat" -> Entry.of(
                                t("passenger.move", nameOf("passengers", uuid)),
                                WarfareIcon.PERSON,
                                act("move_seat", uuid))
                        .description(t("passenger.seat", seatOf(uuid)));
                case "eject" -> Entry.of(
                                t("passenger.eject", nameOf("passengers", uuid)), WarfareIcon.MINUS, act("eject", uuid))
                        .accent(WTheme.HUD_DANGER);
                case "approve" -> Entry.of(
                        t("approve", nameOf("requests", uuid)), WarfareIcon.PLUS, act("approve", uuid));
                case "deny" -> Entry.of(t("deny", nameOf("requests", uuid)), WarfareIcon.TRASH, act("deny", uuid))
                        .accent(WTheme.HUD_DANGER);
                default -> null;
            };
        }
        // у каждого действия свой значок (проба 03.12: «выгрузить» и «загрузить» были одинаковыми молотками и
        // патронами): выгрузка в ФОБ — значок ресурса, загрузка с ФОБа — лопата/ствол, пополнить кит — рюкзак
        return switch (a) {
            case "unload_all" -> Entry.of(t("unload_all"), WarfareIcon.CRATE, act("unload_all", ""))
                    .description(t("split_detail", num("build"), num("ammo")));
            case "unload_build" -> Entry.of(t("unload_build"), WarfareIcon.HAMMER, act("unload_build", ""))
                    .description(t("truck_build", num("build"), num("cap")));
            case "unload_ammo" -> Entry.of(t("unload_ammo"), WarfareIcon.AMMO, act("unload_ammo", ""))
                    .description(t("truck_ammo", num("ammo"), num("cap")));
            case "load_build" -> Entry.of(t("load_build"), WarfareIcon.SHOVEL, act("load_build", ""))
                    .description(t("truck_build", num("build"), num("cap")));
            case "load_ammo" -> Entry.of(t("load_ammo"), WarfareIcon.GUN, act("load_ammo", ""))
                    .description(t("truck_ammo", num("ammo"), num("cap")));
            case "rearm" -> Entry.of(t("rearm"), WarfareIcon.BACKPACK, act("rearm", ""))
                    .description(t("mats", mats()));
            case "roles" -> Entry.of(t("roles"), WarfareIcon.PERSON, this::openRoles);
            case "enter" -> Entry.of(t("enter"), WarfareIcon.VEHICLE, act("enter", ""))
                    .detail(t("enter.detail", num("free")))
                    .accent(WTheme.STATUS_OK);
            case "claim" -> Entry.of(t("claim"), WarfareIcon.SQUAD, act("claim", ""));
            case "lock" -> Entry.of(t("lock"), WarfareIcon.LOCK, act("lock", ""))
                    .description(t("lock.detail"));
            case "unlock" -> Entry.of(t("unlock"), WarfareIcon.LOCK, act("unlock", ""));
            case "release" -> Entry.of(t("release"), WarfareIcon.MINUS, act("release", ""));
            case "request_drive" -> Entry.of(t("request"), WarfareIcon.VEHICLE, act("request_drive", ""));
                // «Стрельбище»: починить сразу / вернуть на площадку
            case "range_repair" -> Entry.of(t("range.repair"), WarfareIcon.WRENCH, act("range_repair", ""))
                    .description(t("range.repair.detail"))
                    .accent(WTheme.STATUS_OK);
            case "range_reset" -> Entry.of(t("range.reset"), WarfareIcon.VEHICLE, act("range_reset", ""))
                    .description(t("range.reset.detail"));
            case "admin_return" -> Entry.of(t("admin.return"), WarfareIcon.TRASH, act("admin_return", ""))
                    .description(t("admin.return.detail"))
                    .accent(WTheme.HUD_DANGER);
            case "admin_respawn" -> Entry.of(t("admin.respawn"), WarfareIcon.VEHICLE, act("admin_respawn", ""))
                    .description(t("admin.respawn.detail"))
                    .accent(WTheme.HUD_DANGER);
            default -> null;
        };
    }
}
