package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.DeployScreen;
import com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.network.PacketVoiceChannelState;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;

/**
 * Клиент стейджинга (этап 4): состояние ожидания из {@code StagingPackets.State}, ответ выбора
 * команды, плашка «ПОДГОТОВКА · М:СС · [K] … · [M] …» вместо ванильного титра, плашка голосового
 * канала при B/G. Клавиши — из реальных KeyMapping.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class ClientStaging {
    /** Пакеты ожидания идут раз в секунду; дольше этого молчания — плашку гасим. */
    private static final long STALE_MS = 3000L;
    /** Пере-открытие экрана команды игроку без команды (если он чем-то его закрыл). */
    private static final long TEAM_REOPEN_MS = 3000L;

    private static boolean waiting;
    private static boolean countdown;
    private static int secondsLeft;
    private static long receivedAt;
    private static long teamScreenAt;

    private ClientStaging() {}

    public static void onState(boolean w, int secs, boolean cd) {
        waiting = w;
        countdown = cd;
        secondsLeft = secs;
        receivedAt = System.currentTimeMillis();
    }

    /** Идёт фаза ожидания (стейджинг) — по свежему пакету. */
    public static boolean isWaiting() {
        return waiting && System.currentTimeMillis() - receivedAt < STALE_MS;
    }

    public static boolean isCountdown() {
        return countdown && System.currentTimeMillis() - receivedAt < STALE_MS;
    }

    /** Секунд до конца ожидания с учётом времени с последнего пакета. */
    public static int secondsLeft() {
        long el = (System.currentTimeMillis() - receivedAt) / 1000L;
        return (int) Math.max(0, secondsLeft - el);
    }

    public static String mmss(int s) {
        return String.format("%d:%02d", s / 60, s % 60);
    }

    public static boolean hasTeam() {
        var p = Minecraft.getInstance().player;
        String t = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
        return t.equalsIgnoreCase("Blue") || t.equalsIgnoreCase("Red");
    }

    /** Есть ли у игрока роль (кит), с которой он реально в бою. */
    public static boolean hasKit() {
        String k = ClientData.myCurrentKit;
        return k != null && !k.isEmpty() && !"Unassigned".equals(k);
    }

    /**
     * Снаряжение уже на игроке: в инвентаре есть что-то кроме рации лидера. {@link #hasKit()} — выбранная роль
     * (сервер шлёт PendingKit ?: CurrentKit), она есть и до выдачи предметов; поэтому «Взять снаряжение» смотрит сюда.
     * Раньше после стирания кита (роспуск отряда) клиент думал, что кит есть, и кнопка не появлялась.
     */
    public static boolean isEquipped() {
        var p = Minecraft.getInstance().player;
        if (p == null) return false;
        var radio = com.pigeostudios.pwp.warfare.item.ModItems.SQUAD_LEADER_RADIO.get();
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var st = inv.getItem(i);
            if (!st.isEmpty() && st.getItem() != radio) return true;
        }
        return false;
    }

    public static WarfareWorldData.Squad mySquad() {
        var p = Minecraft.getInstance().player;
        if (p == null) return null;
        String n = p.getScoreboardName();
        for (WarfareWorldData.Squad s : ClientData.clientSquads) {
            if (s.members.contains(n)) return s;
        }
        return null;
    }

    public static boolean isLeaderOrFireteamLeader() {
        var p = Minecraft.getInstance().player;
        WarfareWorldData.Squad s = mySquad();
        if (p == null || s == null) return false;
        String n = p.getScoreboardName();
        return n.equals(s.leader) || n.equals(s.bravoLeader) || n.equals(s.charlieLeader);
    }

    /**
     * Конец кулдауна смены команды по часам клиента (только для показа: решает сервер). Ставит ответ сервера —
     * отказ с остатком или смена в бою (новый полный кулдаун).
     */
    private static long switchCooldownUntil;

    /** Секунд до конца кулдауна смены команды (0 — нет), по последнему ответу сервера. */
    public static int switchCooldownLeft() {
        long left = switchCooldownUntil - System.currentTimeMillis();
        // не больше полного кулдауна (часы клиента могли уйти назад)
        return left <= 0
                ? 0
                : (int) Math.min(
                        com.pigeostudios.pwp.warfare.match.TeamBalance.SWITCH_COOLDOWN_SECONDS, (left + 999) / 1000);
    }

    /**
     * Ответ сервера на выбор команды: экран закрывается и открывается меню K только при успехе. Отказ — с причиной на
     * экране: в меню K плашка над экраном перекрыта (экшенбар HUD под полноэкранным меню не виден — стенд 30.11:
     * повторная смена отклонялась «молча»), поэтому тост и строка у кнопки «Сменить команду» с секундами.
     */
    public static void onTeamResult(boolean ok, String key, String team, int cooldownSeconds) {
        Minecraft mc = Minecraft.getInstance();
        ClientData.teamSelectSent = false;
        if (cooldownSeconds > 0) switchCooldownUntil = System.currentTimeMillis() + cooldownSeconds * 1000L;
        Component reason = !ok && cooldownSeconds > 0
                ? Component.translatable("pwpwarfare.team.switch_cooldown", cooldownSeconds)
                : Component.translatable(key);
        if (mc.screen instanceof TeamSelectionScreen ts) {
            if (ok) mc.setScreen(new DeployScreen());
            else ts.showError(reason);
        } else if (mc.screen instanceof DeployScreen ds) {
            if (ok) ds.populateData();
            else com.pwp.coreclient.ui.UIToast.show(key, reason, com.pwp.coreclient.ui.UIToast.Kind.ERROR, 5000L);
        } else if (!ok && mc.player != null) {
            mc.player.displayClientMessage(reason.copy().withStyle(ChatFormatting.RED), true);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        // без команды в матче экран команды не теряется: закрыли — откроется снова (тупик §1 п.5)
        boolean matchServer = !ClientData.blueSpawns.isEmpty() || !ClientData.redSpawns.isEmpty();
        if (matchServer && !hasTeam() && mc.screen == null && !mc.player.isCreative() && !mc.player.isSpectator()) {
            long now = System.currentTimeMillis();
            if (now - teamScreenAt > TEAM_REOPEN_MS) {
                teamScreenAt = now;
                mc.setScreen(new TeamSelectionScreen());
            }
        }
    }

    // ───────────────────────────── HUD ─────────────────────────────

    /** Вызов из WarfareOverlay (слой чата): плашка ожидания + плашка голосового канала. */
    public static void renderHud(GuiGraphics g, int w) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null) return;
        Font font = mc.font;
        int y = WTheme.STAGING_BAR_Y;
        // экран выбора команды показывает свой таймер старта: плашка под ним — второй таймер и налезала на заголовок
        boolean ownTimer = mc.screen instanceof TeamSelectionScreen;
        if ((isWaiting() || isCountdown()) && !ownTimer) {
            Component text = isCountdown()
                    ? Component.translatable("gui.pwpwarfare.staging.bar_go")
                    : Component.translatable(
                            "gui.pwpwarfare.staging.bar",
                            mmss(secondsLeft()),
                            com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.OPEN_SQUAD_MENU_KEY),
                            com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.OPEN_MAP_KEY));
            y = bar(g, font, w, y, text, true) + Spacing.XS;
        }
        PacketVoiceChannelState.Channel ch = ClientData.currentVoiceChannel;
        if (ch != null && ch != PacketVoiceChannelState.Channel.LOCAL) {
            Component text;
            boolean ok;
            if (ch == PacketVoiceChannelState.Channel.SQUAD) {
                ok = mySquad() != null;
                text = Component.translatable(ok ? "gui.pwpwarfare.voice.squad" : "gui.pwpwarfare.voice.no_squad");
            } else {
                ok = isLeaderOrFireteamLeader();
                text = Component.translatable(
                        ok ? "gui.pwpwarfare.voice.command" : "gui.pwpwarfare.voice.leaders_only");
            }
            bar(g, font, w, y, text, ok);
        }
    }

    /** Компактная плашка по центру сверху; возвращает нижнюю границу. */
    private static int bar(GuiGraphics g, Font font, int screenW, int y, Component text, boolean accent) {
        int tw = Math.min(font.width(text), screenW - 4 * Spacing.MD);
        int w = tw + 2 * Spacing.MD;
        int h = font.lineHeight + 2 * Spacing.XS;
        Rect r = Rect.of((screenW - w) / 2, y, w, h);
        UIDraw.glass(g, r, 1F, accent);
        UIDraw.accentBarH(g, r.x(), r.bottom() - 1, r.w(), 1, accent ? PWPTheme.Colors.ACCENT : WTheme.STATUS_WARN);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, text, tw),
                r.x() + Spacing.MD,
                r.y() + Spacing.XS + 1,
                accent ? PWPTheme.Text.ACCENT : WTheme.STATUS_WARN,
                true);
        return r.bottom();
    }
}
