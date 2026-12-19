package com.pigeostudios.pwp.warfare.client.director;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.bots.BotFire;
import com.pigeostudios.pwp.warfare.director.DirectorPackets;
import com.pwp.coreclient.admin.AdminForm;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIChoice;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.UITextField;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.glfw.GLFW;

/**
 * «Режиссёр» (карточка «Меню PWP», ADMIN+): съёмка роликов на ботах. Вкладки — Актёры (кому что выдать), Техника
 * (экипаж, маршрут, колонна, наводчик), Дубль (пехота, артналёт, сцены, шаблоны), Камера (пролёт, орбита, слежение),
 * Съёмка (время, погода, бессмертие). Внизу всегда — полоса дубля: Запомнить · МОТОР! · Стоп · Сброс и «запись»
 * с секундами. Всё проверяет сервер; клиент шлёт только идентификаторы.
 */
@OnlyIn(Dist.CLIENT)
public class DirectorScreen extends Screen {
    private static final int ROW_H = 14;
    private static final int POLL_TICKS = 10;
    private static final String K = "pwpwarfare.director.";

    // выбор режиссёра переживает закрытие экрана
    private static int tab;
    private static String selection = "ALL";
    private static int kitIndex;
    private static int loadoutIndex;
    private static int sceneIndex;
    private static int strikeDelay = 5;

    private final Screen parent;
    private final UILayer layer = new UILayer();
    private Rect panel = Rect.of(0, 0, 0, 0);
    private Rect statusBox = Rect.of(0, 0, 0, 0);
    private UIScrollList<JsonObject> bots;
    private UITextField loadoutName;
    private UITextField sceneName;
    private int seen = -1;
    private int ticks;
    /** Данные уже запрошены при открытии. */
    private boolean requested;

    public DirectorScreen(Screen parent) {
        super(Component.translatable("pwp_core.hub.director.title"));
        this.parent = parent;
        DirectorClient.preview = false;
    }

    /** Превью галереи: пример съёмки без сети. */
    /** Открыть живой экран на вкладке (прогон {@link DirectorAutoTest}). */
    static void openTab(int tabIndex) {
        tab = Math.max(0, Math.min(4, tabIndex));
        Minecraft.getInstance().setScreen(new DirectorScreen(null));
    }

    public static DirectorScreen preview(int tabIndex, boolean rolling) {
        DirectorClient.preview = true;
        DirectorClient.setState(
                JsonParser.parseString(DirectorFixtures.state(rolling)).getAsJsonObject());
        tab = tabIndex;
        selection = tabIndex == 0 ? "BOT:Bot_03" : "BLUE";
        DirectorScreen s = new DirectorScreen(null);
        DirectorClient.preview = true;
        return s;
    }

