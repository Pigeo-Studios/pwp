package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.WarfareOverlay;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.hud.CaptureBar;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.hud.HudDraw;
import com.pwp.coreclient.ui.hud.HudTheme;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.hud.PointTileLayout;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.TextFit;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Плашка точки захвата верх-право и баннер события верх-центр «как в Squad» (UI-31, этап 1.3; кадр
 * {@code wiki_capture_point_widgets.jpg}): флаг владельца, под ним полоса хода захвата (свои — синим, враг — красным), имя
 * точки; событие «ИМЯ ◇флаг◇ ЗАХВАЧЕНА / ПОТЕРЯНА / НЕЙТРАЛИЗОВАНА» на тёмной подложке ЗАМЕНЯЕТ плашку, пока идёт. Без
 * рамок, без значков в шапке. Геометрия и лестница сокращения — {@link PointTileLayout} (pwp-logic, тест).
 *
 * <p>Место плашки занимается в правом стеке ещё в {@code RenderGuiEvent.Pre} ({@link #claim}) — первой, раньше
 * голосований и арты, как баннер кровотечения слева. Данные — {@link Model}; сеть не трогает.
 */
@OnlyIn(Dist.CLIENT)
public final class CapturePointTile {
    private static final String K = "gui.pwpwarfare.hudv2.point.";
    private static final Component CAPTURED = Component.translatable(K + "captured");
    private static final Component LOST = Component.translatable(K + "lost");
    private static final Component NEUTRALIZED = Component.translatable(K + "neutralized");
    private static final Component NEUTRALIZED_SHORT = Component.translatable(K + "neutralized_short");
    private static final int TRACK = 0xFFD8D8D8;
    private static final int NEUTRAL_FLAG = 0xFFD0D0D0;
    private static final int CHEVRON_ON_FILL = 0xFFFFFFFF;
    private static final int CHEVRON_ON_TRACK = 0xFF26313A;

    /** Данные на кадр. */
    public static final class Model {
        public boolean point;
        public String pointName = "";
        public String owner = CaptureBar.NEUTRAL;
        public String capturingTeam = CaptureBar.NONE;
        public float progress;
        public int rate;
        public boolean contested;
        public boolean locked;
        /** Своя команда (BLUE/RED; иное — наблюдатель: синий = BLUE). */
        public String myTeam = CaptureBar.BLUE;

        public String blueFaction = "none";
        public String redFaction = "none";

        public boolean note;
        public String noteTeam = CaptureBar.BLUE;
        public String notePoint = "";
        public boolean noteNeutralized;
        public float noteAlpha = 1F;
    }

    private String lastSidePoint = "";
    private String lastSideTeam = CaptureBar.NONE;
    private int claimedY = HudZones.Stack.NONE;
    private Rect claimedColumn = Rect.of(0, 0, 0, 0);
    private List<String> tileLines = List.of();
    private String tileLinesSrc;
    private int tileLinesW;

    /** Заполнить из данных клиента (под гейтом HUD, вне лобби). */
    public static void fromClient(Model m, Minecraft mc) {
        Player p = mc.player;
        String team = p.getTeam() == null ? "" : p.getTeam().getName().toUpperCase(Locale.ROOT);
        m.myTeam = CaptureBar.RED.equals(team) ? CaptureBar.RED : CaptureBar.BLUE;
        m.blueFaction = ClientData.BLUE_FACTION;
        m.redFaction = ClientData.RED_FACTION;
        m.point = ClientData.isInsidePoint && insideAnyPoint(p);
        if (m.point) {
            m.pointName = ClientData.pointName == null ? "" : ClientData.pointName;
            m.owner = ClientData.pointOwner;
            m.capturingTeam = ClientData.pointCapturingTeam;
            m.progress = ClientData.pointProgress;
            m.rate = ClientData.pointCaptureRate;
            m.contested = ClientData.isContested;
            m.locked = ClientData.isLocked;
        }
        // событие: первое живое уведомление (истёкшие удаляет TopHud.fromClient — здесь только читаем)
        m.note = false;
        long now = System.currentTimeMillis();
        for (ClientData.CaptureNotification n : ClientData.captureNotifications) {
            long elapsed = now - n.startTime;
            long hold = n.duration + WTheme.TOP_BANNER_HOLD_MS;
            if (elapsed > hold + WTheme.TOP_BANNER_FADE_MS) continue;
            m.note = true;
            m.noteTeam = n.team == null ? CaptureBar.BLUE : n.team.toUpperCase(Locale.ROOT);
            m.notePoint = n.pointName == null ? "" : n.pointName;
            m.noteNeutralized = n.isNeutralized;
            m.noteAlpha = elapsed > hold ? 1F - (elapsed - hold) / (float) WTheme.TOP_BANNER_FADE_MS : 1F;
            break;
        }
    }

    private static boolean insideAnyPoint(Player p) {
        if (ClientData.allCapturePoints == null) return false;
        for (WarfareWorldData.CapturePoint cp : ClientData.allCapturePoints) {
            if (cp.area != null && p.getBoundingBox().intersects(cp.area)) return true;
        }
        return false;
    }

    // ================================================================ место плашки (RenderGuiEvent.Pre)

    /** Занять место плашки первой в правом стеке {@code right} этого кадра. Событие идёт — плашки нет. */
    public void claim(Font font, HudZones z, HudZones.Stack right, Model m) {
        claimedY = HudZones.Stack.NONE;
        if (!m.point || m.note || m.pointName.isEmpty()) return;
        fitTileName(font, m.pointName);
        int tw = PointTileLayout.tileWidth(tileLinesW);
        int h = z.u(PointTileLayout.tileHeight(tileLines.size()));
        if (Math.round(tw * z.scale()) > right.area().w()) return;
        claimedY = right.next(h);
        claimedColumn = right.area();
    }

    private void fitTileName(Font font, String name) {
        if (name.equals(tileLinesSrc)) return;
        tileLinesSrc = name;
        int max = PointTileLayout.tileTextWidth(PointTileLayout.TILE_MAX_W);
        tileLines = TextFit.wrap(name, max, PointTileLayout.NAME_LINES, font::width);
        int w = 0;
        for (String l : tileLines) w = Math.max(w, font.width(l));
        tileLinesW = w;
    }

    // ================================================================ отрисовка (Post CHAT_PANEL)

    public void render(GuiGraphics g, Font font, HudZones z, Model m) {
        if (m.note) {
            banner(g, font, z, m);
        } else if (claimedY != HudZones.Stack.NONE && m.point) {
            tile(g, font, z, m);
        }
    }

    private void tile(GuiGraphics g, Font font, HudZones z, Model m) {
        int tw = PointTileLayout.tileWidth(tileLinesW);
        Rect r = PointTileLayout.tile(claimedColumn, z.scale(), tw, tileLines.size(), claimedY);
        if (r.w() == 0) return;
        float s = z.scale();
        if (UIAudit.ON) UIAudit.box(g, LayoutAudit.Kind.CONTAINER, r.x(), r.y(), r.w(), r.h());
        HudDraw.begin(g, r.x(), r.y(), s);
        int h = PointTileLayout.tileHeight(tileLines.size());
        g.fill(0, 0, tw, h, HudTheme.REQUEST_BG);
        int pad = PointTileLayout.PAD;
        int fx = (tw - PointTileLayout.FLAG_W) / 2;
        flag(g, ownerFaction(m), fx, pad, PointTileLayout.FLAG_W, PointTileLayout.FLAG_H, 1F);
        // форма владельца (режим дальтоника): своя — круг, вражеская — ромб — в углу флага
        com.pwp.coreclient.gui.theme.TeamColors.drawShape(
                g,
                com.pwp.coreclient.gui.theme.TeamColors.relation(m.owner, m.myTeam),
                fx + PointTileLayout.FLAG_W - 7,
                pad - 3,
                10);
        int by = pad + PointTileLayout.FLAG_H + PointTileLayout.GAP_BAR;
        g.fill(fx, by, fx + PointTileLayout.FLAG_W, by + PointTileLayout.BAR_H, m.locked ? 0x66D8D8D8 : TRACK);
        String side = CaptureBar.progressSide(m.owner, m.capturingTeam, m.rate, lastSide(m));
        float frac = CaptureBar.NONE.equals(side) ? 0F : Math.max(0F, Math.min(1F, m.progress));
        // как в Squad: пока на точку влияют — цвет того, кто влияет (синяя убывает — мы сбиваем чужое), иначе — чей
        // прогресс
        boolean acting =
                m.rate != 0 && (CaptureBar.BLUE.equals(m.capturingTeam) || CaptureBar.RED.equals(m.capturingTeam));
        String colorTeam = acting ? m.capturingTeam : side;
        int fill = colorTeam.equals(m.myTeam) ? WTheme.HUD_TEAM_BLUE : WTheme.HUD_TEAM_RED;
        long now = System.currentTimeMillis();
        if (m.contested && (now / 400L) % 2L == 0L) fill = PWPTheme.Colors.ACCENT;
        int fw = Math.round(PointTileLayout.FLAG_W * frac);
        if (fw > 0 && !m.locked) g.fill(fx, by, fx + fw, by + PointTileLayout.BAR_H, fill);
        int dir = CaptureBar.fillDirection(m.rate, m.contested, m.locked);
        int n = CaptureBar.arrows(m.rate);
        if (dir != 0 && n > 0) {
            chevrons(g, fx, by, PointTileLayout.FLAG_W, PointTileLayout.BAR_H, fx + fw, dir, n, now, m.rate);
        }
        int ty = by + PointTileLayout.BAR_H + PointTileLayout.GAP_NAME;
        int color = m.locked ? PWPTheme.Text.MUTED : PWPTheme.Text.BODY;
        for (String line : tileLines) {
            HudDraw.text(g, font, line, (tw - font.width(line) + 1) / 2, ty, color, true);
            ty += PointTileLayout.LINE_H;
        }
        HudDraw.end(g);
    }

    /**
     * Шевроны хода «›››» по центру полосы, острием в сторону {@code dir} (+1 — заливка растёт, −1 — убывает),
     * {@code n} штук — скорость захвата ({@link CaptureBar#arrows}); от заднего к переднему бежит волна яркости
     * ({@link CaptureBar#arrowAlpha}). Шеврон над заливкой — белый, над пустой частью — тёмный (по его середине).
     */
    private static void chevrons(
            GuiGraphics g, int x, int y, int w, int h, int fillRight, int dir, int n, long now, int rate) {
        int arm = (h - 1) / 2;
        int step = arm + 2;
        int total = n * step - 1;
        int x0 = x + (w - total) / 2;
        int cy = y + arm;
        for (int k = 0; k < n; k++) {
            int left = x0 + k * step;
            int order = dir > 0 ? k : n - 1 - k; // 0 — задний, n−1 — передний
            int base = left + arm / 2 < fillRight ? CHEVRON_ON_FILL : CHEVRON_ON_TRACK;
            int color = UIDraw.fade(base, CaptureBar.arrowAlpha(order, n, now, rate));
            int tip = dir > 0 ? left + arm : left;
            for (int c = 0; c <= arm; c++) {
                int col = tip - dir * c;
                g.fill(col, cy - c, col + 1, cy - c + 1, color);
                if (c > 0) g.fill(col, cy + c, col + 1, cy + c + 1, color);
            }
        }
    }

    /** Чей прогресс у нейтральной точки без влияния (сервер её не шлёт) — запоминаем последний. */
    private String lastSide(Model m) {
        if (!m.pointName.equals(lastSidePoint)) {
            lastSidePoint = m.pointName;
            lastSideTeam = CaptureBar.NONE;
        }
        String s = CaptureBar.progressSide(CaptureBar.NEUTRAL, m.capturingTeam, m.rate, CaptureBar.NONE);
        if (!CaptureBar.NONE.equals(s)) lastSideTeam = s;
        return lastSideTeam;
    }

    private void banner(GuiGraphics g, Font font, HudZones z, Model m) {
        boolean mine = m.noteTeam.equals(m.myTeam);
        Component state = m.noteNeutralized ? NEUTRALIZED : mine ? CAPTURED : LOST;
        int stateColor = m.noteNeutralized
                ? PWPTheme.Text.BODY
                : mine ? PWPTheme.Meaning.TEAM_TEXT : PWPTheme.Meaning.ENEMY_TEXT;
        String name = m.notePoint.toUpperCase(Locale.ROOT);
        HudZones.Stack top = z.top();
        int y = top.isEmpty() ? top.area().y() : top.edge() + z.u(HudZones.GAP);
        int stateW = font.width(state);
        int shortW = m.noteNeutralized ? font.width(NEUTRALIZED_SHORT) : stateW;
        PointTileLayout.Banner b =
                PointTileLayout.bannerFit(top.area(), z.scale(), name, stateW, shortW, y, font::width);
        if (b.mode() == PointTileLayout.BannerMode.NONE) return;
        if (top.next(b.rect().h()) == HudZones.Stack.NONE) return;
        if (b.shortState()) state = NEUTRALIZED_SHORT;
        float a = Math.max(0F, Math.min(1F, m.noteAlpha));
        if (UIAudit.ON)
            UIAudit.box(
                    g,
                    LayoutAudit.Kind.CONTAINER,
                    b.rect().x(),
                    b.rect().y(),
                    b.rect().w(),
                    b.rect().h());
        HudDraw.begin(g, b.rect().x(), b.rect().y(), b.scale());
        int w = b.baseW();
        int h = b.baseH();
        g.fill(0, 0, w, h, UIDraw.fade(HudTheme.REQUEST_BG, a));
        int pad = PointTileLayout.BANNER_PAD;
        int dc = stateColor == PWPTheme.Text.BODY ? 0xFFFFFFFF : stateColor;
        String faction = m.noteNeutralized ? null : (CaptureBar.RED.equals(m.noteTeam) ? m.redFaction : m.blueFaction);
        int textY = (PointTileLayout.LINE_H - font.lineHeight) / 2 + 1;
        switch (b.mode()) {
            case ROW -> {
                int cy = h / 2;
                HudDraw.text(g, font, name, pad, cy - font.lineHeight / 2, UIDraw.fade(PWPTheme.Text.BODY, a), true);
                int dx = pad + font.width(name) + PointTileLayout.BANNER_GAP;
                diamond(g, dx + PointTileLayout.DIAMOND / 2, cy, PointTileLayout.DIAMOND / 2, dc, faction, a);
                int sx = dx + PointTileLayout.DIAMOND + PointTileLayout.BANNER_GAP;
                UIDraw.text(g, font, state, sx, cy - font.lineHeight / 2, UIDraw.fade(stateColor, a), true);
            }
            case NAME_OVER, COLUMN, TEXT -> {
                int ty = pad;
                for (String line : b.nameLines()) {
                    HudDraw.text(
                            g,
                            font,
                            line,
                            (w - font.width(line) + 1) / 2,
                            ty + textY,
                            UIDraw.fade(PWPTheme.Text.BODY, a),
                            true);
                    ty += PointTileLayout.LINE_H;
                }
                ty += 2;
                if (b.mode() == PointTileLayout.BannerMode.NAME_OVER) {
                    int rowW = PointTileLayout.DIAMOND + PointTileLayout.BANNER_GAP + font.width(state);
                    int dx = (w - rowW) / 2;
                    int cy = ty + PointTileLayout.DIAMOND / 2;
                    diamond(g, dx + PointTileLayout.DIAMOND / 2, cy, PointTileLayout.DIAMOND / 2, dc, faction, a);
                    UIDraw.text(
                            g,
                            font,
                            state,
                            dx + PointTileLayout.DIAMOND + PointTileLayout.BANNER_GAP,
                            cy - font.lineHeight / 2,
                            UIDraw.fade(stateColor, a),
                            true);
                } else {
                    if (b.mode() == PointTileLayout.BannerMode.COLUMN) {
                        diamond(
                                g,
                                w / 2,
                                ty + PointTileLayout.DIAMOND / 2,
                                PointTileLayout.DIAMOND / 2,
                                dc,
                                faction,
                                a);
                        ty += PointTileLayout.DIAMOND + 2;
                    }
                    UIDraw.text(
                            g,
                            font,
                            state,
                            (w - font.width(state) + 1) / 2,
                            ty + textY,
                            UIDraw.fade(stateColor, a),
                            true);
                }
            }
            default -> {}
        }
        HudDraw.end(g);
    }

    /** Ромб-контур толщиной 2 с флагом внутри (как у Squad), центр {@code (cx, cy)}, полудиагональ {@code r}. */
    private static void diamond(GuiGraphics g, int cx, int cy, int r, int color, String faction, float a) {
        int c = UIDraw.fade(color, a);
        for (int dy = -r; dy <= r; dy++) {
            int half = r - Math.abs(dy);
            int y = cy + dy;
            if (half <= 1) {
                g.fill(cx - half, y, cx + half + 1, y + 1, c);
            } else {
                g.fill(cx - half, y, cx - half + 2, y + 1, c);
                g.fill(cx + half - 1, y, cx + half + 1, y + 1, c);
            }
        }
        int fw = r;
        int fh = Math.max(4, r * 9 / 16);
        flag(g, faction, cx - fw / 2, cy - fh / 2, fw, fh, a);
    }

    private static String ownerFaction(Model m) {
        if (CaptureBar.BLUE.equals(m.owner)) return m.blueFaction;
        if (CaptureBar.RED.equals(m.owner)) return m.redFaction;
        return null;
    }

    /** Флаг фракции в прямоугольник; нейтральная точка или нет текстуры — светло-серый прямоугольник. */
    private static void flag(GuiGraphics g, String faction, int x, int y, int w, int h, float a) {
        ResourceLocation tex = faction == null ? null : WarfareOverlay.getFlagTexture(faction);
        if (tex == null) {
            g.fill(x, y, x + w, y + h, UIDraw.fade(NEUTRAL_FLAG, a));
            return;
        }
        if (UIAudit.ON) UIAudit.box(g, LayoutAudit.Kind.ICON, x, y, w, h);
        // текстура флага 64×36 — целиком в прямоугольник (не квадрат: HudDraw.icon рисует только квадрат)
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1F, 1F, 1F, a);
        g.blit(tex, x, y, w, h, 0F, 0F, FLAG_TEX_W, FLAG_TEX_H, FLAG_TEX_W, FLAG_TEX_H);
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    private static final int FLAG_TEX_W = 64;
    private static final int FLAG_TEX_H = 36;
}
