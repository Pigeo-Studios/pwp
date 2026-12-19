package com.pwp.coreclient.hub;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Обложки плиток «Меню PWP» из core: вращающийся 3D-предмет (ствол игрока), полосы заданий недели, крупная цифра
 * уровня. Рисуют только картинку — текст плитки кладёт {@link HubTile}. Глубину после 3D чистим: иначе модель
 * перекрывает текст плитки, нарисованный позже на меньшей глубине.
 */
@OnlyIn(Dist.CLIENT)
public final class HubCovers {
    /** Скорость вращения предмета, градусов в секунду (при наведении — вдвое быстрее). */
    private static final float SPIN_DEG_PER_S = 28F;

    private HubCovers() {}

    /** Ствол в руках или первый ствол TaCZ на поясе; иначе предмет в руке; null — пустые руки. */
    public static ItemStack showcaseItem() {
        Player p = Minecraft.getInstance().player;
        if (p == null) return null;
        ItemStack main = p.getMainHandItem();
        if (isGun(main)) return main;
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (isGun(s)) return s;
        }
        return main.isEmpty() ? null : main;
    }

    private static boolean isGun(ItemStack s) {
        if (s == null || s.isEmpty()) return false;
        var id = ForgeRegistries.ITEMS.getKey(s.getItem());
        return id != null && "tacz".equals(id.getNamespace());
    }

    /** Предмет медленно вращается справа; без предмета — силуэт значка. */
    public static PwpHub.Cover spinningItem(UIIcon fallback) {
        // угол копится по шагу кадра: от наведения меняется скорость, а не множитель всего прошедшего времени
        // (иначе при наведении угол прыгал на тысячи градусов — «миллион оборотов»)
        float[] angleDeg = {0F};
        long[] lastMs = {Util.getMillis()};
        return (g, r, hover, alpha, px, py) -> {
            long now = Util.getMillis();
            float dt = Math.min(0.1F, Math.max(0F, (now - lastMs[0]) / 1000F));
            lastMs[0] = now;
            angleDeg[0] = (angleDeg[0] + dt * SPIN_DEG_PER_S * (1F + hover)) % 360F;
            ItemStack stack = showcaseItem();
            if (stack == null) {
                HubTile.iconCover(g, r, fallback, hover, alpha, px, py);
                return;
            }
            float size = Math.min(r.h() * 0.95F, r.w() * 0.55F) * (1F + 0.08F * hover);
            int cx = r.right() - Math.round(size * 0.62F) + Math.round(px * 5F);
            int cy = r.y() + Math.round(r.h() * 0.42F) + Math.round(py * 3F);
            spin(g, stack, cx, cy, size, angleDeg[0], 18F);
        };
    }

    /** 3D-предмет в точке (cx, cy) размером {@code size} GUI-пикселей. */
    public static void spin(GuiGraphics g, ItemStack stack, int cx, int cy, float size, float yawDeg, float tiltDeg) {
        Minecraft mc = Minecraft.getInstance();
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate(cx, cy, 150F);
        pose.scale(size, -size, size);
        pose.mulPose(Axis.XP.rotationDegrees(tiltDeg));
        pose.mulPose(Axis.YP.rotationDegrees(yawDeg));
        Lighting.setupFor3DItems();
        mc.getItemRenderer()
                .renderStatic(
                        stack,
                        ItemDisplayContext.FIXED,
                        0xF000F0,
                        OverlayTexture.NO_OVERLAY,
                        pose,
                        g.bufferSource(),
                        mc.level,
                        0);
        g.flush();
        pose.popPose();
        RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** Три полосы заданий недели сверху справа (данные — {@code ProgressClient.weekly}); без данных — значок. */
    public static PwpHub.Cover questBars(UIIcon fallback) {
        return (g, r, hover, alpha, px, py) -> {
            JsonArray qs = weeklyQuests();
            if (qs == null || qs.isEmpty()) {
                HubTile.iconCover(g, r, fallback, hover, alpha, px, py);
                return;
            }
            int n = Math.min(3, qs.size());
            int pad = PWPTheme.Spacing.SM;
            int barW = Math.max(16, r.w() / 2 - pad);
            int bx = r.right() - pad - barW + Math.round(px * 2F);
            int by = r.y() + pad + 2;
            for (int i = 0; i < n; i++) {
                JsonObject q = qs.get(i).getAsJsonObject();
                int target = Math.max(1, num(q, "target", 1));
                int prog = Math.min(target, num(q, "progress", 0));
                boolean done = (q.has("done") && q.get("done").getAsBoolean()) || prog >= target;
                Rect track = Rect.of(bx, by + i * 6, barW, 3);
                UIDraw.rect(g, track, UIDraw.fade(0x40FFFFFF, alpha));
                int fw = Math.round(barW * (prog / (float) target));
                int fc = done ? Colors.SUCCESS_LIGHT : Colors.ACCENT;
                if (fw > 0) UIDraw.rect(g, Rect.of(bx, track.y(), fw, 3), UIDraw.fade(fc, alpha));
            }
            HubTile.iconCover(
                    g, Rect.of(r.x(), r.y() + r.h() / 4, r.w(), r.h()), fallback, hover, alpha * 0.6F, px, py);
        };
    }

    /** Крупная цифра (уровень) полупрозрачно справа. */
    public static PwpHub.Cover bigNumber(java.util.function.Supplier<String> value, UIIcon fallback) {
        return (g, r, hover, alpha, px, py) -> {
            String v = value.get();
            if (v == null || v.isEmpty()) {
                HubTile.iconCover(g, r, fallback, hover, alpha, px, py);
                return;
            }
            var font = PWPTheme.Fonts.display();
            Component c = Component.literal(v);
            int scale = Math.max(2, Math.min(5, (r.h() - 8) / font.lineHeight));
            int w = font.width(c) * scale;
            int x = r.right() - w - PWPTheme.Spacing.SM + Math.round(px * 4F);
            int y = r.y() + PWPTheme.Spacing.XS + Math.round(py * 3F);
            int color = UIDraw.fade(Colors.lerp(0x33FFFFFF, 0x55EBCB35, hover), alpha);
            UIDraw.textScaled(g, font, c, x, y, scale, color, false);
        };
    }

    /** Задания недели из кэша прогресса или null. */
    public static JsonArray weeklyQuests() {
        JsonObject w = com.pwp.coreclient.progress.ProgressClient.weekly;
        if (w == null || !w.has("quests") || !w.get("quests").isJsonArray()) return null;
        return w.getAsJsonArray("quests");
    }

    /** Сделано/всего по заданиям недели или null. */
    public static int[] questsDone() {
        JsonArray qs = weeklyQuests();
        if (qs == null || qs.isEmpty()) return null;
        int done = 0;
        for (JsonElement e : qs) {
            if (!e.isJsonObject()) continue;
            JsonObject q = e.getAsJsonObject();
            int target = Math.max(1, num(q, "target", 1));
            if ((q.has("done") && q.get("done").getAsBoolean()) || num(q, "progress", 0) >= target) done++;
        }
        return new int[] {done, qs.size()};
    }

    private static int num(JsonObject o, String k, int def) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : def;
    }
}
