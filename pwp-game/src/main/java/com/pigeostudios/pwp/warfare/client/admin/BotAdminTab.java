package com.pigeostudios.pwp.warfare.client.admin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.bots.BotBehavior;
import com.pigeostudios.pwp.warfare.bots.BotFire;
import com.pigeostudios.pwp.warfare.bots.BotPackets;
import com.pigeostudios.pwp.warfare.bots.BotRules;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.coreclient.admin.AdminForm;
import com.pwp.coreclient.admin.AdminTab;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вкладка «Боты» (ADMIN+): добавить и убрать болванчиков, слоты и «суета», задачи синих и красных, разовые приказы.
 * Настройки применяются сразу по клику. В лобби — свой набор приказов (переброс и очередь).
 */
@OnlyIn(Dist.CLIENT)
public class BotAdminTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(BotAdminTab.class);
    private static final int POLL_TICKS = 20;
    private static final List<String> ADD_TEAMS = List.of("AUTO", "BLUE", "RED");
    private static final List<String> ORDER_TEAMS = List.of("ALL", "BLUE", "RED");

    // выбор админа переживает закрытие панели: «добавить ещё столько же» — один клик
    private static int count = 8;
    private static int addTeam;
    private static int orderTeam;

    private JsonObject data;
    private Host host;
    private int ticks;

    @Override
    public void onShown() {
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        if (host == null || host.preview()) return;
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            host.backend().request(BotPackets.DATA_TYPE, "");
        }
    }

    @Override
    public void onData(String type, String json) {
        if (!BotPackets.DATA_TYPE.equals(type)) return;
        try {
            boolean wasLobby = lobby();
            data = JsonParser.parseString(json).getAsJsonObject();
            // лобби и матч различаются набором рядов
            if (lobby() != wasLobby && host != null) host.relayout();
        } catch (JsonParseException | IllegalStateException e) {
            LOG.warn("Боты: не разобран ответ сервера", e);
        }
    }

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        AdminForm f = new AdminForm()
                .section(Component.translatable("pwpwarfare.bots.status"))
                .value(Component.translatable("pwpwarfare.bots.now"), this::nowText)
                .value(
                        Component.translatable("pwpwarfare.bots.slots_taken"),
                        () -> Component.translatable(
                                "pwpwarfare.bots.slots_taken.value", num("online"), num("maxPlayers")))
                .control(
                        Component.translatable("pwpwarfare.bots.count"),
                        new UIChoice(
                                () -> Component.literal(String.valueOf(count)),
                                d -> count = Math.max(
                                        1, Math.min(BotRules.MAX_BOTS, count + d * (Screen.hasShiftDown() ? 10 : 1)))));
        if (!lobby()) {
            f.control(
                    Component.translatable("pwpwarfare.bots.team"),
                    new UIChoice(
                            () -> teamName(ADD_TEAMS.get(addTeam)),
                            d -> addTeam = Math.floorMod(addTeam + d, ADD_TEAMS.size())));
        }
        f.buttons(
                        button("add", UIButton.Style.ACCENT, UIIcon.PLAY, () -> add(count)),
                        button("fill", UIButton.Style.DARK, UIIcon.PLAY, () -> add(BotRules.MAX_BOTS)))
                .buttons(
                        button(
                                "remove",
                                UIButton.Style.DARK,
                                UIIcon.BACK,
                                () -> send(BotPackets.REMOVE, new BotPackets.Remove(count))),
                        button(
                                "remove_all",
                                UIButton.Style.DANGER,
                                UIIcon.CLOSE,
                                () -> send(BotPackets.REMOVE, new BotPackets.Remove(0))))
                .gap()
                .section(Component.translatable("pwpwarfare.bots.test"))
                .control(Component.translatable("pwpwarfare.bots.slots"), toggle("slots", true))
                .control(Component.translatable("pwpwarfare.bots.chaos"), toggle("chaos", false))
                .control(Component.translatable("pwpwarfare.bots.save_stats"), toggle("saveStats", true))
                .control(Component.translatable("pwpwarfare.bots.party_bots"), toggle("partyBots", false));
        if (lobby()) {
            f.gap()
                    .section(Component.translatable("pwpwarfare.bots.orders"))
                    .buttons(order("join", UIIcon.PLAY))
                    .gap()
                    .paragraph(() -> Component.translatable("pwpwarfare.bots.hint_lobby"), () -> PWPTheme.Text.MUTED);
        } else {
            f.control(Component.translatable("pwpwarfare.bots.squads"), toggle("squads", true))
                    .control(Component.translatable("pwpwarfare.bots.respawn"), toggle("respawn", true))
                    .control(Component.translatable("pwpwarfare.bots.look"), toggle("look", true))
                    .control(Component.translatable("pwpwarfare.bots.fire"), fireChoice())
                    .gap()
                    .section(Component.translatable("pwpwarfare.bots.behavior"))
                    .control(Component.translatable("pwpwarfare.bots.task.blue"), task("blueTask"))
                    .control(Component.translatable("pwpwarfare.bots.task.red"), task("redTask"))
                    .gap()
                    .section(Component.translatable("pwpwarfare.bots.orders"))
                    .control(
                            Component.translatable("pwpwarfare.bots.order_team"),
                            new UIChoice(
                                    () -> teamName(ORDER_TEAMS.get(orderTeam)),
                                    d -> orderTeam = Math.floorMod(orderTeam + d, ORDER_TEAMS.size())))
                    .buttons(order("here", UIIcon.PLAY), order("point", UIIcon.DIRECT_COMBAT))
                    .buttons(order("vehicle", UIIcon.FIRE_SUPPORT), order("dismount", UIIcon.BACK))
                    .buttons(order("my_squad", UIIcon.CHECK), order("try_squad", UIIcon.SUPPORT))
                    .buttons(order("switch", UIIcon.REPLAY), order("swap", UIIcon.REPLAY))
                    .buttons(order("fight", UIIcon.DIRECT_COMBAT), order("destroy", UIIcon.FIRE_SUPPORT))
                    .buttons(order("stats", UIIcon.PROFILE), order("drag", UIIcon.SUPPORT))
                    .gap()
                    .paragraph(() -> Component.translatable("pwpwarfare.bots.hint"), () -> PWPTheme.Text.MUTED)
                    .paragraph(() -> Component.translatable("pwpwarfare.bots.hint_report"), () -> PWPTheme.Text.MUTED)
                    .paragraph(() -> Component.translatable("pwpwarfare.bots.hint_stats"), () -> PWPTheme.Text.MUTED);
        }
        host.add(f.build(area));
    }

    private void add(int n) {
        send(BotPackets.ADD, new BotPackets.Add(n, ADD_TEAMS.get(addTeam)));
    }

    private UIButton button(String id, UIButton.Style style, UIIcon icon, Runnable action) {
        return new UIButton(Component.translatable("pwpwarfare.bots." + id), action)
                .style(style)
                .icon(icon);
    }

    private UIButton order(String id, UIIcon icon) {
        return button(
                "order." + id,
                UIButton.Style.DARK,
                icon,
                () -> send(BotPackets.ORDER, new BotPackets.Order(id, ORDER_TEAMS.get(orderTeam))));
    }

    private UIChoice toggle(String key, boolean byDefault) {
        return new UIChoice(
                () -> Component.translatable(flag(key, byDefault) ? "pwpwarfare.bots.on" : "pwpwarfare.bots.off"),
                d -> change(key, !flag(key, byDefault)));
    }

    private UIChoice task(String key) {
        return new UIChoice(() -> Component.translatable("pwpwarfare.bots.behavior." + behavior(key)), d -> {
            BotBehavior current = BotBehavior.byId(behavior(key));
            BotBehavior[] all = BotBehavior.values();
            int i = Math.floorMod((current == null ? 0 : current.ordinal()) + d, all.length);
            change(key, all[i].id());
        });
    }

    private void change(String key, Object value) {
        if (data == null) data = new JsonObject();
        // показать выбор сразу, не дожидаясь опроса
        if (value instanceof Boolean b) data.addProperty(key, b);
        else data.addProperty(key, String.valueOf(value));
        send(
                BotPackets.CONFIG,
                new BotPackets.Configure(
                        behavior("blueTask"),
                        behavior("redTask"),
                        flag("squads", true),
                        flag("respawn", true),
                        flag("slots", true),
                        flag("chaos", false),
                        flag("look", true),
                        fire(),
                        flag("saveStats", true),
                        flag("partyBots", false)));
    }

    private String fire() {
        return data != null && data.has("fire") ? data.get("fire").getAsString() : BotFire.OFF.id();
    }

    private UIChoice fireChoice() {
        return new UIChoice(() -> Component.translatable("pwpwarfare.bots.fire." + fire()), d -> {
            BotFire current = BotFire.byId(fire());
            BotFire[] all = BotFire.values();
            int i = Math.floorMod((current == null ? 0 : current.ordinal()) + d, all.length);
            change("fire", all[i].id());
        });
    }

    private void send(String id, Object packet) {
        host.backend().perform(id, () -> PacketHandler.INSTANCE.sendToServer(packet));
        ticks = POLL_TICKS - 5; // состояние перечитать через четверть секунды
    }

    private boolean lobby() {
        return flag("lobby", false);
    }

    private String behavior(String key) {
        return data != null && data.has(key) ? data.get(key).getAsString() : BotBehavior.STAY.id();
    }

    private boolean flag(String key, boolean byDefault) {
        return data == null || !data.has(key) ? byDefault : data.get(key).getAsBoolean();
    }

    private int num(String key) {
        return data != null && data.has(key) ? data.get(key).getAsInt() : 0;
    }

    private Component nowText() {
        Component text = lobby()
                ? Component.literal(String.valueOf(num("bots")))
                : Component.translatable("pwpwarfare.bots.now.value", num("bots"), num("blue"), num("red"));
        return num("queued") > 0
                ? text.copy().append(" ").append(Component.translatable("pwpwarfare.bots.now.queued", num("queued")))
                : text;
    }

    private static Component teamName(String team) {
        return Component.translatable("pwpwarfare.bots.team." + team.toLowerCase(Locale.ROOT));
    }
}
