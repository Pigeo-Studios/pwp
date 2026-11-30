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
        data = o;
        if (!dirty) pending = serverSettings();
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
        host.add(f.build(area));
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
