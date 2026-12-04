package com.pigeostudios.pwp.warfare.client.hud;

import com.mojang.blaze3d.platform.InputConstants;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.WarfareOverlay;
import com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.lobby.LobbyHud;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.hud.HudV2;
import com.pwp.coreclient.ui.hud.HudZones;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Кадр боевого HUD «как Squad», этап 1 (флаг {@link HudV2}, по умолчанию выключен). Свой подписчик — чтобы не трогать
 * {@code WarfareOverlay}: порядок внутри кадра задают приоритеты Forge.
 *
 * <ol>
 *   <li>{@code RenderGuiEvent.Pre} LOW (после сброса стеков в {@code Hud} и заявок старых плашек): подсказка действия
 *       подаёт заявку в контекстный ярус на ступень выше старых; плашка точки занимает верх правого стека;
 *   <li>{@code Post(CHAT_PANEL)} LOW (после {@code WarfareOverlay}, {@code FobHud}, {@code LookPromptHud}): плашка точки
 *       или баннер события, карточка запроса, подсказка действия;
 *   <li>{@code Post(CHAT_PANEL)} LOWEST: список отряда — последним, в остаток левой колонки над HP/БК (видит, что левый
 *       стек уже занял);
 *   <li>{@code CustomizeGuiOverlayEvent.Chat} LOW: низ ванильного чата — над списком отряда (позиция прошлого кадра).
 * </ol>
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class HudV2Events {
    private HudV2Events() {}

    /**
     * Скрыть/показать список отряда (Squad — {@code Y}, у PWP {@code Y} — тактическое меню): по умолчанию {@code I}.
     * Буквы раскладки стенда все заняты хоть чем-то; на {@code I} — только осмотр ствола PointBlank (стволов PointBlank в
     * китах нет, doctor их запрещает), его снимает {@code KeyDefaultsMigration} версии 7. Подсказка «[I] Скрыть» —
     * под списком ({@code SquadListHud}, имя клавиши — {@link KeyNames#of}).
     */
    public static final KeyMapping SQUAD_LIST_KEY = new KeyMapping(
            "key.pwpwarfare.squad_list",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            org.lwjgl.glfw.GLFW.GLFW_KEY_I,
            "key.categories.pwpwarfare");

    private static final SquadListHud SQUAD = new SquadListHud();
    private static final SquadListHud.Model SQUAD_MODEL = new SquadListHud.Model();
    private static final CapturePointTile TILE = new CapturePointTile();
    private static final CapturePointTile.Model TILE_MODEL = new CapturePointTile.Model();
    private static final ActionPromptHud.Model PROMPT = new ActionPromptHud.Model();
    private static final SideHud.Model SIDE_MODEL = new SideHud.Model();
    private static boolean squadHidden;
    private static boolean topThisFrame;

    private static boolean active(Minecraft mc) {
        return HudV2.on() && mc.player != null && mc.level != null && WHud.hudVisible() && !LobbyHud.isOnLobby();
    }

    private static boolean sidesAllowed(Minecraft mc) {
        return !ScoreboardOverlay.isOpen() && !(mc.screen instanceof TeamSelectionScreen);
    }

    /** Правый стек этого кадра — как у {@code SideHud}: при открытой боковой карте — часть колонки над ней. */
    private static HudZones.Stack rightStack(Minecraft mc, HudZones z) {
        boolean mapOpen = ClientData.isMapOpen || ClientData.mapTransition > WTheme.SIDE_SLIDE_EPS;
        if (!mapOpen) return z.right();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();
        return z.rightBeside(
                WarfareOverlay.sideMapX(sw, sh),
                WarfareOverlay.sideMapY(sh),
                WarfareOverlay.sideMapWidth(sh),
                WarfareOverlay.sideMapHeight(sh));
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPre(RenderGuiEvent.Pre e) {
        Minecraft mc = Minecraft.getInstance();
        topThisFrame = false;
        if (!active(mc)) {
            PROMPT.clear();
            return;
        }
        ActionPromptHud.pre(PROMPT, mc);
        if (!ScoreboardOverlay.isOpen()) {
            HudZones z = WHud.zones();
            CapturePointTile.fromClient(TILE_MODEL, mc);
            TILE.claim(PWPTheme.Fonts.display(), z, rightStack(mc, z), TILE_MODEL);
            topThisFrame = true;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onHud(RenderGuiOverlayEvent.Post e) {
        if (e.getOverlay() != VanillaGuiOverlay.CHAT_PANEL.type()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc)) return;
        var g = e.getGuiGraphics();
        var font = PWPTheme.Fonts.display();
        HudZones z = WHud.zones();
        if (topThisFrame) TILE.render(g, font, z, TILE_MODEL);
        if (sidesAllowed(mc)) {
            SideHud.fromClient(SIDE_MODEL, mc);
            RequestCardHud.render(g, font, z, SIDE_MODEL);
        }
        ActionPromptHud.render(g, font, z, PROMPT);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHudLast(RenderGuiOverlayEvent.Post e) {
        if (!HudV2.on() || e.getOverlay() != VanillaGuiOverlay.CHAT_PANEL.type()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc) || squadHidden || !sidesAllowed(mc)) {
            SQUAD.render(e.getGuiGraphics(), PWPTheme.Fonts.display(), WHud.zones(), EMPTY, null);
            return;
        }
        SquadListHud.fromClient(SQUAD_MODEL, mc);
        Component hint = SQUAD_LIST_KEY.isUnbound() ? null : KeyNames.of(SQUAD_LIST_KEY);
        SQUAD.render(e.getGuiGraphics(), PWPTheme.Fonts.display(), WHud.zones(), SQUAD_MODEL, hint);
    }

    /** Пустая модель — сбросить позицию чата, когда список не рисуется. */
    private static final SquadListHud.Model EMPTY = new SquadListHud.Model();

    /**
     * Под полноэкранным меню (K, M и т. п., {@link WHud#coveredByScreen}) ванильный чат не рисуется: строки чата
     * ложились на шапку и карту меню (живая проба 03.12). Отмена Pre снимает и Post(CHAT_PANEL) — HUD PWP там и так
     * скрыт тем же гейтом.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onChatPre(RenderGuiOverlayEvent.Pre e) {
        if (e.getOverlay() != VanillaGuiOverlay.CHAT_PANEL.type()) return;
        if (WHud.coveredByScreen(Minecraft.getInstance().screen)) e.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onChat(CustomizeGuiOverlayEvent.Chat e) {
        if (!HudV2.on()) return;
        int top = SquadListHud.lastTop();
        if (top == Integer.MIN_VALUE) return;
        e.setPosY(Math.min(e.getPosY(), top - WHud.zones().u(HudZones.GAP)));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        while (SQUAD_LIST_KEY.consumeClick()) squadHidden = !squadHidden;
    }
}
