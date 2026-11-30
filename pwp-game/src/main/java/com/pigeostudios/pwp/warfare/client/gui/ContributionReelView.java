package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.stats.ContributionReel;
import com.pigeostudios.pwp.warfare.stats.ContributionReel.Card;
import com.pigeostudios.pwp.warfare.stats.ContributionReel.Item;
import com.pigeostudios.pwp.warfare.stats.ContributionReel.Plan;
import com.pwp.coreclient.gui.animations.Easing;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Сцена «Твой вклад» на итогах матча ({@link ContributionReel} — расписание): карточки категорий вылетают справа по
 * одной от самой слабой к самой сильной, очки на карточке докручиваются, тон посадки растёт; главная падает сверху
 * крупно, со вспышкой и искрами; затем итог докручивается и «штампуется», и все карточки улетают в блок «Мой вклад»,
 * который проявляется. Клик, пробел или Enter — пропустить. Только клиент, без пакетов.
 */
@OnlyIn(Dist.CLIENT)
final class ContributionReelView {
    /** Искр от главной карточки. */
    private static final int SPARKS = 14;

    private final Font font;
    private Plan plan = ContributionReel.EMPTY;
    private final List<Component> labels = new ArrayList<>();
    private long start = Long.MIN_VALUE;
    private long frozen = -1;
    private boolean skipped;
    private boolean sounds = true;
    private long prevRt = Long.MIN_VALUE;
    private long lastCountTick = Long.MIN_VALUE;

    ContributionReelView(Font font) {
        this.font = font;
    }

    /** Данные пришли: построить сцену один раз ({@code me} — блок «me» итогов с сервера). */
    void setData(JsonObject me, long score) {
        if (!plan.isEmpty() || me == null || !me.has("cats") || !me.get("cats").isJsonArray()) return;
        List<Item> items = new ArrayList<>();
        for (JsonElement e : me.getAsJsonArray("cats")) {
            JsonObject c = e.getAsJsonObject();
            items.add(new Item(c.get("id").getAsString(), num(c, "count"), num(c, "points")));
        }
        plan = ContributionReel.plan(items, score);
        labels.clear();
        for (Card c : plan.cards()) {
            Component label =
                    Component.translatable("pwpwarfare.xp.reason." + c.item().id());
            if (VictoryScreen.countable(c.item().id())) {
                label = Component.translatable(
                        "pwp_core.victory.cat_count", label, c.item().count());
            }
            labels.add(label);
        }
    }

    boolean hasData() {
        return !plan.isEmpty();
    }

    /** Начать в момент {@code at} (мс клиента), если ещё не начата. */
    void startAt(long at) {
        if (start == Long.MIN_VALUE) start = at;
    }

    /** Превью галереи: застыть на моменте {@code rt} сцены (без звука). */
    void freezeAt(long rt) {
        frozen = rt;
        sounds = false;
    }

    void skip() {
        skipped = true;
    }

    private long rt(long now) {
        if (frozen >= 0) return frozen;
        if (start == Long.MIN_VALUE) return Long.MIN_VALUE;
        return skipped ? plan.endMs() + 1 : now - start;
    }

    /** Сцена идёт (экран рисует её вместо блоков). */
    boolean active(long now) {
        if (plan.isEmpty()) return false;
        long t = rt(now);
        return t != Long.MIN_VALUE && t < plan.endMs();
    }

    /** Ждём начала (данные есть, время сцены ещё не наступило): блоки тоже прячем. */
    boolean waiting(long now) {
        if (plan.isEmpty()) return false;
        long t = rt(now);
        return t == Long.MIN_VALUE || t < 0;
    }

    /** Прозрачность блоков итогов: 0 до улёта карточек, растёт во время улёта, 1 после. */
    float blocksAlpha(long now) {
        if (plan.isEmpty()) return 1F;
        long t = rt(now);
        if (t == Long.MIN_VALUE || t < plan.outStartMs()) return 0F;
        return clamp01((t - plan.outStartMs()) / (float) (plan.endMs() - plan.outStartMs()));
    }

    // ===================================================== отрисовка

