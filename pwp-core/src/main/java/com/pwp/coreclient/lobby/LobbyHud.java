package com.pwp.coreclient.lobby;

import com.mojang.blaze3d.platform.InputConstants;
import com.pwp.coreclient.gui.screens.PWPLobbyScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.LobbyStatePacket;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIToast;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import org.lwjgl.glfw.GLFW;

/**
 * Лобби на клиенте: клавиша «Меню лобби», подсказка в HUD с реально забинженной клавишей,
 * тост + автооткрытие при старте голосования, признак «мы на лобби-сервере» (для кнопки в
 * меню паузы). Всё состояние — только из {@link LobbyStatePacket} (сервер шлёт его раз в
 * секунду): «на лобби» = пакет приходил недавно; при отключении сбрасывается.
 */
@OnlyIn(Dist.CLIENT)
public final class LobbyHud {
    /**
     * Дефолт J — общая с меню техники pwp-game ({@code VEHICLE_MENU_KEY}): в лобби меню техники открывается только в
     * машине или глядя на неё (танкодром), иначе — меню лобби; в матче меню лобби нет. Свой {@code KeyConflictContext}
     * подсветку в «Управлении» не снял бы: Forge 47.3.0 {@code KeyMapping.same} при разных контекстах сравнивает
     * клавишу.
     */
    public static final KeyMapping LOBBY_KEY = new KeyMapping(
            "key.pwp_core.lobby_menu",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_J,
            "key.categories.pwp");

    /** Пакет лобби старше этого — считаем, что мы уже не на лобби-сервере. */
    private static final long LOBBY_STALE_MS = 5000L;

    private static final long TOAST_MS = 6000L;

    private static LobbyStatePacket last;
    private static long lastAt;
    private static int prevPhase = -1;
    /** «Игрок на стрельбище лобби» (ставит pwp-game по раскладке LobbyRange); нет — все в хабе. */
    private static volatile java.util.function.BooleanSupplier rangeCheck = () -> false;

    private LobbyHud() {}

    public static void init(IEventBus modBus) {
        modBus.addListener(LobbyHud::onRegisterKeys);
        modBus.addListener(LobbyHud::onRegisterOverlays);
        MinecraftForge.EVENT_BUS.addListener(LobbyHud::onClientTick);
        MinecraftForge.EVENT_BUS.addListener(LobbyHud::onScreenRenderPost);
        MinecraftForge.EVENT_BUS.addListener(LobbyHud::onLoggingOut);
    }

    private static void onRegisterKeys(RegisterKeyMappingsEvent e) {
        e.register(LOBBY_KEY);
    }

    private static void onRegisterOverlays(RegisterGuiOverlaysEvent e) {
        e.registerAboveAll("pwp_lobby_hint", (gui, g, pt, w, h) -> renderHud(g, w));
    }

    /** Проверка «на стрельбище» (pwp-game): такому игроку меню само не открывается ({@code LobbyQuiet}). */
    public static void setRangeCheck(java.util.function.BooleanSupplier check) {
        rangeCheck = check == null ? () -> false : check;
    }