    @Override
    protected void init() {
        // init зовётся и на ресайз, и на каждую смену вкладки/выбора (rebuildWidgets): запрос — один раз за показ,
        // дальше данные обновляет опрос в tick
        if (!DirectorClient.preview && !requested) {
            requested = true;
            DirectorClient.request();
        }
        layer.clear();
        UITextField.clearFocus();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int barH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 3);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), barH);
        panel = v[0];
        Rect in = panel.inset(Spacing.SM);

        UITabs tabs = new UITabs(
                in.x(),
                in.y(),
                in.w(),
                List.of(
                        Component.translatable(K + "tab.actors"),
                        Component.translatable(K + "tab.vehicles"),
                        Component.translatable(K + "tab.take"),
                        Component.translatable(K + "tab.camera"),
                        Component.translatable(K + "tab.shoot")),
                i -> {
                    tab = i;
                    rebuildWidgets();
                });
        tabs.select(tab, false);
        layer.add(tabs);
        int tabsH = tabs.height() + Spacing.SM;
        Rect content = Rect.of(in.x(), in.y() + tabsH, in.w(), in.h() - tabsH);
        Rect[] cols = Flow.row(content, Spacing.SM, Flow.Justify.START, Flow.flex(1), Flow.flex(1));
        switch (tab) {
            case 0 -> actors(cols[0], cols[1]);
            case 1 -> vehicles(cols[0], cols[1]);
            case 2 -> take(cols[0], cols[1]);
            case 3 -> camera(cols[0], cols[1]);
            default -> shoot(cols[0], cols[1]);
        }
        takeBar(v[1]);
    }

    // ───────────────────────────── Актёры ─────────────────────────────

    private void actors(Rect left, Rect right) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        Rect[] picks1 = Flow.row(
                Rect.of(left.x(), left.y(), left.w(), bh),
                Spacing.XXS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1),
                Flow.flex(1));
        pick(picks1[0], "ALL", "pick.all");
        pick(picks1[1], "BLUE", "pick.blue");
        pick(picks1[2], "RED", "pick.red");
        Rect[] picks2 = Flow.row(
                Rect.of(left.x(), left.y() + bh + Spacing.XXS, left.w(), bh),
                Spacing.XXS,
                Flow.Justify.START,
                Flow.flex(1),
                Flow.flex(1));
        add(
                new UIButton(Component.translatable(K + "pick.squad"), this::pickSquadOfSelected)
                        .style(selection.startsWith("SQUAD:") ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .selected(selection.startsWith("SQUAD:")),
                picks2[0]);
        pick(picks2[1], "LOOK", "pick.look");
        int listY = left.y() + 2 * (bh + Spacing.XXS) + Spacing.XXS;
        bots = new UIScrollList<>(left.x(), listY, left.w(), left.bottom() - listY, ROW_H, this::botRow);
        bots.onSelect(b -> {
            selection = "BOT:" + str(b, "n");
            rebuildWidgets();
        });
        bots.setItems(botItems());
        layer.add(bots);

        loadoutName = new UITextField(Component.translatable(K + "name_hint"), 32);
        AdminForm f = new AdminForm()
                .section(Component.translatable(K + "who"))
                .value(Component.translatable(K + "selected"), this::selectionText)
                .gap()
                .section(Component.translatable(K + "kit"))
                .control(Component.translatable(K + "kit.pick"), new UIChoice(this::kitText, dir -> {
                    List<String> kits = kits();
                    if (!kits.isEmpty()) kitIndex = Math.floorMod(kitIndex + dir, kits.size());
                }))
                .buttons(
                        button("kit.give", UIButton.Style.ACCENT, UIIcon.CHECK, () -> {
                            List<String> kits = kits();
                            if (!kits.isEmpty()) {
                                DirectorClient.send(new DirectorPackets.Kit(
                                        selection, kits.get(Math.floorMod(kitIndex, kits.size()))));
                            }
                        }),
                        button(
                                "kit.me",
                                UIButton.Style.DARK,
                                UIIcon.PROFILE,
                                () -> DirectorClient.send(new DirectorPackets.Kit(selection, "$me"))))
                .gap()
                .section(Component.translatable(K + "loadout"))
                .control(Component.translatable(K + "loadout.name"), loadoutName)
                .buttons(button("loadout.save", UIButton.Style.DARK, UIIcon.CHECK, () -> {
                    if (!loadoutName.value().isBlank()) {
                        DirectorClient.send(new DirectorPackets.Loadout("save", loadoutName.value(), selection));
                    }
                }))
                .control(
                        Component.translatable(K + "loadout.pick"),
                        new UIChoice(
                                () -> listText("loadouts", loadoutIndex, "loadout.none"),
                                dir -> loadoutIndex = cycle("loadouts", loadoutIndex, dir)))
                .buttons(
                        button("loadout.give", UIButton.Style.ACCENT, UIIcon.PLAY, () -> {
                            String n = listItem("loadouts", loadoutIndex);
                            if (n != null) DirectorClient.send(new DirectorPackets.Loadout("give", n, selection));
                        }),
                        button("loadout.delete", UIButton.Style.DANGER, UIIcon.CLOSE, () -> {
                            String n = listItem("loadouts", loadoutIndex);
                            if (n != null) DirectorClient.send(new DirectorPackets.Loadout("delete", n, selection));
                        }))
                .gap()
                .paragraph(() -> Component.translatable(K + "hint.actors"), () -> PWPTheme.Text.MUTED);
        layer.add(f.build(right));
    }

    private void pick(Rect r, String spec, String label) {
        boolean on = selection.equals(spec);
        add(
                new UIButton(Component.translatable(K + label), () -> {
                            selection = spec;
                            rebuildWidgets();
                        })
                        .style(on ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .selected(on),
                r);
    }

    /** «Отряд выбранного»: отряд бота, выбранного в списке (или первого бота с отрядом). */
    private void pickSquadOfSelected() {
        JsonObject chosen = null;
        String name = selection.startsWith("BOT:") ? selection.substring(4) : null;
        for (JsonObject b : botItems()) {
            if (num(b, "sq") <= 0) continue;
            if (name == null || name.equalsIgnoreCase(str(b, "n"))) {
                chosen = b;
                break;
            }
        }
        if (chosen != null) selection = "SQUAD:" + str(chosen, "t") + ":" + num(chosen, "sq");
        rebuildWidgets();
    }

    private void botRow(GuiGraphics g, JsonObject b, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        boolean chosen = selection.equalsIgnoreCase("BOT:" + str(b, "n"));
        if (chosen) g.fill(x, y, x + w, y + h, Styles.Control.BG_HOVER);
        else if (hover) g.fill(x, y, x + w, y + h, 0x22FFFFFF);
        int color = "RED".equals(str(b, "t")) ? 0xFFFF6B6B : 0xFF5AA9FF;
        g.fill(x + 2, y + 3, x + 4, y + h - 3, color);
        Component line = Component.literal(str(b, "n"))
                .append(Component.literal("  "))
                .append(kitName(str(b, "kit")).copy().withStyle(s -> s.withColor(PWPTheme.Text.MUTED)));
        if (b.has("veh")) {
            line = line.copy()
                    .append(Component.literal("  · "))
                    .append(Component.translatable(str(b, "veh")))
                    .append(Component.literal(" "))
                    .append(Component.translatable(K + "seat", num(b, "seat") + 1));
        }
        int textColor = b.has("dead") && b.get("dead").getAsBoolean() ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY;
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, line, w - 10),
                x + 7,
                y + (h - font.lineHeight) / 2 + 1,
                textColor,
                false);
    }

    private Component selectionText() {
        if (selection.equals("ALL")) return Component.translatable(K + "pick.all");
        if (selection.equals("BLUE")) return Component.translatable(K + "pick.blue");
        if (selection.equals("RED")) return Component.translatable(K + "pick.red");
        if (selection.equals("LOOK")) return Component.translatable(K + "pick.look");
        if (selection.startsWith("SQUAD:")) {
            String[] p = selection.split(":");
            return Component.translatable(
                    K + "pick.squad_n", Component.translatable(K + "team." + p[1].toLowerCase(Locale.ROOT)), p[2]);
        }
        return Component.literal(selection.substring(4));
    }

    private String selectionTeam() {
        if (selection.equals("BLUE") || selection.equals("RED")) return selection;
        if (selection.startsWith("SQUAD:")) return selection.split(":")[1];
        if (selection.startsWith("BOT:")) {
            for (JsonObject b : botItems()) {
                if (selection.substring(4).equalsIgnoreCase(str(b, "n"))) return str(b, "t");
            }
        }
        return "";
    }

    /** Киты команды выбранных (все — объединение). */
    private List<String> kits() {
        JsonObject k = obj(DirectorClient.state(), "kits");
        String team = selectionTeam();
        TreeSet<String> out = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String t : team.isEmpty() ? List.of("BLUE", "RED") : List.of(team)) {
            for (JsonElement e : arr(k, t)) out.add(e.getAsString());
        }
        return new ArrayList<>(out);
    }

    private Component kitText() {
        List<String> kits = kits();
        return kits.isEmpty()
                ? Component.translatable(K + "kit.none")
                : kitName(kits.get(Math.floorMod(kitIndex, kits.size())));
    }

    /** Имя кита, как в деплое: {@code gui.pwpwarfare.kit.<id>}, нет ключа — id. */
    static Component kitName(String id) {
        if (id == null || id.isEmpty()) return Component.translatable(K + "kit.empty");
        String key = id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._/-]", "_");
        key = key.replaceAll("_+", "_").replaceAll("^_|_$", "");
        return Component.translatableWithFallback("gui.pwpwarfare.kit." + key, id);
    }

    private List<JsonObject> botItems() {
        List<JsonObject> out = new ArrayList<>();
        for (JsonElement e : arr(DirectorClient.state(), "bots")) {
            if (e.isJsonObject()) out.add(e.getAsJsonObject());
        }
        return out;
    }

    // ───────────────────────────── Техника ─────────────────────────────

    private void vehicles(Rect left, Rect right) {
        AdminForm l = new AdminForm()
                .section(Component.translatable(K + "crew"))
                .value(Component.translatable(K + "crew.vehicle"), this::pointedText)
                .value(Component.translatable(K + "selected"), this::selectionText)
                .buttons(crew("driver", UIIcon.DIRECT_COMBAT), crew("gunner", UIIcon.FIRE_SUPPORT))
                .buttons(crew("passengers", UIIcon.SUPPORT), crew("fill", UIIcon.CHECK))
                .buttons(crew("out", UIIcon.BACK))
                .gap()
                .section(Component.translatable(K + "gunner"))
                .control(
                        Component.translatable(K + "gunner.mode"),
                        new UIChoice(
                                () -> Component.translatable(
                                        K + "gunner." + str(DirectorClient.state(), "gunner", "off")),
                                dir -> {
                                    List<String> modes = List.of("off", "point", "aim", "enemy");
                                    int i = modes.indexOf(str(DirectorClient.state(), "gunner", "off"));
                                    String next = modes.get(Math.floorMod(i + dir, modes.size()));
                                    DirectorClient.state().addProperty("gunner", next);
                                    DirectorClient.send(new DirectorPackets.Gunner(next));
                                }))
                .buttons(button(
                        "gunner.here",
                        UIButton.Style.DARK,
                        UIIcon.MAP,
                        () -> DirectorClient.send(new DirectorPackets.Gunner("point"))))
                .buttons(button(
                        "gunner.fire",
                        UIButton.Style.DARK,
                        UIIcon.FIRE_SUPPORT,
                        () -> DirectorClient.send(new DirectorPackets.Gunner("fire"))))
                .gap()
                .paragraph(() -> Component.translatable(K + "hint.crew"), () -> PWPTheme.Text.MUTED);
        layer.add(l.build(left));

        AdminForm r = new AdminForm()
                .section(Component.translatable(K + "route"))
                .value(
                        Component.translatable(K + "route.points"),
                        () -> Component.literal(String.valueOf(num(DirectorClient.state(), "route"))))
                .buttons(route("add", UIIcon.MAP))
                .buttons(route("undo", UIIcon.BACK), route("clear", UIIcon.CLOSE))
                .control(
                        Component.translatable(K + "route.speed"),
                        new UIChoice(
                                () -> Component.translatable(K + "kmh", num(DirectorClient.state(), "speed", 25)),
                                dir -> routeSettings(dir * 5, 0)))
                .control(
                        Component.translatable(K + "route.gap"),
                        new UIChoice(
                                () -> Component.translatable(K + "blocks", num(DirectorClient.state(), "gap", 14)),
                                dir -> routeSettings(0, dir * 2)))
                .gap()
                .section(Component.translatable(K + "column"))
                .value(
                        Component.translatable(K + "column.count"),
                        () -> Component.literal(String.valueOf(num(DirectorClient.state(), "column"))))
                .buttons(route("column", UIIcon.CHECK), route("line", UIIcon.REPLAY))
                .control(
                        Component.translatable(K + "route.steer"),
                        new UIChoice(
                                () -> Component.translatable(K + "route.steer."
                                        + (bool(DirectorClient.state(), "invertSteer") ? "inv" : "std")),
                                dir -> DirectorClient.send(new DirectorPackets.Route("invert", speed(), gap()))))
                .gap()
                .paragraph(() -> Component.translatable(K + "hint.route"), () -> PWPTheme.Text.MUTED);
        layer.add(r.build(right));
    }

    private UIButton crew(String role, UIIcon icon) {
        return button(
                "crew." + role,
                role.equals("out") ? UIButton.Style.DANGER : UIButton.Style.DARK,
                icon,
                () -> DirectorClient.send(new DirectorPackets.Crew(selection, role)));
    }

    private UIButton route(String action, UIIcon icon) {
        return button(
                "route." + action,
                action.equals("clear") ? UIButton.Style.DANGER : UIButton.Style.DARK,
                icon,
                () -> DirectorClient.send(new DirectorPackets.Route(action, speed(), gap())));
    }

    private int speed() {
        return num(DirectorClient.state(), "speed", 25);
    }

    private int gap() {
        return num(DirectorClient.state(), "gap", 14);
    }

    private void routeSettings(int dSpeed, int dGap) {
        int s = Math.max(3, Math.min(120, speed() + dSpeed));
        int g = Math.max(4, Math.min(60, gap() + dGap));
        DirectorClient.state().addProperty("speed", s);
        DirectorClient.state().addProperty("gap", g);
        DirectorClient.send(new DirectorPackets.Route("speed", s, g));
    }

    private Component pointedText() {
        JsonObject s = DirectorClient.state();
        if (!s.has("pointed")) return Component.translatable(K + "crew.none");
        return Component.translatable(s.get("pointed").getAsString())
                .copy()
                .append(Component.translatable(K + "crew.seats", num(s, "taken_seats"), num(s, "seats")));
    }

    // ───────────────────────────── Дубль ─────────────────────────────

    private void take(Rect left, Rect right) {
        AdminForm l = new AdminForm()
                .section(Component.translatable(K + "infantry"))
                .value(
                        Component.translatable(K + "infantry.goal"),
                        () -> Component.translatable(
                                K + "infantry.goal." + (bool(DirectorClient.state(), "goal") ? "set" : "none")))
                .buttons(
                        button("infantry.here", UIButton.Style.DARK, UIIcon.MAP, () -> infantry("here", fire())),
                        button("infantry.stay", UIButton.Style.DARK, UIIcon.CLOSE, () -> infantry("stay", fire())))
                .control(
                        Component.translatable(K + "infantry.fire"),
                        new UIChoice(() -> Component.translatable("pwpwarfare.bots.fire." + fire()), dir -> {
                            BotFire[] all = BotFire.values();
                            BotFire cur = BotFire.byId(fire());
                            String next = all[Math.floorMod((cur == null ? 0 : cur.ordinal()) + dir, all.length)].id();
                            DirectorClient.state().addProperty("fire", next);
                            infantry("keep", next);
                        }))
                .gap()
                .section(Component.translatable(K + "strike"))
                .value(
                        Component.translatable(K + "strike.state"),
                        () -> bool(DirectorClient.state(), "strike")
                                ? Component.translatable(
                                        K + "strike.on", num(DirectorClient.state(), "strikeDelay", strikeDelay))
                                : Component.translatable(K + "strike.off"))
                .control(
                        Component.translatable(K + "strike.delay"),
                        new UIChoice(
                                () -> Component.translatable(K + "seconds", strikeDelay),
                                dir -> strikeDelay = Math.max(0, Math.min(120, strikeDelay + dir))))
                .buttons(
                        button(
                                "strike.here",
                                UIButton.Style.DARK,
                                UIIcon.FIRE_SUPPORT,
                                () -> DirectorClient.send(new DirectorPackets.Strike(true, strikeDelay))),
                        button(
                                "strike.none",
                                UIButton.Style.DARK,
                                UIIcon.CLOSE,
                                () -> DirectorClient.send(new DirectorPackets.Strike(false, strikeDelay))))
                .gap()
                .section(Component.translatable(K + "templates"))
                .buttons(
                        button(
                                "template.assault",
                                UIButton.Style.DARK,
                                UIIcon.DIRECT_COMBAT,
                                () -> DirectorClient.send(new DirectorPackets.Scene("assault", ""))),
                        button(
                                "template.column",
                                UIButton.Style.DARK,
                                UIIcon.FIRE_SUPPORT,
                                () -> DirectorClient.send(new DirectorPackets.Scene("column", ""))))
                .paragraph(() -> Component.translatable(K + "hint.templates"), () -> PWPTheme.Text.MUTED);
        layer.add(l.build(left));

        sceneName = new UITextField(Component.translatable(K + "name_hint"), 32);
        AdminForm r = new AdminForm()
                .section(Component.translatable(K + "scene"))
                .value(Component.translatable(K + "scene.current"), () -> {
                    String n = str(DirectorClient.state(), "scene");
                    return n.isEmpty() ? Component.translatable(K + "scene.unnamed") : Component.literal(n);
                })
                .value(
                        Component.translatable(K + "scene.cast"),
                        () -> bool(DirectorClient.state(), "taken")
                                ? Component.translatable(
                                        K + "scene.cast.value",
                                        num(DirectorClient.state(), "actors"),
                                        num(DirectorClient.state(), "vehicles"))
                                : Component.translatable(K + "scene.cast.none"))
                .control(Component.translatable(K + "scene.name"), sceneName)
                .buttons(button("scene.save", UIButton.Style.ACCENT, UIIcon.CHECK, () -> {
                    if (!sceneName.value().isBlank()) {
                        DirectorClient.send(new DirectorPackets.Scene("save", sceneName.value()));
                    }
                }))
                .control(
                        Component.translatable(K + "scene.pick"),
                        new UIChoice(
                                () -> listText("scenes", sceneIndex, "scene.none"),
                                dir -> sceneIndex = cycle("scenes", sceneIndex, dir)))
                .buttons(
                        button("scene.load", UIButton.Style.DARK, UIIcon.PLAY, () -> {
                            String n = listItem("scenes", sceneIndex);
                            if (n != null) DirectorClient.send(new DirectorPackets.Scene("load", n));
                        }),
                        button("scene.delete", UIButton.Style.DANGER, UIIcon.CLOSE, () -> {
                            String n = listItem("scenes", sceneIndex);
                            if (n != null) DirectorClient.send(new DirectorPackets.Scene("delete", n));
                        }))
                .buttons(button(
                        "scene.new",
                        UIButton.Style.DARK,
                        UIIcon.REPLAY,
                        () -> DirectorClient.send(new DirectorPackets.Scene("new", ""))))
                .gap()
                .paragraph(() -> Component.translatable(K + "hint.take"), () -> PWPTheme.Text.MUTED);
        layer.add(r.build(right));
    }

    private String fire() {
        return str(DirectorClient.state(), "fire", "off");
    }

    private void infantry(String goal, String fire) {
        DirectorClient.send(new DirectorPackets.Infantry(goal, fire));
    }

    // ───────────────────────────── Камера ─────────────────────────────

    private void camera(Rect left, Rect right) {
        AdminForm l = new AdminForm()
                .section(Component.translatable(K + "camera.mode"))
                .control(
                        Component.translatable(K + "camera.mode"),
                        new UIChoice(
                                () -> Component.translatable(K + "camera.mode."
                                        + DirectorCamera.mode.name().toLowerCase(Locale.ROOT)),
                                dir -> {
                                    // «за снарядом», «мимо» и «глазами дрона» — DirectorShellCamera
                                    DirectorCamera.Mode[] all = DirectorCamera.Mode.values();
                                    int i = java.util.Arrays.asList(all).indexOf(DirectorCamera.mode);
                                    DirectorCamera.mode = all[Math.floorMod(i + dir, all.length)];
                                }))
                .gap()
                .section(Component.translatable(K + "camera.path"))
                .value(
                        Component.translatable(K + "camera.keys"),
                        () -> Component.translatable(
                                K + "camera.keys.value",
                                DirectorCamera.KEYS.size(),
                                String.format(Locale.ROOT, "%.1f", DirectorCamera.pathSeconds())))
                .buttons(button("camera.add", UIButton.Style.DARK, UIIcon.MAP, DirectorCamera::addKey))
                .buttons(
                        button("camera.undo", UIButton.Style.DARK, UIIcon.BACK, DirectorCamera::undoKey),
                        button("camera.clear", UIButton.Style.DANGER, UIIcon.CLOSE, DirectorCamera.KEYS::clear))
                .control(
                        Component.translatable(K + "camera.speed"),
                        new UIChoice(
                                () -> Component.translatable(K + "bps", DirectorCamera.speed),
                                dir -> DirectorCamera.speed = Math.max(1, Math.min(60, DirectorCamera.speed + dir))))
                .control(
                        Component.translatable(K + "camera.ramp"),
                        new UIChoice(
                                () -> Component.translatable(K + "seconds", DirectorCamera.ramp),
                                dir -> DirectorCamera.ramp = Math.max(0, Math.min(10, DirectorCamera.ramp + dir))))
                .gap()
                .paragraph(() -> Component.translatable(K + "hint.camera_path"), () -> PWPTheme.Text.MUTED);
        layer.add(l.build(left));

        AdminForm r = new AdminForm()
                .section(Component.translatable(K + "camera.target"))
                .value(Component.translatable(K + "camera.target"), () -> {
                    String n = DirectorCamera.targetName();
                    return n == null ? Component.translatable(K + "camera.target.none") : Component.literal(n);
                })
                .buttons(button("camera.pick", UIButton.Style.DARK, UIIcon.SPECIALIST, () -> {
                    if (!DirectorCamera.pickTarget()) {
                        com.pwp.coreclient.ui.UIToast.showKey(
                                K + "camera.target.miss", com.pwp.coreclient.ui.UIToast.Kind.ERROR);
                    }
                }))
                .control(
                        Component.translatable(K + "camera.radius"),
                        new UIChoice(
                                () -> Component.translatable(K + "blocks", DirectorCamera.radius),
                                dir -> DirectorCamera.radius = Math.max(3, Math.min(80, DirectorCamera.radius + dir))))
                .control(
                        Component.translatable(K + "camera.orbit_speed"),
                        new UIChoice(
                                () -> Component.translatable(K + "dps", DirectorCamera.orbitSpeed),
                                dir -> DirectorCamera.orbitSpeed =
                                        Math.max(-60, Math.min(60, DirectorCamera.orbitSpeed + dir * 2))))
                .control(
                        Component.translatable(K + "camera.behind"),
                        new UIChoice(
                                () -> Component.translatable(K + "blocks", DirectorCamera.behind),
                                dir -> DirectorCamera.behind = Math.max(3, Math.min(60, DirectorCamera.behind + dir))))
                .gap()
                .control(Component.translatable(K + "camera.clean"), toggle(() -> DirectorCamera.clean, () -> {
                    DirectorCamera.clean = !DirectorCamera.clean;
                }))
                .control(
                        Component.translatable(K + "camera.with_action"),
                        toggle(() -> DirectorCamera.withAction, () -> DirectorCamera.withAction ^= true))
                .buttons(button("camera.start", UIButton.Style.ACCENT, UIIcon.PLAY, () -> {
                    onClose();
                    if (!DirectorCamera.start()) {
                        com.pwp.coreclient.ui.UIToast.showKey(
                                K + "camera.cant", com.pwp.coreclient.ui.UIToast.Kind.ERROR);
                    }
                }))
                .paragraph(
                        () -> Component.translatable(
                                K + "hint.keys",
                                KeyNames.of(DirectorClient.ACTION_KEY),
                                KeyNames.of(DirectorClient.RESET_KEY),
                                KeyNames.of(DirectorClient.CAMERA_KEY),
                                KeyNames.of(DirectorClient.SCREEN_KEY)),
                        () -> PWPTheme.Text.MUTED);
        layer.add(r.build(right));
    }

    // ───────────────────────────── Съёмка ─────────────────────────────

    private void shoot(Rect left, Rect right) {
        AdminForm l = new AdminForm()
                .section(Component.translatable(K + "time"))
                .buttons(time("dawn"), time("day"))
                .buttons(time("sunset"), time("night"))
                .gap()
                .section(Component.translatable(K + "weather"))
                .buttons(weather("clear"), weather("rain"), weather("thunder"));
        layer.add(l.build(left));
        AdminForm r = new AdminForm()
                .section(Component.translatable(K + "safety"))
                .control(
                        Component.translatable(K + "immortal"),
                        toggle(
                                () -> bool(DirectorClient.state(), "immortal"),
                                () -> env(
                                        "",
                                        "",
                                        !bool(DirectorClient.state(), "immortal"),
                                        bool(DirectorClient.state(), "armor"))))
                .control(
                        Component.translatable(K + "armor"),
                        toggle(
                                () -> bool(DirectorClient.state(), "armor"),
                                () -> env(
                                        "",
                                        "",
                                        bool(DirectorClient.state(), "immortal"),
                                        !bool(DirectorClient.state(), "armor"))))
                .gap()
                .buttons(button(
                        "end",
                        UIButton.Style.DANGER,
                        UIIcon.QUIT,
                        () -> DirectorClient.send(new DirectorPackets.Take("end"))))
                .paragraph(() -> Component.translatable(K + "hint.shoot"), () -> PWPTheme.Text.MUTED);
        layer.add(r.build(right));
    }

    private UIButton time(String id) {
        boolean on = id.equals(str(DirectorClient.state(), "time"));
        return button("time." + id, on ? UIButton.Style.ACCENT : UIButton.Style.DARK, null, () -> env(id, "", null))
                .selected(on);
    }

    private UIButton weather(String id) {
        boolean on = id.equals(str(DirectorClient.state(), "weather"));
        return button("weather." + id, on ? UIButton.Style.ACCENT : UIButton.Style.DARK, null, () -> env("", id, null))
                .selected(on);
    }

    /** Время или погода; бессмертие и броня — как есть. */
    private void env(String time, String weather, Boolean keep) {
        env(time, weather, bool(DirectorClient.state(), "immortal"), bool(DirectorClient.state(), "armor"));
    }

    private void env(String time, String weather, boolean immortal, boolean armor) {
        if (!time.isEmpty()) DirectorClient.state().addProperty("time", time);
        if (!weather.isEmpty()) DirectorClient.state().addProperty("weather", weather);
        DirectorClient.state().addProperty("immortal", immortal);
        DirectorClient.state().addProperty("armor", armor);
        DirectorClient.send(new DirectorPackets.Env(time, weather, immortal, armor));
        rebuildWidgets();
    }

    // ───────────────────────────── полоса дубля ─────────────────────────────

    private void takeBar(Rect bar) {
        UIButton remember = button(
                "take.remember",
                UIButton.Style.DARK,
                UIIcon.CHECK,
                () -> DirectorClient.send(new DirectorPackets.Take("remember")));
        UIButton action = new UIButton(Component.translatable(K + "take.action"), () -> {
                    DirectorClient.action();
                    if (DirectorCamera.withAction) onClose();
                })
                .style(UIButton.Style.DANGER)
                .icon(UIIcon.PLAY);
        UIButton cut = button("take.cut", UIButton.Style.DARK, UIIcon.CLOSE, () -> {
            DirectorCamera.stop();
            DirectorClient.send(new DirectorPackets.Take("cut"));
        });
        UIButton reset = button("take.reset", UIButton.Style.ACCENT, UIIcon.REPLAY, DirectorClient::reset);
        UIButton[] all = {remember, action, cut, reset};
        // кнопки — по подписи; не влезают со статусом (≥ 90) — иконки остаются только у «Мотор!», дальше — сжатие
        int statusMin = 90;
        int[] w = widths(all);
        if (sum(w) + statusMin > bar.w()) {
            remember.icon(null);
            cut.icon(null);
            reset.icon(null);
            w = widths(all);
        }
        int room = bar.w() - statusMin - Spacing.SM * all.length;
        int need = sum(w) - Spacing.SM * all.length;
        if (need > room) for (int i = 0; i < w.length; i++) w[i] = w[i] * room / need;
        Rect[] r = Flow.row(bar, Spacing.SM, Flow.Justify.START, Flow.flex(1), w[0], w[1], w[2], w[3]);
        statusBox = r[0];
        for (int i = 0; i < all.length; i++) add(all[i], r[i + 1]);
    }

    private static int[] widths(UIButton[] buttons) {
        int[] w = new int[buttons.length];
        for (int i = 0; i < w.length; i++) w[i] = buttons[i].preferredWidth() + Spacing.SM;
        w[1] = Math.max(w[1], Spacing.BUTTON_WIDTH);
        return w;
    }

    private static int sum(int[] w) {
        int t = 0;
        for (int v : w) t += v;
        return t;
    }

    /** Слева в полосе: «● ЗАПИСЬ 0:12» (точка мигает) или «Сцена · N ботов, M машин». */
    private void drawStatus(GuiGraphics g) {
        Font font = Minecraft.getInstance().font;
        JsonObject s = DirectorClient.state();
        int y = statusBox.y() + (statusBox.h() - font.lineHeight) / 2 + 1;
        int x = statusBox.x() + Spacing.XS;
        if (bool(s, "rolling")) {
            boolean on = (Util.getMillis() / 500) % 2 == 0;
            int dot = on ? 0xFFFF3B3B : 0x66FF3B3B;
            int cy = statusBox.y() + statusBox.h() / 2;
            g.fill(x, cy - 3, x + 6, cy + 3, dot);
            long sec = num(s, "rollSec");
            Component rec = Component.translatable(K + "take.rec", com.pwp.api.util.TimeFmt.mss(sec));
            UIDraw.text(g, font, rec, x + 10, y, 0xFFFF6B6B, false);
            return;
        }
        String n = str(s, "scene");
        int maxW = statusBox.w() - Spacing.SM;
        if (!bool(s, "taken")) {
            Component text = Component.translatable(K + "take.not_taken");
            UIDraw.text(g, font, UIDraw.ellipsize(font, text, maxW), x, y, PWPTheme.Text.MUTED, false);
            return;
        }
        // сцена — сверху, состав — снизу: имя не режется ради чисел
        Component name = n.isEmpty() ? Component.translatable(K + "scene.unnamed") : Component.literal(n);
        Component cast = Component.translatable(K + "take.ready", num(s, "actors"), num(s, "vehicles"));
        int top = statusBox.y() + (statusBox.h() - font.lineHeight * 2 - 1) / 2 + 1;
        UIDraw.text(g, font, UIDraw.ellipsize(font, name, maxW), x, top, PWPTheme.Text.BODY, false);
        UIDraw.text(
                g, font, UIDraw.ellipsize(font, cast, maxW), x, top + font.lineHeight + 1, PWPTheme.Text.MUTED, false);
    }

    // ───────────────────────────── общее ─────────────────────────────

    private UIButton button(String id, UIButton.Style style, UIIcon icon, Runnable action) {
        UIButton b = new UIButton(Component.translatable(K + id), action).style(style);
        return icon == null ? b : b.icon(icon);
    }

    private static UIChoice toggle(Supplier<Boolean> on, Runnable flip) {
        return new UIChoice(
                () -> Component.translatable(on.get() ? "pwpwarfare.bots.on" : "pwpwarfare.bots.off"), d -> flip.run());
    }

    private void add(UIButton b, Rect r) {
        b.setBounds(r);
        layer.add(b);
    }

    private Component listText(String key, int index, String none) {
        String n = listItem(key, index);
        return n == null ? Component.translatable(K + none) : Component.literal(n);
    }

    private String listItem(String key, int index) {
        JsonArray a = arr(DirectorClient.state(), key);
        return a.isEmpty() ? null : a.get(Math.floorMod(index, a.size())).getAsString();
    }

    private int cycle(String key, int index, int dir) {
        int size = arr(DirectorClient.state(), key).size();
        return size == 0 ? 0 : Math.floorMod(index + dir, size);
    }

    private static JsonArray arr(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonArray() ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static JsonObject obj(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : new JsonObject();
    }

    private static String str(JsonObject o, String key) {
        return str(o, key, "");
    }

    private static String str(JsonObject o, String key, String def) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive()
                ? o.get(key).getAsString()
                : def;
    }

    private static int num(JsonObject o, String key) {
        return num(o, key, 0);
    }

    private static int num(JsonObject o, String key, int def) {
        try {
            return o != null && o.has(key) ? o.get(key).getAsInt() : def;
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static boolean bool(JsonObject o, String key) {
        return o != null
                && o.has(key)
                && o.get(key).isJsonPrimitive()
                && o.get(key).getAsBoolean();
    }

    @Override
    public void tick() {
        UITextField.tickFocused();
        if (++ticks % POLL_TICKS == 0) DirectorClient.request();
        if (seen != DirectorClient.version()) {
            seen = DirectorClient.version();
            if (bots != null) bots.setItems(botItems());
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        UIDraw.glass(g, panel, 1F, false);
        UIDraw.glass(g, statusBox, 1F, false);
        drawStatus(g);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Esc — до поля ввода
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (UITextField.hasFocus()) UITextField.clearFocus();
            else onClose();
            return true;
        }
        if (UITextField.hasFocus() && UITextField.keyPressedFocused(keyCode, scanCode, modifiers)) return true;
        if (DirectorClient.SCREEN_KEY.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        if (layer.keyPressed(keyCode, scanCode, modifiers)) return true;
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return UITextField.charTypedFocused(c, modifiers) || super.charTyped(c, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        UITextField.clearFocus();
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (layer.mouseDragged(mx, my, button, dx, dy)) return true;
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        UITextField.clearFocus();
        Minecraft.getInstance().setScreen(parent);
    }
}