    void render(GuiGraphics g, Rect body, Rect target, long now, int screenW, int screenH) {
        long t = rt(now);
        if (t == Long.MIN_VALUE || t < 0 || t >= plan.endMs()) return;
        playSounds(t);
        List<Card> cards = plan.cards();
        int n = cards.size();
        int lh = font.lineHeight;
        int rowH = lh + 2 * Spacing.XS + 2;
        int topH = 2 * (lh - 1) + 2 * Spacing.SM;
        int gap = Spacing.XXS + 1;
        int headH = lh + Spacing.SM;
        int totalH = 2 * (lh - 1) + Spacing.SM;
        int h = headH + (n - 1) * (rowH + gap) + topH + Spacing.SM + totalH;
        if (h > body.h() && n > 1) {
            // не влезает — строки обычных карточек ниже (до высоты строки шрифта + 4), итог не наезжает на подвал
            int fixed = headH + topH + Spacing.SM + totalH;
            rowH = Math.max(lh + 4, (body.h() - fixed) / (n - 1) - gap);
            h = headH + (n - 1) * (rowH + gap) + topH + Spacing.SM + totalH;
        }
        int w = Math.min(body.w(), 300);
        int x = body.centerX() - w / 2;
        int y = body.y() + Math.max(0, (body.h() - h) / 2);
        float outAll = clamp01((t - plan.outStartMs()) / (float) ContributionReel.OUT_MS);

        // заголовок «ТВОЙ ВКЛАД»
        float ha = clamp01(t / 250F) * (1F - outAll);
        if (ha > 0.01F) {
            Component head = Component.translatable("pwp_core.victory.reel.title");
            UIDraw.centered(g, font, head, body.centerX(), y + lh / 2, UIDraw.fade(PWPTheme.Text.HEADING, ha));
            int uw = Math.round(font.width(head) * ha);
            UIDraw.rect(g, Rect.of(body.centerX() - uw / 2, y + lh + 2, uw, 1), UIDraw.fade(Colors.ACCENT, ha));
            // «Клик — пропустить» — справа в строке заголовка (внизу наезжала на итог)
            if (frozen < 0) {
                Component skip = Component.translatable("pwp_core.victory.reel.skip");
                UIDraw.text(
                        g,
                        font,
                        skip,
                        x + w - font.width(skip),
                        y,
                        UIDraw.fade(PWPTheme.Text.CAPTION, ha * 0.8F),
                        false);
            }
        }

        int cy = y + headH;
        Rect topRect = Rect.of(0, 0, 0, 0);
        for (int i = 0; i < n; i++) {
            Card c = cards.get(i);
            int ch = c.top() ? topH : rowH;
            Rect slot = Rect.of(x, cy, w, ch);
            if (c.top()) topRect = slot;
            drawCard(g, c, labels.get(i), slot, t, target, i);
            cy += ch + gap;
        }
        drawSparks(g, cards.get(n - 1), topRect, t);
        drawTotal(g, Rect.of(x, cy + Spacing.SM - gap, w, totalH), t, target, n);
        // вспышка на посадку главной
        Card last = cards.get(n - 1);
        if (last.top()) {
            float f = (t - last.landMs()) / 320F;
            if (f >= 0F && f < 1F) {
                int a = Math.round(0x38 * (1F - f));
                UIDraw.rect(g, Rect.of(0, 0, screenW, screenH), (a << 24) | 0xFFE7B0);
            }
        }
    }

