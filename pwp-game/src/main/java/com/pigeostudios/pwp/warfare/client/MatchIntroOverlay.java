package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.server.MatchIntroService;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pwp.coreclient.gui.animations.Easing;
import com.pwp.coreclient.gui.screens.tabs.LobbyText;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Заставка старта боя (6,5 с): киношные полосы, своя сторона слева и противник справа — флаг, фракция, значок и имя
 * дивизии, — удар «VS» со вспышкой точно под басовый удар звука {@code match_start}, режим и карта, строка «ВПЕРЁД!»
 * (Invasion — «Подготовка защитников»). Заменяет прежний /title на GO. Данные — {@link MatchIntroService.Packet}.
 *
 * <p>Рисуется поверх HUD в {@code RenderGuiEvent.Post} — как ванильный /title, который был на этом месте; зоны HUD
 * не занимает. F1 (скрытый HUD) — не рисуется, звук играет.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MatchIntroOverlay {
    private MatchIntroOverlay() {}

    static final long TOTAL_MS = 6500;
    /** Удар в звуке — на 0,55 с (tools/generate_match_sounds.py, start_sound: hit). */
    static final long HIT_MS = 550;

    private static final long BARS_MS = 380;
    private static final long SLIDE_FROM = 120, SLIDE_MS = 520;
    private static final long CAPTION_FROM = 750, STATUS_FROM = 1000;
    private static final long OUT_MS = 800;

    private static MatchIntroService.Packet current;
    private static long startedAt;
    private static final Map<ResourceLocation, Boolean> EXISTS = new HashMap<>();

    public static void show(MatchIntroService.Packet p) {
        current = p;
        startedAt = System.currentTimeMillis();
        Minecraft mc = Minecraft.getInstance();
        mc.getSoundManager().play(SimpleSoundInstance.forUI(ModSounds.MATCH_START.get(), 1.0F, 1.0F));
    }

    private static MatchIntroService.Packet sample() {
        return new MatchIntroService.Packet(
                "aas",
                "takmachka",
                "BLUE",
                false,
                new MatchIntroService.Side("ukraine", "Механизированная (западная помощь)", "mechanized", "mechanized"),
                new MatchIntroService.Side("russia", "Танковая", "armored", "armored"));
    }

    /** Тест-стенд {@code /pwpui}: экран, который крутит заставку по кругу (со звуком в начале круга). */
    public static net.minecraft.client.gui.screens.Screen previewScreen() {
        return new net.minecraft.client.gui.screens.Screen(Component.translatable("pwpwarfare.intro.vs")) {
            private long start = -1;

            @Override
            public void render(GuiGraphics g, int mx, int my, float pt) {
                renderBackground(g);
                long now = System.currentTimeMillis();
                if (start < 0 || now - start > TOTAL_MS + 800) {
                    start = now;
                    Minecraft.getInstance()
                            .getSoundManager()
                            .play(SimpleSoundInstance.forUI(ModSounds.MATCH_START.get(), 1.0F, 1.0F));
                }
                MatchIntroOverlay.render(g, sample(), Math.min(now - start, TOTAL_MS), width, height);
            }

            @Override
            public boolean isPauseScreen() {
                return false;
            }
        };
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRenderGui(RenderGuiEvent.Post event) {
        MatchIntroService.Packet p = current;
        if (p == null) return;
        long t = System.currentTimeMillis() - startedAt;
        if (t > TOTAL_MS || t < 0) {
            current = null;
            return;
        }
        if (!WHud.hudVisible()) return;
        GuiGraphics g = event.getGuiGraphics();
        g.pose().pushPose();
        g.pose().translate(0, 0, 500); // поверх HUD и чата
        render(g, p, t, event.getWindow().getGuiScaledWidth(), event.getWindow().getGuiScaledHeight());
        g.pose().popPose();
    }

    // ===================================================== отрисовка

    private static float phase(long t, long from, long dur) {
        return Math.max(0F, Math.min(1F, (t - from) / (float) dur));
    }

    static void render(GuiGraphics g, MatchIntroService.Packet p, long t, int w, int h) {
        Font font = Minecraft.getInstance().font;
        float out = 1F - Easing.easeInCubic(phase(t, TOTAL_MS - OUT_MS, OUT_MS));
        float bars = Easing.easeOutCubic(phase(t, 0, BARS_MS)) * out;

        // киношные полосы сверху и снизу
        int barH = Math.round(h * 0.11F * bars);
        if (barH > 0) {
            UIDraw.rect(g, Rect.of(0, 0, w, barH), UIDraw.fade(0xF0000000, out));
            UIDraw.rect(g, Rect.of(0, h - barH, w, barH), UIDraw.fade(0xF0000000, out));
            UIDraw.rect(g, Rect.of(0, barH - 1, w, 1), UIDraw.fade(Colors.withAlpha(Colors.ACCENT, 0x90), out));
            UIDraw.rect(g, Rect.of(0, h - barH, w, 1), UIDraw.fade(Colors.withAlpha(Colors.ACCENT, 0x90), out));
        }

        boolean blueLeft = !"RED".equals(p.myTeam());
        MatchIntroService.Side left = blueLeft ? p.blue() : p.red();
        MatchIntroService.Side right = blueLeft ? p.red() : p.blue();
        int leftColor = blueLeft ? Colors.TEAM_BLUE : Colors.TEAM_RED;
        int rightColor = blueLeft ? Colors.TEAM_RED : Colors.TEAM_BLUE;

        // тряска на ударе (0,3 с, затухает)
        float shakeK = 1F - phase(t, HIT_MS, 320);
        int shake = t >= HIT_MS && shakeK > 0F ? Math.round((float) Math.sin(t * 0.09) * 3F * shakeK) : 0;

        int bandH = Math.min(h / 3, 96);
        int bandY = Math.round(h * 0.40F) - bandH / 2 + shake;
        float slide = Easing.easeOutCubic(phase(t, SLIDE_FROM, SLIDE_MS));
        int half = w / 2;

        // полоса команд: от края — цвет стороны, к центру — в прозрачность
        int dx = Math.round((1F - slide) * half);
        int la = UIDraw.fade(Colors.withAlpha(leftColor, 0xC0), out);
        int ra = UIDraw.fade(Colors.withAlpha(rightColor, 0xC0), out);
        UIDraw.gradientH(g, Rect.of(-dx, bandY, half, bandH), la, Colors.withAlpha(leftColor, 0));
        UIDraw.gradientH(g, Rect.of(half + dx, bandY, w - half, bandH), Colors.withAlpha(rightColor, 0), ra);
        UIDraw.rect(g, Rect.of(0, bandY, w, bandH), UIDraw.fade(0x66000000, slide * out));

        int pad = Math.max(10, w / 40);
        drawSide(g, font, left, Rect.of(pad - dx, bandY, half - pad - 30, bandH), false, out, slide);
        drawSide(g, font, right, Rect.of(half + 30 + dx, bandY, half - pad - 30, bandH), true, out, slide);

        // «VS»: влетает крупным и садится на месте удара
        float vsIn = phase(t, HIT_MS - 140, 260);
        if (vsIn > 0F) {
            float s = 3F + (1F - Easing.easeOutBack(vsIn)) * 3F;
            Component vs = Component.translatable("pwpwarfare.intro.vs");
            float tw = font.width(vs) * s;
            g.pose().pushPose();
            g.pose().translate(half - tw / 2F, bandY + bandH / 2F - font.lineHeight * s / 2F + 1, 0);
            g.pose().scale(s, s, 1F);
            g.drawString(font, vs, 0, 0, UIDraw.fade(PWPTheme.Text.HEADING, Math.min(1F, vsIn * 2F) * out), true);
            g.pose().popPose();
        }

        // режим и карта — над полосой
        float cap = phase(t, CAPTION_FROM, 400) * out;
        if (cap > 0.02F) {
            net.minecraft.network.chat.MutableComponent caption =
                    MatchNames.mapAndMode(p.map(), p.mode()).copy();
            // слой: «· Ночь, туман · ПНВ — N» (день и ясно — без добавки)
            Component sky = ClientLayerSky.introSuffix();
            if (sky != null) caption.append(" · ").append(sky);
            int cy = bandY - font.lineHeight - 6;
            UIDraw.centered(g, font, caption, half, cy + font.lineHeight / 2, UIDraw.fade(Colors.TEXT_ACCENT, cap));
        }

        // «ВПЕРЁД!» / «Подготовка защитников» — под полосой, с линией от центра
        float st = phase(t, STATUS_FROM, 450);
        if (st > 0F) {
            float a = Easing.easeOutCubic(st) * out;
            int lineW = Math.round(Math.min(w * 0.5F, 320) * Easing.easeOutCubic(st));
            int ly = bandY + bandH + 6;
            UIDraw.rect(g, Rect.of(half - lineW / 2, ly, lineW, 1), UIDraw.fade(Colors.ACCENT, a));
            Component status = Component.translatable(
                    p.setup() ? "pwpwarfare.msg.invasion.setup_title" : "pwpwarfare.msg.match.go_title");
            int scale = font.width(status) * 2 <= w - 2 * pad ? 2 : 1;
            float pulse = 1F + 0.06F * (float) Math.sin(Math.min(1F, st) * Math.PI);
            float s = scale * pulse;
            float sw = font.width(status) * s;
            g.pose().pushPose();
            g.pose().translate(half - sw / 2F, ly + 6, 0);
            g.pose().scale(s, s, 1F);
            g.drawString(font, status, 0, 0, UIDraw.fade(Colors.TEXT_ACCENT, a), true);
            g.pose().popPose();
        }

        // вспышка на ударе
        float flash = 1F - phase(t, HIT_MS, 260);
        if (t >= HIT_MS && flash > 0F) {
            UIDraw.rect(g, Rect.of(0, 0, w, h), UIDraw.fade(0x55FFFFFF, flash * flash));
        }
    }

    /** Сторона: флаг, под ним фракция (крупно), значок и имя дивизии; справа — зеркально (к центру). */
    private static void drawSide(
            GuiGraphics g, Font font, MatchIntroService.Side side, Rect r, boolean mirror, float out, float slide) {
        if (r.w() <= 20) return;
        float a = out * slide;
        int flagH = Math.min(36, r.h() / 2 - 4);
        int flagW = flagH * 16 / 9;
        int iconS = Math.min(28, r.h() / 3);
        Component faction = LobbyText.faction(side.faction());
        int fScale = font.width(faction) * 2 <= r.w() - flagW - 8 ? 2 : 1;
        int x0 = mirror ? r.right() - flagW : r.x();
        int top = r.y() + (r.h() - (flagH + 6 + iconS)) / 2;

        // флаг
        ResourceLocation flag = flagTex(side.faction());
        Rect fr = Rect.of(x0, top, flagW, flagH);
        UIDraw.shadow(g, fr, a);
        if (flag != null) {
            smooth(flag);
            UIDraw.image(g, flag, fr, UIDraw.fade(0xFFFFFFFF, a));
        } else {
            UIDraw.rect(g, fr, UIDraw.fade(0xFF2A2F35, a));
        }
        UIDraw.outline(g, fr.outset(1), UIDraw.fade(0xAAFFFFFF, a));

        // фракция рядом с флагом (к центру экрана)
        int tw = font.width(faction) * fScale;
        int tx = mirror ? fr.x() - 8 - tw : fr.right() + 8;
        int ty = fr.centerY() - font.lineHeight * fScale / 2 + 1;
        UIDraw.textScaled(g, font, faction, tx, ty, fScale, UIDraw.fade(PWPTheme.Text.HEADING, a), true);

        // дивизия: значок и имя (до двух строк)
        int iy = fr.bottom() + 6;
        int ix = mirror ? r.right() - iconS : r.x();
        if (!side.icon().isEmpty()) {
            ResourceLocation icon = new ResourceLocation(
                    "pwpwarfare", "textures/gui/divisions/" + side.icon().toLowerCase(Locale.ROOT) + ".png");
            if (exists(icon)) {
                smooth(icon);
                UIDraw.image(g, icon, Rect.of(ix, iy, iconS, iconS), UIDraw.fade(0xFFFFFFFF, a));
            }
        }
        if (!side.division().isEmpty()) {
            int textW = r.w() - iconS - 6;
            List<FormattedCharSequence> lines = UIDraw.wrap(
                    font,
                    com.pigeostudios.pwp.warfare.util.DivisionNames.of(
                            side.faction(), side.divisionId(), side.division()),
                    textW,
                    2);
            int ly = iy + (iconS - lines.size() * (font.lineHeight + 1)) / 2;
            for (FormattedCharSequence line : lines) {
                int lw = font.width(line);
                int lx = mirror ? ix - 6 - lw : ix + iconS + 6;
                g.drawString(font, line, lx, ly, UIDraw.fade(PWPTheme.Text.MUTED, a), true);
                ly += font.lineHeight + 1;
            }
        }
    }

    private static ResourceLocation flagTex(String faction) {
        if (faction == null || faction.isBlank() || faction.equals("none")) return null;
        ResourceLocation rl = ResourceLocation.tryBuild(
                "pwpwarfare", "textures/gui/flags/" + faction.toLowerCase(Locale.ROOT) + ".png");
        return rl != null && exists(rl) ? rl : null;
    }

    private static boolean exists(ResourceLocation rl) {
        return EXISTS.computeIfAbsent(
                rl,
                k -> Minecraft.getInstance().getResourceManager().getResource(k).isPresent());
    }

    /** Значок 128 px и флаг рисуются уменьшенными — линейный фильтр вместо «лесенки». */
    private static void smooth(ResourceLocation rl) {
        Minecraft.getInstance().getTextureManager().getTexture(rl).setFilter(true, false);
    }
}
