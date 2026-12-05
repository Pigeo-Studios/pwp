package com.pwp.coreclient.admin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.config.LobbySettings;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIModal;
import com.pwp.coreclient.ui.UIToggle;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Вкладка «Лобби» (только на лобби-сервере, раздел {@code lobby}). Сверху крупно — что сейчас (ожидание, голосование
 * с таймером, матч) и плитки: игроки против минимума, матчи против лимита, подготовка матч-сервера. Под ней одна
 * главная кнопка по состоянию: «Начать голосование» (ожидание) или «Остановить голосование» (идёт; с подтверждением);
 * во время матча старт недоступен с объяснением. Ниже — настройки (автостарт, минимум игроков, лимит матчей) с явными
 * шагами; «Применить» — до рестарта лобби, «Сохранить навсегда» (OWNER) — в {@code config/pwp-server.json}. Данные —
 * тип {@code adminLobby} (регистрирует pwp-lobby), права проверяет сервер.
 *
 * <p>UI живёт в core-client (как и {@code PWPLobbyScreen}): pwp-lobby — серверный мод.
 */
@OnlyIn(Dist.CLIENT)
public class LobbyAdminTab implements AdminTab {
    private static final Logger LOG = LoggerFactory.getLogger(LobbyAdminTab.class);
    public static final String TYPE = "adminLobby";
    /** Опрос раз в секунду. */
    private static final int POLL_TICKS = 20;

    private JsonObject data;
    private LobbySettings pending;
    private boolean dirty;
    private int ticks;
    private AdminBackend backend;
    /** Подписи, стиль и доступность кнопок по данным — каждый кадр. */
    private final List<Runnable> live = new ArrayList<>();

    /** Фикстура тест-стенда. */
    public static JsonObject fixture(boolean empty) {
        JsonObject o = new JsonObject();
        o.addProperty("phase", empty ? "idle" : "map_vote");
        o.addProperty("remaining", empty ? 0 : 42);
        o.addProperty("lobbyPlayers", empty ? 0 : 7);
        o.addProperty("activeMatches", empty ? 0 : 1);
        o.add("settings", (empty ? LobbySettings.DEFAULT : new LobbySettings(true, 2, 6)).toJson());
        o.addProperty("persisted", true);
        o.addProperty("prepState", empty ? 0 : LobbyStatePacket.PREP_PREPARING);
        o.addProperty("prepPercent", empty ? 0 : 40);
        o.addProperty("prepError", "");
        // слои — для галереи /pwpui (вид раздела «Слои» без сервера)
        JsonObject layers = new JsonObject();
        layers.addProperty("vote", true);
        layers.addProperty("next", empty ? "" : "takmachka_aas_night");
        com.google.gson.JsonArray list = new com.google.gson.JsonArray();
        String[][] rows = {
            {"takmachka_aas_v1", "aas", "day", "clear", "0", "none", "0", ""},
            {"takmachka_raas_dawn", "raas", "dawn", "fog", "160", "none", "0", ""},
            {"takmachka_aas_night", "aas", "night", "clear", "0", "all", "16", ""},
            {"takmachka_micro_fog", "micro", "day", "fog", "80", "none", "0", ""},
            {"takmachka_aas_halloween", "aas", "night", "fog", "112", "leaders", "0", "halloween"}
        };
        for (int i = 0; i < rows.length; i++) {
            String[] r = rows[i];
            JsonObject l = new JsonObject();
            l.addProperty("id", r[0]);
            l.addProperty("map", "takmachka");
            l.addProperty("mode", r[1]);
            l.addProperty("time", r[2]);
            l.addProperty("weather", r[3]);
            l.addProperty("fog", Integer.parseInt(r[4]));
            l.addProperty("nvg", r[5]);
            l.addProperty("minPlayers", Integer.parseInt(r[6]));
            l.addProperty("maxPlayers", 0);
            l.addProperty("event", r[7]);
            l.addProperty("inPool", i != 3);
            list.add(l);
        }
        layers.add("list", list);
        o.add("layers", layers);
        return o;
    }

    /** OWNER: доступна запись настроек в файл «навсегда». */
    private final boolean owner;

    /** @param preset данные фикстуры (тест-стенд) или null — ждать сервер */
    public LobbyAdminTab(boolean owner, JsonObject preset) {
        this.owner = owner;
        if (preset != null) accept(preset);
    }