    private void drawCard(GuiGraphics g, Card c, Component label, Rect slot, long t, Rect target, int i) {
        if (t < c.startMs()) return;
        long fly = c.landMs() - c.startMs();
        float k = clamp01((t - c.startMs()) / (float) fly);
        float in = Easing.easeOutBack(k);
        float alpha = clamp01(k * 2.2F);
        float dx = 0F, dy = 0F, scale = 1F;
        if (c.top()) {
            // падает сверху, крупнее, и встаёт с ударом
            dy = -(1F - in) * 60F;
            scale = 1F + (1F - in) * 0.7F;
        } else {
            dx = (1F - in) * 90F;
        }
        // улёт в блок «Мой вклад»
        long os = plan.outStartOf(i);
        float out = clamp01((t - os) / (float) ContributionReel.OUT_MS);
        if (out > 0F) {
            float e = out * out * out;
            int tx = target.w() > 0 ? target.centerX() : slot.centerX();
            int ty = target.w() > 0 ? target.y() + Math.min(target.h() / 2, 40) : slot.y();
            dx += (tx - slot.centerX()) * e;
            dy += (ty - slot.centerY()) * e;
            scale *= 1F - 0.6F * e;
            alpha *= 1F - clamp01((out - 0.55F) / 0.45F);
        }
        if (alpha <= 0.01F) return;
        int accent = c.item().points() < 0 ? Colors.DANGER : c.top() ? Colors.ACCENT : PWPTheme.Text.MUTED;
        g.pose().pushPose();
        g.pose().translate(slot.centerX() + dx, slot.centerY() + dy, 0);
        g.pose().scale(scale, scale, 1F);
        g.pose().translate(-slot.w() / 2F, -slot.h() / 2F, 0);
        Rect r = Rect.of(0, 0, slot.w(), slot.h());
        UIDraw.rect(g, r, UIDraw.fade(c.top() ? 0xE0241C12 : 0xC8141820, alpha));
        UIDraw.rect(g, Rect.of(0, 0, Spacing.ACCENT_BAR + (c.top() ? 1 : 0), r.h()), UIDraw.fade(accent, alpha));
        if (c.top()) {
            // главная: рамка дышит после посадки
            float pulse = t > c.landMs() ? 0.55F + 0.45F * (float) Math.sin((t - c.landMs()) / 140.0) : 1F;
            UIDraw.outline(g, r, UIDraw.fade(Colors.ACCENT, alpha * pulse));
        }
        long shown = ContributionReel.countAt(c.item().points(), t, c.startMs(), c.landMs() + 220);
        String pts = (shown > 0 ? "+" : "") + String.format("%,d", shown);
        int pad = Spacing.SM + Spacing.ACCENT_BAR;
        if (c.top()) {
            Component tag = Component.translatable("pwp_core.victory.reel.top");
            UIDraw.text(g, font, tag, pad, Spacing.XS + 1, UIDraw.fade(Colors.TEXT_ACCENT, alpha), false);
            Component lab = UIDraw.ellipsize(font, label, r.w() / 2 - pad);
            UIDraw.text(g, font, lab, pad, r.h() - font.lineHeight - Spacing.XS, UIDraw.fade(0xFFF2E6D0, alpha), true);
            int pw = font.width(pts) * 2;
            g.pose().pushPose();
            g.pose().translate(r.w() - Spacing.SM - pw, (r.h() - (font.lineHeight - 1) * 2) / 2F, 0);
            g.pose().scale(2F, 2F, 1F);
            UIDraw.text(g, font, Component.literal(pts), 0, 0, UIDraw.fade(Colors.TEXT_ACCENT, alpha), true);
            g.pose().popPose();
        } else {
            int ty = (r.h() - font.lineHeight) / 2 + 1;
            int pw = font.width(pts);
            Component lab = UIDraw.ellipsize(font, label, r.w() - pad - pw - 2 * Spacing.SM);
            UIDraw.text(g, font, lab, pad, ty, UIDraw.fade(PWPTheme.Text.BODY, alpha), false);
            int pc = c.item().points() < 0 ? Colors.DANGER : PWPTheme.Text.HEADING;
            UIDraw.text(g, font, Component.literal(pts), r.w() - Spacing.SM - pw, ty, UIDraw.fade(pc, alpha), true);
        }
        g.pose().popPose();
    }

    /** Искры от главной карточки в момент посадки: разлетаются, тормозят и гаснут. */
    private void drawSparks(GuiGraphics g, Card top, Rect r, long t) {
        if (!top.top() || r.w() == 0) return;
        float k = (t - top.landMs()) / 650F;
        if (k < 0F || k >= 1F) return;
        float e = 1F - (1F - k) * (1F - k);
        for (int i = 0; i < SPARKS; i++) {
            double ang = Math.PI * 2 * i / SPARKS + (i % 2) * 0.25;
            float dist = (i % 3 == 0 ? 70F : 48F) * e;
            int sx = Math.round(r.centerX() + (float) Math.cos(ang) * (r.w() / 2F * 0.55F + dist));
            int sy = Math.round(r.centerY() + (float) Math.sin(ang) * (r.h() / 2F + dist * 0.6F));
            int size = i % 3 == 0 ? 3 : 2;
            int color = i % 2 == 0 ? Colors.ACCENT : 0xFFFFE7B0;
            UIDraw.rect(g, Rect.of(sx, sy, size, size), UIDraw.fade(color, 1F - k));
        }
    }

