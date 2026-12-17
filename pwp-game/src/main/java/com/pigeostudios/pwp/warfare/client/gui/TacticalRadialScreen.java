package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.build.Structure;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.CommanderClient;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import com.pigeostudios.pwp.warfare.match.TacticalRose;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRadioAction;
import com.pigeostudios.pwp.warfare.network.PacketSquadMarker;
import com.pigeostudios.pwp.warfare.server.CommanderAbilities;
import com.pigeostudios.pwp.warfare.server.TacticalActions;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.common.MinecraftForge;

/**
 * Тактическое меню {@code Y} «как Squad» (этап 3.2, UI_SPEC UI-27, SQUAD_UI.md §24, кадр G_0252_sl_radial_root): у
 * лидера всё на первом кольце — ралли, «враг здесь», четыре приказа и «снять приказ», ФОБ; папки (жёлтый бейдж) —
 * запросы, стройка, техника, командир. Рядовому без машины рядом меню сразу открывает запросы (медик, патроны,
 * транспорт). Пункты — правило {@link TacticalRose#ring} (pwp-logic, тест); сервер проверяет каждое действие сам.
 * Точку приказа и способности берёт из взгляда; метку врага сервер ставит сам по взгляду игрока.
 */
@OnlyIn(Dist.CLIENT)
public class TacticalRadialScreen extends WarfareRadialScreen {
    private static final int PICK_RANGE = TacticalRose.SPOT_RANGE;

    private final BlockPos target;
    private final int vehicleId;
    /** Тест-стенд: роль задаётся фикстурой, а не данными клиента. */
    private TacticalRose.Context fixedContext;
    /** Способности командира уже запрошены при открытии. */
    private boolean requested;

    public TacticalRadialScreen(BlockPos target, int vehicleId) {
        super(Component.translatable("gui.pwpwarfare.tactical.title"));
        this.target = target;
        this.vehicleId = vehicleId;
    }