    @Override
    public void onShown() {
        ticks = POLL_TICKS;
    }

    @Override
    public void tick() {
        if (backend == null || backend.preview()) return;
        if (++ticks >= POLL_TICKS) {
            ticks = 0;
            backend.request(TYPE, "");
        }
    }

    @Override
    public void onData(String type, String json) {
        if (!TYPE.equals(type)) return;
        try {
            accept(JsonParser.parseString(json).getAsJsonObject());
        } catch (JsonParseException | IllegalStateException e) {
            LOG.warn("LobbyAdminTab: битый ответ {}", TYPE, e);
        }
    }

    private void accept(JsonObject o) {
        if (o.has("error")) return;
        int before = layers().size();
        data = o;
        if (!dirty) pending = serverSettings();
        // набор слоёв изменился (первые данные, правка map_config) — пересобрать строки
        if (host != null && layers().size() != before) host.relayout();
    }

    // ---------------------------------------------------------------- слои

    private Host host;

    private JsonObject layerData() {
        return data != null && data.has("layers") && data.get("layers").isJsonObject()
                ? data.getAsJsonObject("layers")
                : new JsonObject();
    }

    private List<JsonObject> layers() {
        List<JsonObject> out = new ArrayList<>();
        JsonObject d = layerData();
        if (d.has("list") && d.get("list").isJsonArray()) {
            for (var e : d.getAsJsonArray("list")) if (e.isJsonObject()) out.add(e.getAsJsonObject());
        }
        return out;
    }