    private void drawTotal(GuiGraphics g, Rect r, long t, Rect target, int n) {
        if (t < plan.totalStartMs()) return;
        float a = clamp01((t - plan.totalStartMs()) / 150F);
        long os = plan.outStartOf(n);
        float out = clamp01((t - os) / (float) ContributionReel.OUT_MS);
        float dx = 0F, dy = 0F, scale = 1F;
        if (out > 0F) {
            float e = out * out * out;
            int tx = target.w() > 0 ? target.centerX() : r.centerX();
            int ty = target.w() > 0 ? target.bottom() - 20 : r.y();
            dx = (tx - r.centerX()) * e;
            dy = (ty - r.centerY()) * e;
            scale = 1F - 0.6F * e;
            a *= 1F - clamp01((out - 0.55F) / 0.45F);
        }
        if (a <= 0.01F) return;
        long v = ContributionReel.countAt(plan.total(), t, plan.totalStartMs(), plan.totalEndMs());
        // «штамп»: на финише число на миг крупнее
        float stamp = (t - plan.totalEndMs()) / 260F;
        float big = stamp >= 0F && stamp < 1F ? 1F + 0.35F * (1F - Easing.easeOutCubic(stamp)) : 1F;
        g.pose().pushPose();
        g.pose().translate(r.centerX() + dx, r.centerY() + dy, 0);
        g.pose().scale(scale, scale, 1F);
        g.pose().translate(-r.w() / 2F, -r.h() / 2F, 0);
        Component label = Component.translatable("pwp_core.victory.total");
        UIDraw.text(
                g,
                font,
                label,
                Spacing.SM,
                (r.h() - font.lineHeight) / 2 + 1,
                UIDraw.fade(PWPTheme.Text.MUTED, a),
                false);
        String s = String.format("%,d", v);
        float sc = 2F * big;
        float sw = font.width(s) * sc;
        g.pose().pushPose();
        g.pose().translate(r.w() - Spacing.SM - sw, (r.h() - (font.lineHeight - 1) * sc) / 2F, 0);
        g.pose().scale(sc, sc, 1F);
        UIDraw.text(g, font, Component.literal(s), 0, 0, UIDraw.fade(Colors.TEXT_ACCENT, a), true);
        g.pose().popPose();
        g.pose().popPose();
    }

    // ===================================================== звук

    private void playSounds(long t) {
        long prev = prevRt;
        prevRt = t;
        if (!sounds || skipped || prev == Long.MIN_VALUE) return;
        for (Card c : plan.cards()) {
            if (c.top()) {
                // удар звука (0,46 с от начала) совпадает с посадкой
                if (crossed(prev, t, c.startMs())) play(ModSounds.REEL_TOP.get(), 1F, 0.95F);
                continue;
            }
            if (crossed(prev, t, c.startMs())) play(ModSounds.REEL_WHOOSH.get(), 0.75F + 0.25F * c.pitch(), 0.35F);
            if (crossed(prev, t, c.landMs())) play(ModSounds.REEL_LAND.get(), c.pitch(), 0.75F);
        }
        if (t >= plan.totalStartMs() && t < plan.totalEndMs() && t - lastCountTick >= 70) {
            lastCountTick = t;
            float k = (t - plan.totalStartMs()) / (float) (plan.totalEndMs() - plan.totalStartMs());
            play(ModSounds.REEL_COUNT.get(), 0.9F + 0.7F * k, 0.35F);
        }
        if (crossed(prev, t, plan.totalEndMs())) play(ModSounds.REEL_TOTAL.get(), 1F, 0.9F);
        if (crossed(prev, t, plan.outStartMs())) play(ModSounds.REEL_WHOOSH.get(), 1.25F, 0.4F);
    }

    private static boolean crossed(long prev, long now, long at) {
        return prev < at && now >= at;
    }

    private static void play(SoundEvent s, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(s, pitch, volume));
    }

    private static float clamp01(float v) {
        return v < 0F ? 0F : v > 1F ? 1F : v;
    }

    private static long num(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsLong() : 0;
    }
}