    /** Мы на лобби и стоим на стрельбище (пехота, танкодром). */
    public static boolean atRange() {
        try {
            return isOnLobby() && rangeCheck.getAsBoolean();
        } catch (RuntimeException e) {
            com.pwp.api.util.LogOnce.warn(LOG, "LobbyHud:range", "Проверка «на стрельбище» упала", e);
            return false;
        }
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(LobbyHud.class);

    /** Приём состояния лобби (главный поток): тост/автооткрытие при старте голосования. */
    public static void onState(LobbyStatePacket pkt) {
        boolean voteStarted = prevPhase != -1 && isVotePhase(pkt.phase) && !isVotePhase(prevPhase);
        boolean matchStarted = prevPhase != -1
                && pkt.phase == LobbyStatePacket.PHASE_MATCH_PLAYING
                && prevPhase != LobbyStatePacket.PHASE_MATCH_PLAYING;
        prevPhase = pkt.phase;
        last = pkt;
        lastAt = System.currentTimeMillis();
        PWPLobbyScreen.updateLobbyState(pkt);
        if (voteStarted) {
            UIToast.show(
                    "lobby_vote_started",
                    Component.translatable("pwp_core.lobby.hint.vote_started", keyName()),
                    UIToast.Kind.INFO,
                    TOAST_MS);
            // автооткрытие — только если игрок не в другом экране (чат, инвентарь, пауза…) и не стреляет на стрельбище
            if (Minecraft.getInstance().screen == null && com.pwp.api.lobby.LobbyQuiet.autoOpen(atRange()))
                PWPLobbyScreen.openManually(pkt);
        }
        // со стрельбища без голоса в матч не перебрасывает (LobbyQuiet) — сказать один раз, как войти
        if (matchStarted && atRange()) {
            UIToast.show(
                    "lobby_match_started",
                    Component.translatable("pwp_core.lobby.hint.match_started_range", keyName()),
                    UIToast.Kind.INFO,
                    TOAST_MS);
        }
    }

    /** Мы на лобби-сервере (недавно приходил {@link LobbyStatePacket}). */
    public static boolean isOnLobby() {
        return last != null && System.currentTimeMillis() - lastAt < LOBBY_STALE_MS;
    }

    /** Последнее состояние лобби (null — не на лобби); для подсказок. */
    public static LobbyStatePacket lastState() {
        return isOnLobby() ? last : null;
    }

    public static boolean isVoting() {
        return isOnLobby() && isVotePhase(last.phase);
    }

    /** Открыть меню лобби с последним известным состоянием. */
    public static void openLobby() {
        if (isOnLobby()) PWPLobbyScreen.openManually(last);
    }

    /**
     * Строка подготовки матч-сервера (этап 5): «сервер готовится N%», «ждём голосование», «переброс», ошибка.
     * null — подготовки нет. Общая для HUD и подвала PWPLobbyScreen.
     */
    public static Component prepLine(LobbyStatePacket p) {
        if (p == null) return null;
        return prepLine(p.prepState, p.prepPercent, p.prepError);
    }

    /** То же по полям (вкладка «Лобби» админ-панели получает их в adminLobby). */
    public static Component prepLine(int state, int percent, String error) {
        String err = error == null || error.isEmpty() ? null : error;
        return switch (state) {
            case LobbyStatePacket.PREP_PREPARING -> Component.translatable(
                    "pwp_core.lobby.prep.state.preparing", percent);
            case LobbyStatePacket.PREP_WAITING_VOTES -> Component.translatable(
                    "pwp_core.lobby.prep.state.waiting_votes");
            case LobbyStatePacket.PREP_FINISHING -> Component.translatable(
                    "pwp_core.lobby.prep.state.finishing", percent);
            case LobbyStatePacket.PREP_TRANSFERRING -> Component.translatable("pwp_core.lobby.prep.state.transferring");
            case LobbyStatePacket.PREP_FAILED -> Component.translatable(
                    "pwp_core.lobby.prep.state.failed",
                    Component.translatable(err != null ? err : "pwp_core.lobby.prep.error.server"));
            default -> null;
        };
    }

    public static Component keyName() {
        return com.pwp.coreclient.ui.KeyNames.of(LOBBY_KEY);
    }

    private static boolean isVotePhase(int phase) {
        return phase == LobbyStatePacket.PHASE_MAP_VOTE
                || phase == LobbyStatePacket.PHASE_MODE_VOTE
                || phase == LobbyStatePacket.PHASE_FACTION_VOTE;
    }

    private static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        // consumeClick срабатывает только без открытого экрана; закрытие тем же ключом — в PWPLobbyScreen.
        // Меню техники на той же J открывается раньше (InputEvent.Key при нажатии) — тогда экран уже есть и меню
        // лобби не открывается
        while (LOBBY_KEY.consumeClick()) {
            if (Minecraft.getInstance().screen == null) openLobby();
        }
    }

    private static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
        last = null;
        lastAt = 0L;
        prevPhase = -1;
        PWPLobbyScreen.resetSession();
    }

    private static void onScreenRenderPost(ScreenEvent.Render.Post e) {
        // тосты поверх любого экрана (в HUD-оверлее экран их перекрыл бы)
        UIToast.render(e.getGuiGraphics(), e.getScreen().width);
    }

    private static void renderHud(GuiGraphics g, int screenW) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return; // тосты поверх экрана рисует onScreenRenderPost
        if (!mc.options.hideGui) UIToast.renderHud(g); // в HUD — ярус ленты HudZones (одна система уведомлений)
        if (mc.options.hideGui || !isOnLobby()) return;
        boolean voting = isVotePhase(last.phase);
        Component prep = prepLine(last);
        Component base = voting
                ? Component.translatable("pwp_core.lobby.hint.voting", keyName(), last.remainingSeconds)
                : last.phase == LobbyStatePacket.PHASE_MATCH_PLAYING && atRange()
                        ? Component.translatable("pwp_core.lobby.hint.match_running", keyName())
                        : last.phase == LobbyStatePacket.PHASE_IDLE
                                        && last.minPlayers > 0
                                        && last.onlinePlayers < last.minPlayers
                                ? Component.translatable(
                                        "pwp_core.lobby.hint.waiting_players",
                                        keyName(),
                                        last.onlinePlayers,
                                        last.minPlayers)
                                : Component.translatable("pwp_core.lobby.hint.open", keyName());
        Component text = prep == null ? base : base.copy().append(" · ").append(prep);
        boolean failed = last.prepState == LobbyStatePacket.PREP_FAILED;
        var font = mc.font;
        int w = font.width(text) + 2 * Spacing.MD;
        int h = font.lineHeight + 2 * Spacing.SM;
        Rect r = Rect.of((screenW - w) / 2, Spacing.SM, w, h);
        UIDraw.glass(g, r, voting ? 1F : 0.7F, voting);
        if (voting) UIDraw.accentBarH(g, r.x(), r.bottom() - 1, r.w(), 1, PWPTheme.Colors.ACCENT);
        int color = failed ? PWPTheme.Text.DANGER : voting || prep != null ? PWPTheme.Text.ACCENT : PWPTheme.Text.MUTED;
        UIDraw.text(g, font, text, r.x() + Spacing.MD, r.y() + Spacing.SM + 1, color, true);
    }
}