    /** Галерея: меню для заданной роли (без пакетов, вместе с {@link #asPreview()}). */
    public TacticalRadialScreen withContext(TacticalRose.Context c) {
        this.fixedContext = c;
        return this;
    }

    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(TacticalRadialScreen::onKey);
    }

    private static void onKey(InputEvent.Key e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.getAction() != 1 || mc.screen != null || mc.player == null) return;
        if (!ModKeyBindings.TACTICAL_KEY.matches(e.getKey(), e.getScanCode())) return;
        if (com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen.justClosedByKey()) return;
        HitResult far = mc.player.pick(PICK_RANGE, 1F, false);
        BlockPos at = far instanceof BlockHitResult b && far.getType() == HitResult.Type.BLOCK
                ? b.getBlockPos()
                : mc.player.blockPosition();
        Entity v = mc.player.getVehicle();
        if (v == null && mc.hitResult instanceof EntityHitResult hit && !(hit.getEntity() instanceof Player)) {
            v = hit.getEntity();
        }
        // держи → наведи → отпусти (Squad); короткое нажатие — меню для кликов
        mc.setScreen(
                new TacticalRadialScreen(at, v == null ? -1 : v.getRootVehicle().getId())
                        .openedBy(ModKeyBindings.TACTICAL_KEY));
    }

    @Override
    protected void init() {
        super.init();
        // init зовётся и на ресайз — способности командира запрашиваются один раз за показ
        if (!isPreview() && !requested && context().commander()) {
            requested = true;
            CommanderClient.request();
        }
    }

    /** Роль игрока по данным клиента (для показа; права проверяет сервер). */
    TacticalRose.Context context() {
        if (fixedContext != null) return fixedContext;
        var p = Minecraft.getInstance().player;
        String team = p == null || p.getTeam() == null ? "" : p.getTeam().getName();
        boolean inTeam = team.equalsIgnoreCase("BLUE") || team.equalsIgnoreCase("RED");
        String me = p == null ? "" : p.getScoreboardName();
        WarfareWorldData.Squad squad = null;
        for (var s : ClientData.clientSquads) if (s.members.contains(me)) squad = s;
        boolean sl = squad != null && me.equals(squad.leader);
        boolean ftl = squad != null && (me.equals(squad.bravoLeader) || me.equals(squad.charlieLeader));
        int cmd = team.equalsIgnoreCase("BLUE") ? ClientData.blueCMDId : ClientData.redCMDId;
        boolean commander = sl && cmd != -1 && squad.id == cmd;
        return new TacticalRose.Context(inTeam, squad != null, sl, ftl, commander, vehicleId >= 0);
    }

    private static Component t(String key) {
        return Component.translatable("gui.pwpwarfare.tactical." + key);
    }

    private static Component item(String key) {
        return Component.translatable("gui.pwpwarfare.radial.item." + key);
    }

    private static Component desc(String key) {
        return Component.translatable("pwp_ui_radial.tactical.desc." + key);
    }

    private void send(String kind) {
        if (isPreview()) return;
        PacketHandler.INSTANCE.sendToServer(new TacticalActions.Act(kind));
    }

    /** Действие и закрыть меню (в превью — ничего). */
    private Runnable run(Runnable r) {
        return () -> {
            if (isPreview()) return;
            r.run();
            onClose();
        };
    }

    private Runnable order(int type) {
        return run(
                () -> PacketHandler.INSTANCE.sendToServer(new PacketSquadMarker(target.getX(), target.getZ(), type)));
    }

    /** Секунд до следующего ралли отряда (0 — доступно); показ, решение — на сервере. */
    private static long rallyCooldownSeconds() {
        Player player = Minecraft.getInstance().player;
        if (player == null) return 0;
        String name = player.getScoreboardName();
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (!s.members.contains(name)) continue;
            long now = player.level().getGameTime();
            return now < s.nextRallyAvailableTick && !player.isCreative() ? (s.nextRallyAvailableTick - now) / 20L : 0;
        }
        return 0;
    }

    @Override
    protected Component centerText() {
        return TacticalRose.directRequests(context()) ? t("requests") : title;
    }

    @Override
    protected List<Entry> entries() {
        TacticalRose.Context ctx = context();
        if (TacticalRose.directRequests(ctx)) return requests();
        List<Entry> out = new ArrayList<>();
        for (TacticalRose.Slot slot : TacticalRose.ring(ctx)) {
            switch (slot) {
                case RALLY -> {
                    long cd = rallyCooldownSeconds();
                    // клик уходит на сервер и при кулдауне (сервер сам откажет с причиной) — как в рации
                    Entry rally = Entry.of(
                                    item("rally"),
                                    WarfareIcon.SPAWN_RALLY,
                                    run(() -> PacketHandler.INSTANCE.sendToServer(new PacketRadioAction(0))))
                            .accent(WTheme.STATUS_OK)
                            .description(desc("rally"));
                    if (cd > 0) rally = rally.reason(Component.translatable("gui.pwpwarfare.radial.cooldown", cd));
                    out.add(rally);
                }
                case SPOT -> out.add(Entry.of(t("spot"), WarfareIcon.EYE, run(() -> send("spot")))
                        .accent(WTheme.MARKER_ENEMY)
                        .description(desc("spot")));
                case ORDER_BUILD -> out.add(
                        Entry.of(item("build"), WarfareIcon.SHOVEL, order(3)).accent(WTheme.ORDER_BUILD));
                case ORDER_MOVE -> out.add(
                        Entry.of(item("move"), WarfareIcon.PATH, order(0)).accent(WTheme.ORDER_MOVE));
                case ORDER_DEFEND -> out.add(
                        Entry.of(item("defend"), WarfareIcon.SHIELD, order(2)).accent(WTheme.ORDER_DEFEND));
                case ORDER_ATTACK -> out.add(
                        Entry.of(item("attack"), WarfareIcon.TARGET, order(1)).accent(WTheme.ORDER_ATTACK));
                case ORDER_CLEAR -> out.add(
                        // как в Squad: приказ снимается одной кнопкой, не ждёт угасания
                        Entry.of(item("clear_order"), WarfareIcon.TRASH, order(PacketSquadMarker.CLEAR)));
                case REQUESTS -> out.add(Entry.folder(t("requests"), WarfareIcon.CHAT, this::requests));
                case VEHICLE -> out.add(Entry.of(t("vehicle"), WarfareIcon.VEHICLE, () -> {
                            if (!isPreview()) Minecraft.getInstance().setScreen(new VehicleRadialScreen(vehicleId));
                        })
                        .asFolder());
                case COMMANDER -> out.add(Entry.folder(t("commander"), WarfareIcon.STAR, this::commander));
                case BUILD -> out.add(Entry.folder(t("build"), WarfareIcon.HAMMER, this::buildSections));
                case FOB -> out.add(Entry.of(
                                item("fob"),
                                WarfareIcon.SPAWN_FOB,
                                run(() -> PacketHandler.INSTANCE.sendToServer(new PacketRadioAction(14))))
                        // как в Squad: радио ставят у своего грузовика снабжения, ФОБ начинается с нуля
                        .description(Component.translatable("gui.pwpwarfare.radial.fob_detail")));
            }
        }
        if (out.isEmpty()) out.add(Entry.disabled(t("none"), WarfareIcon.TEAM, null));
        return out;
    }

    /** Запросы отряду: медик, патроны, транспорт. */
    private List<Entry> requests() {
        return List.of(
                req(TacticalRose.Request.MEDIC, WarfareIcon.PLUS),
                req(TacticalRose.Request.AMMO, WarfareIcon.AMMO),
                req(TacticalRose.Request.RIDE, WarfareIcon.VEHICLE));
    }

    private Entry req(TacticalRose.Request r, WarfareIcon icon) {
        return Entry.of(t("request." + r.id()), icon, run(() -> send(r.id())));
    }

    /** Разделы стройки (Squad «Deployables»): каждый — радиалка построек с ценой и лимитом. */
    private List<Entry> buildSections() {
        List<Entry> out = new ArrayList<>();
        for (Structure.Category c : Structure.Category.values()) {
            out.add(Entry.of(
                            Component.translatable("gui.pwpwarfare.radial.cat." + c.id()),
                            BuildRadialScreen.icon(c),
                            () -> {
                                if (!isPreview()) switchTo(new BuildRadialScreen(this, c));
                            })
                    .asFolder());
        }
        return out;
    }

    /** Способности командира в точке взгляда (те же, что ПКМ на карте); этап 3.5 — панель поддержки на карте. */
    private List<Entry> commander() {
        return List.of(
                use("UAV", "gui.pwpwarfare.map.menu.cmd_uav", WarfareIcon.UAV),
                use("SUPPLY", "gui.pwpwarfare.map.menu.cmd_supply", WarfareIcon.CRATE),
                use("ARTILLERY", "gui.pwpwarfare.map.menu.cmd_artillery", WarfareIcon.ARTILLERY)
                        .accent(WTheme.HUD_DANGER),
                use("CAS", "gui.pwpwarfare.map.menu.cmd_cas", WarfareIcon.CAS).accent(WTheme.HUD_DANGER));
    }

    /** Пункт способности: в центре «готово» или «через м:сс» (на кулдауне — красная дуга и причина). */
    private Entry use(String ability, String key, WarfareIcon icon) {
        boolean ready = CommanderClient.secondsLeft(ability) <= 0;
        Entry e = Entry.of(Component.translatable(key), icon, run(() -> {
            // из мира: авиаудар заходит туда, куда смотрит командир (MC-рысканье 0 — юг → азимут +180)
            var self = Minecraft.getInstance().player;
            float heading = self == null ? Float.NaN : self.getYRot() + 180F;
            PacketHandler.INSTANCE.sendToServer(
                    new CommanderAbilities.Use(ability, target.getX(), target.getZ(), heading));
        }));
        Component state = Component.literal(CommanderClient.readyText(ability));
        return ready ? e.cost(state, null) : e.reason(state);
    }
}