    private static String s(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int n(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
    }

    private boolean layerVote() {
        JsonObject d = layerData();
        return !d.has("vote") || d.get("vote").getAsBoolean();
    }

    private String nextLayer() {
        return s(layerData(), "next");
    }

    private void sendLayer(Host h, String op, String id) {
        h.backend()
                .perform(
                        AdminAction.LOBBY_LAYER + "." + op,
                        () -> PacketHandler.INSTANCE.sendToServer(new AdminAction.LobbyLayer(op, id)));
    }

    /** «Такмачка · RAAS · Ночь, туман» по строке слоя. */
    private static Component layerName(JsonObject l) {
        String map = s(l, "map");
        Component mapName = Component.translatableWithFallback(
                "gui.pwpwarfare.map.name." + map,
                map.isEmpty() ? "—" : Character.toUpperCase(map.charAt(0)) + map.substring(1));
        return com.pwp.coreclient.lobby.LayerText.name(mapName, s(l, "mode"), s(l, "time"), s(l, "weather"));
    }

    /** Строка слоя: значки неба, имя, условия и рамки онлайна; выключенный из пула — приглушён. */
    private void drawLayer(GuiGraphics g, Rect b, int index) {
        List<JsonObject> list = layers();
        if (index >= list.size()) return;
        JsonObject l = list.get(index);
        Font font = Minecraft.getInstance().font;
        boolean in = !l.has("inPool") || l.get("inPool").getAsBoolean();
        boolean next = s(l, "id").equals(nextLayer());
        UIDraw.rect(g, b, Styles.Control.BG);
        UIDraw.outline(g, b, next ? Colors.ACCENT : Styles.Control.BORDER);
        int icon = Math.min(Spacing.ICON_SIZE, b.h() - 4);
        int x = b.x() + Spacing.XS;
        int iy = b.y() + (b.h() - icon) / 2;
        String time = s(l, "time"), weather = s(l, "weather");
        UIDraw.icon(
                g,
                com.pwp.coreclient.lobby.LayerText.timeIcon(time),
                x,
                iy,
                icon,
                in ? com.pwp.coreclient.lobby.LayerText.timeColor(time) : PWPTheme.Text.MUTED);
        x += icon + 2;
        UIIcon wi = com.pwp.coreclient.lobby.LayerText.weatherIcon(weather);
        if (wi != null) UIDraw.icon(g, wi, x, iy, icon, in ? 0xFFD6DEE8 : PWPTheme.Text.MUTED);
        x += icon + Spacing.SM;
        int w = b.right() - Spacing.XS - x;
        Component name = layerName(l);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, name, w),
                x,
                b.y() + 3,
                in ? PWPTheme.Text.HEADING : PWPTheme.Text.MUTED,
                false);
        var info = Component.empty()
                .append(com.pwp.coreclient.lobby.LayerText.conditions(time, weather, n(l, "fog"), s(l, "nvg")));
        int min = n(l, "minPlayers"), max = n(l, "maxPlayers");
        if (min > 0 || max > 0) {
            info.append(" · ")
                    .append(Component.translatable(
                            "pwp_core.admin.layers.online", min > 0 ? min : 1, max > 0 ? String.valueOf(max) : "∞"));
        }
        if (!s(l, "event").isEmpty()) {
            info.append(" · ").append(Component.translatable("pwp_core.admin.layers.event", s(l, "event")));
        }
        info.append(" · ").append(Component.literal(s(l, "id")));
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, info, w),
                x,
                b.y() + 3 + font.lineHeight + 1,
                PWPTheme.Text.MUTED,
                false);
    }

    private Component layerHint() {
        String next = nextLayer();
        if (!next.isEmpty()) {
            for (JsonObject l : layers()) {
                if (s(l, "id").equals(next))
                    return Component.translatable("pwp_core.admin.layers.next_is", layerName(l));
            }
            return Component.translatable("pwp_core.admin.layers.next_is", next);
        }
        return Component.translatable(
                layerVote() ? "pwp_core.admin.layers.mode.vote" : "pwp_core.admin.layers.mode.rotation");
    }

    /** Настройки, которые сейчас действуют на сервере (до прихода данных — по умолчанию). */
    private LobbySettings serverSettings() {
        if (data != null && data.has("settings") && data.get("settings").isJsonObject()) {
            return LobbySettings.fromJson(data.getAsJsonObject("settings"), new ArrayList<>());
        }
        return LobbySettings.DEFAULT;
    }

    // ---------------------------------------------------------------- состояние

    private enum Phase {
        UNKNOWN,
        IDLE,
        VOTE,
        MATCH
    }

    private String phaseId() {
        return data == null ? "unknown" : str("phase", "unknown");
    }

    private Phase phase() {
        return switch (phaseId()) {
            case "idle" -> Phase.IDLE;
            case "map_vote", "mode_vote", "faction_vote" -> Phase.VOTE;
            case "match" -> Phase.MATCH;
            default -> Phase.UNKNOWN;
        };
    }

    private int num(String key) {
        return data != null && data.has(key) && data.get(key).isJsonPrimitive()
                ? data.get(key).getAsInt()
                : 0;
    }

    private String str(String key, String fallback) {
        if (data == null || !data.has(key) || data.get(key).isJsonNull()) return fallback;
        return data.get(key).getAsString();
    }

    private boolean persisted() {
        return data == null || !data.has("persisted") || data.get("persisted").getAsBoolean();
    }

    // ---------------------------------------------------------------- раскладка

    @Override
    public void init(Host host, Rect area) {
        this.host = host;
        backend = host.backend();
        live.clear();
        if (pending == null) pending = serverSettings();
        Font font = Minecraft.getInstance().font;
        int heroH = Spacing.SM
                + font.lineHeight * 2
                + Spacing.SM
                + font.lineHeight * 2
                + PWPTheme.Text.LINE_GAP
                + Spacing.SM;

        // одна главная кнопка по состоянию: старт или стоп, не рядом друг с другом
        UIButton main = new UIButton(Component.empty(), () -> onMain(host));
        live.add(() -> {
            boolean vote = phase() == Phase.VOTE;
            main.label(Component.translatable(
                            vote ? "pwp_core.admin.lobby.stop_vote" : "pwp_core.admin.lobby.start_vote"))
                    .style(vote ? UIButton.Style.DANGER : UIButton.Style.ACCENT)
                    .icon(vote ? UIIcon.CLOSE : UIIcon.PLAY);
            main.setEnabled(vote || phase() == Phase.IDLE);
        });

        UIButton apply = new UIButton(Component.translatable("pwp_core.admin.lobby.apply"), () -> send(host, false))
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        apply.tooltip(UITooltip.Content.of(Component.translatable("pwp_core.admin.lobby.apply.tip")));
        UIButton revert = new UIButton(Component.translatable("pwp_core.admin.lobby.revert"), () -> {
                    pending = serverSettings();
                    dirty = false;
                })
                .style(UIButton.Style.DARK)
                .icon(UIIcon.REPLAY);
        UIButton save = new UIButton(Component.translatable("pwp_core.admin.lobby.save"), () -> send(host, true))
                .style(UIButton.Style.DARK)
                .icon(UIIcon.CHECK);
        save.tooltip(UITooltip.Content.of(
                Component.translatable(owner ? "pwp_core.admin.lobby.save.tip" : "pwp_core.admin.owner_only")));
        live.add(() -> {
            apply.setEnabled(dirty);
            revert.setEnabled(dirty);
            save.setEnabled(owner && (dirty || !persisted()));
        });

        AdminForm f = new AdminForm()
                .draw(heroH, this::drawHero)
                .gap()
                .widget(Spacing.BUTTON_HEIGHT, main)
                .text(this::mainHint, () -> phase() == Phase.MATCH ? PWPTheme.Text.ACCENT : PWPTheme.Text.MUTED)
                .gap()
                .section(Component.translatable("pwp_core.admin.lobby.settings"))
                .control(
                        Component.translatable("pwp_core.admin.lobby.autostart"),
                        new UIToggle(
                                () -> pending.autostart(), () -> edit(pending.withAutostart(!pending.autostart()))))
                .text(
                        () -> Component.translatable(
                                pending.autostart()
                                        ? "pwp_core.admin.lobby.autostart.on"
                                        : "pwp_core.admin.lobby.autostart.off",
                                pending.minPlayers()),
                        () -> PWPTheme.Text.MUTED)
                .control(
                        Component.translatable("pwp_core.admin.lobby.min_players"),
                        new AdminStepper(
                                () -> pending.minPlayers(),
                                d -> edit(pending.withMinPlayers(pending.minPlayers() + d)),
                                10,
                                1))
                .control(
                        Component.translatable("pwp_core.admin.lobby.max_matches"),
                        new AdminStepper(
                                () -> pending.maxMatches(),
                                d -> edit(pending.withMaxMatches(pending.maxMatches() + d)),
                                1))
                .text(this::settingsState, () -> dirty ? PWPTheme.Text.ACCENT : PWPTheme.Text.MUTED)
                .buttons(apply, revert, save);
        addLayers(f, host, font);
        host.add(f.build(area));
    }

    /**
     * Раздел «Слои»: голосование ↔ ротация, «следующий слой» и по каждому слою — значки неба, имя, условия; кнопки «В
     * пуле», «Следующим», «Запустить сейчас» (с подтверждением). Действия — {@link AdminAction.LobbyLayer}, аудит на
     * сервере.
     */
    private void addLayers(AdminForm f, Host host, Font font) {
        UIButton clearNext = new UIButton(
                        Component.translatable("pwp_core.admin.layers.clear_next"),
                        () -> sendLayer(host, "clear_next", ""))
                .style(UIButton.Style.DARK)
                .icon(UIIcon.CLOSE);
        live.add(() -> clearNext.setEnabled(!nextLayer().isEmpty()));
        f.gap()
                .section(Component.translatable("pwp_core.admin.layers.title"))
                .control(
                        Component.translatable("pwp_core.admin.layers.vote"),
                        new UIToggle(this::layerVote, () -> sendLayer(host, "toggle_vote", "")))
                .text(this::layerHint, () -> nextLayer().isEmpty() ? PWPTheme.Text.MUTED : PWPTheme.Text.ACCENT)
                .buttons(clearNext);
        List<JsonObject> list = layers();
        if (list.isEmpty()) {
            f.text(() -> Component.translatable("pwp_core.admin.layers.none"), () -> PWPTheme.Text.MUTED);
            return;
        }
        int rowH = font.lineHeight * 2 + 8;
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final String id = s(list.get(i), "id");
            UIButton pool = new UIButton(Component.empty(), () -> sendLayer(host, "toggle_pool", id));
            UIButton next = new UIButton(
                            Component.translatable("pwp_core.admin.layers.set_next"), () -> sendLayer(host, "next", id))
                    .style(UIButton.Style.DARK)
                    .icon(UIIcon.REPLAY);
            UIButton start = new UIButton(Component.translatable("pwp_core.admin.layers.start"), () -> {
                        Component title = Component.translatable("pwp_core.admin.layers.start");
                        host.showModal(new UIModal(
                                        title,
                                        Component.translatable(
                                                "pwp_core.admin.layers.start.confirm", layerName(layers().get(idx))))
                                .button(Component.translatable("pwp_core.ui.cancel"), UIButton.Style.DARK, null)
                                .button(title, UIButton.Style.ACCENT, () -> sendLayer(host, "start", id)));
                    })
                    .style(UIButton.Style.DARK)
                    .icon(UIIcon.PLAY);
            live.add(() -> {
                List<JsonObject> now = layers();
                boolean in = idx < now.size()
                        && (!now.get(idx).has("inPool")
                                || now.get(idx).get("inPool").getAsBoolean());
                pool.label(Component.translatable(
                                in ? "pwp_core.admin.layers.in_pool" : "pwp_core.admin.layers.not_in_pool"))
                        .style(in ? UIButton.Style.ACCENT : UIButton.Style.DARK)
                        .icon(in ? UIIcon.CHECK : UIIcon.CLOSE);
                next.setEnabled(!id.equals(nextLayer()));
                start.setEnabled(phase() == Phase.IDLE || phase() == Phase.VOTE);
            });
            f.draw(rowH, (g, b) -> drawLayer(g, b, idx)).buttons(pool, next, start);
        }
    }

    @Override
    public void render(GuiGraphics g, Font font, Rect area, int mouseX, int mouseY, float partialTick) {
        for (Runnable r : live) r.run();
    }

    /** Старт — сразу; стоп — после подтверждения (голоса игроков пропадут). Состояние — на момент клика. */
    private void onMain(Host host) {
        Phase p = phase();
        if (p == Phase.IDLE) {
            host.backend()
                    .perform(
                            AdminAction.LOBBY_START_VOTE,
                            () -> PacketHandler.INSTANCE.sendToServer(new AdminAction.LobbyStartVote()));
        } else if (p == Phase.VOTE) {
            Component title = Component.translatable("pwp_core.admin.lobby.stop_vote");
            host.showModal(new UIModal(title, Component.translatable("pwp_core.admin.lobby.stop_vote.confirm"))
                    .button(Component.translatable("pwp_core.ui.cancel"), UIButton.Style.DARK, null)
                    .button(title, UIButton.Style.DANGER, () -> host.backend()
                            .perform(
                                    AdminAction.LOBBY_STOP_VOTE,
                                    () -> PacketHandler.INSTANCE.sendToServer(new AdminAction.LobbyStopVote()))));
        }
    }

    private void send(Host host, boolean persist) {
        LobbySettings s = pending;
        host.backend()
                .perform(
                        AdminAction.LOBBY_SAVE_SETTINGS,
                        () -> PacketHandler.INSTANCE.sendToServer(new AdminAction.LobbySaveSettings(
                                s.autostart(), s.maxMatches(), s.minPlayers(), persist)));
        dirty = false;
    }

    private void edit(LobbySettings s) {
        pending = s;
        dirty = !s.equals(serverSettings());
    }

    // ---------------------------------------------------------------- тексты

    /** Что будет / почему кнопка недоступна. */
    private Component mainHint() {
        return switch (phase()) {
            case UNKNOWN -> Component.translatable("pwp_core.admin.lobby.phase.unknown");
            case VOTE -> Component.translatable("pwp_core.admin.lobby.hint.vote");
            case MATCH -> Component.translatable("pwp_core.admin.lobby.hint.match");
            case IDLE -> serverSettings().autostart()
                    ? Component.translatable(
                            "pwp_core.admin.lobby.hint.idle_auto",
                            num("lobbyPlayers"),
                            serverSettings().minPlayers())
                    : Component.translatable("pwp_core.admin.lobby.hint.idle_manual");
        };
    }

    private Component settingsState() {
        return Component.translatable(
                dirty
                        ? "pwp_core.admin.lobby.unsaved"
                        : persisted() ? "pwp_core.admin.lobby.saved_hint" : "pwp_core.admin.lobby.not_persisted");
    }

    /** Предпрогрев матч-сервера: тот же текст, что в HUD лобби (причина сбоя — переведённый ключ). */
    private Component prepText() {
        if (data == null || !data.has("prepState")) return Component.translatable("pwp_core.admin.lobby.prep.none");
        Component line =
                com.pwp.coreclient.lobby.LobbyHud.prepLine(num("prepState"), num("prepPercent"), str("prepError", ""));
        return line == null ? Component.translatable("pwp_core.admin.lobby.prep.none") : line;
    }

    // ---------------------------------------------------------------- сводка

    /** Крупно фаза (+ таймер голосования), ниже три плитки: игроки, матчи, сервер матча. */
    private void drawHero(GuiGraphics g, Rect b) {
        Font font = Minecraft.getInstance().font;
        Phase p = phase();
        int color =
                switch (p) {
                    case VOTE -> PWPTheme.Text.ACCENT;
                    case MATCH -> Colors.SUCCESS_LIGHT;
                    case IDLE -> PWPTheme.Text.HEADING;
                    case UNKNOWN -> PWPTheme.Text.MUTED;
                };
        UIDraw.rect(g, b, Styles.Control.BG);
        UIDraw.outline(g, b, Styles.Control.BORDER);
        g.fill(b.x(), b.y(), b.x() + 3, b.bottom(), p == Phase.UNKNOWN ? Colors.BORDER_LIGHT : color);
        int x = b.x() + 3 + Spacing.SM;
        int w = b.right() - Spacing.SM - x;
        int y = b.y() + Spacing.SM;

        Component phase = Component.translatable("pwp_core.admin.lobby.phase." + phaseId());
        int remaining = num("remaining");
        Component timer =
                remaining > 0 ? Component.literal(String.format("%d:%02d", remaining / 60, remaining % 60)) : null;
        int timerW = timer == null ? 0 : font.width(timer);
        // крупно, если влезает; иначе обычным размером
        int scale = font.width(phase) * 2 + timerW * 2 + Spacing.MD <= w ? 2 : 1;
        int textY = y + (font.lineHeight * 2 - font.lineHeight * scale) / 2;
        if (timer != null) {
            UIDraw.textScaled(g, font, timer, b.right() - Spacing.SM - timerW * scale, textY, scale, color, true);
        }
        Component shown = UIDraw.ellipsize(font, phase, (w - timerW * scale - Spacing.MD) / scale);
        UIDraw.textScaled(g, font, shown, x, textY, scale, color, true);
        y += font.lineHeight * 2 + Spacing.SM;

        // плитки
        int gap = Spacing.SM;
        int tw = (w - 2 * gap) / 3;
        int players = num("lobbyPlayers");
        int min = serverSettings().minPlayers();
        int matches = num("activeMatches");
        int max = serverSettings().maxMatches();
        boolean failed = num("prepState") == LobbyStatePacket.PREP_FAILED;
        tile(
                g,
                font,
                Rect.of(x, y, tw, font.lineHeight * 2 + PWPTheme.Text.LINE_GAP),
                Component.translatable("pwp_core.admin.lobby.players"),
                data == null
                        ? Component.literal("—")
                        : Component.translatable("pwp_core.admin.lobby.players.value", players, min),
                data == null ? PWPTheme.Text.MUTED : players >= min ? Colors.SUCCESS_LIGHT : PWPTheme.Text.ACCENT);
        tile(
                g,
                font,
                Rect.of(x + tw + gap, y, tw, font.lineHeight * 2 + PWPTheme.Text.LINE_GAP),
                Component.translatable("pwp_core.admin.lobby.matches"),
                data == null
                        ? Component.literal("—")
                        : Component.translatable("pwp_core.admin.lobby.matches.value", matches, max),
                data != null && matches >= max ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY);
        tile(
                g,
                font,
                Rect.of(x + 2 * (tw + gap), y, w - 2 * (tw + gap), font.lineHeight * 2 + PWPTheme.Text.LINE_GAP),
                Component.translatable("pwp_core.admin.lobby.prep"),
                prepText(),
                failed ? PWPTheme.Text.DANGER : PWPTheme.Text.BODY);
    }

    private static void tile(GuiGraphics g, Font font, Rect r, Component label, Component value, int color) {
        UIDraw.text(g, font, UIDraw.ellipsize(font, label, r.w()), r.x(), r.y(), PWPTheme.Text.MUTED, false);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, value, r.w()),
                r.x(),
                r.y() + font.lineHeight + PWPTheme.Text.LINE_GAP,
                color,
                false);
    }
}
