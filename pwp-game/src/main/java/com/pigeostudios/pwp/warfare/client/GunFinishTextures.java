package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.finish.GunParts;
import com.pigeostudios.pwp.warfare.finish.GunParts.Material;
import com.pwp.api.cosmetics.GunFinish;
import com.pwp.api.util.LogOnce;
import java.io.InputStream;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Отделки стволов на клиенте: родная текстура ствола TaCZ → своя {@link DynamicTexture} в памяти клиента (файлы
 * ганпаков не меняются и никуда не уходят). Отделку выбирает сервер — NBT {@link GunFinish#TAG} на стволе; миксин в
 * рендер TaCZ ({@code TaczGunFinishMixin}) подменяет текстуру.
 *
 * <p>3D-модель: текстура по карте материалов ({@link GunFinishParts.Parts#masks}) — пиксели кубиков, которые отделка
 * красит, серые (светотень, цвет даёт кубик), остальные (металл, дерево у обычных отделок, патроны) — родные. 2D-иконка
 * слота — узор по картинке ({@link GunFinish#apply}). Не вышло прочитать текстуру или разметить модель — ствол
 * рисуется как есть (запоминаем, второй раз не пробуем).
 */
@OnlyIn(Dist.CLIENT)
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class GunFinishTextures {
    /** Анимированная отделка (★) на иконке: родные пиксели и своя текстура — перерисовка ~10 раз в секунду. */
    private static final class Live {
        final DynamicTexture tex;
        final int[] src;
        final int w, h;
        final GunFinish finish;
        final int wear;
        long lastUsed;

        Live(DynamicTexture tex, int[] src, int w, int h, GunFinish finish, int wear) {
            this.tex = tex;
            this.src = src;
            this.w = w;
            this.h = h;
            this.finish = finish;
            this.wear = wear;
        }
    }

    /** Родные пиксели текстуры (ARGB). */
    private record Src(int[] argb, int w, int h) {}

    private static final Map<ResourceLocation, Live> LIVE = new HashMap<>();
    /** Не виден дольше — не перерисовываем (CPU не тратим на стволы, которых не видно). */
    private static final long IDLE_MS = 2000;
    /** Каждые столько тиков клиента (2 = 10 кадров в секунду). */
    private static final int EVERY_TICKS = 2;

    private static int tickCounter;
    private static final Logger LOG = LoggerFactory.getLogger(GunFinishTextures.class);
    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();
    private static final Map<ResourceLocation, Src> SOURCES = new HashMap<>();

    private static final Set<String> FAILED = new HashSet<>();
    /** Огромную текстуру не перекрашиваем (защита от рывка кадра). */
    private static final int MAX_SIDE = 2048;

    private GunFinishTextures() {}

    /**
     * Текстура для 3D-модели {@code model} ствола с отделкой и начало рисования ствола ({@link GunFinishRender#begin}):
     * серая основа под крашеными кубиками, родные пиксели под остальными. Нет отделки или разметки — {@code original}
     * (кубики тогда не тонируются). Только поток рендера.
     */
    public static ResourceLocation neutralFor(ItemStack stack, Object model, ResourceLocation original) {
        return neutralFor(stack, model, original, null, null);
    }

    /**
     * То же для упрощённой (LOD) модели: {@code refModel}/{@code refTexture} — полная модель ствола и её текстура, по ним
     * размечаются безымянные кубики LOD ({@link GunFinishParts#of(Object, String, int[], int, int, GunFinishParts.Parts)}).
     */
    public static ResourceLocation neutralFor(
            ItemStack stack, Object model, ResourceLocation original, Object refModel, ResourceLocation refTexture) {
        GunFinishRender.begin(stack, null);
        GunFinishRender.Ctx ctx = GunFinishRender.current();
        if (ctx == null || original == null) return original;
        GunFinish f = ctx.finish();
        // износ — ступенями по 25 тысячных (не плодим текстуры на каждую единицу)
        int wear = ctx.wear() / 25 * 25;
        String gunId = stack.getTag().getString("GunId");
        String variant = GunFinishRender.DEBUG_PARTS ? "D" : f.wrap() ? "W" : "N";
        String key = variant + "|" + System.identityHashCode(model) + (refModel != null ? "|lod" : "") + "|" + gunId
                + "|" + original + "|" + wear;
        if (FAILED.contains(key)) return original;
        try {
            Src src = source(original);
            GunFinishParts.Parts ref = null;
            if (refModel != null && refTexture != null && refModel != model) {
                Src rs = source(refTexture);
                if (rs != null) ref = GunFinishParts.of(refModel, gunId, rs.argb, rs.w, rs.h);
            }
            GunFinishParts.Parts parts =
                    src == null ? null : GunFinishParts.of(model, gunId, src.argb, src.w, src.h, ref);
            if (parts == null) {
                FAILED.add(key);
                return original;
            }
            ResourceLocation done = CACHE.get(key);
            if (done == null) {
                Predicate<Material> painted =
                        GunFinishRender.DEBUG_PARTS ? m -> m != Material.SKIP : m -> GunParts.paints(f, m);
                done = buildNeutral(
                        src,
                        parts.masks(src.w, src.h, painted),
                        parts.partLum(src.w, src.h, src.argb, painted),
                        wear,
                        key);
                CACHE.put(key, done);
            }
            GunFinishRender.begin(stack, parts);
            return done;
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "gunFinish." + key, "Отделка " + f.id() + " для " + original + " не построена", e);
            FAILED.add(key);
            return original;
        }
    }

    /** Плоская текстура (иконка слота): узор по картинке, как в превью. Нет отделки — {@code original}. */
    public static ResourceLocation forStack(ItemStack stack, ResourceLocation original) {
        if (original == null || stack == null || !stack.hasTag()) return original;
        GunFinish f = GunFinish.of(stack.getTag().getString(GunFinish.TAG));
        if (f == null) return original;
        int wear = Math.max(0, Math.min(999, stack.getTag().getInt(GunFinish.WEAR_TAG))) / 25 * 25;
        String key = "P|" + f.id() + "|" + original + "|" + wear;
        ResourceLocation done = CACHE.get(key);
        if (done != null) {
            Live live = LIVE.get(done);
            if (live != null) live.lastUsed = net.minecraft.Util.getMillis();
            return done;
        }
        if (FAILED.contains(key)) return original;
        try {
            Src src = source(original);
            if (src == null) {
                FAILED.add(key);
                return original;
            }
            NativeImage out = new NativeImage(src.w, src.h, true);
            paint(out, src.argb, src.w, src.h, f, net.minecraft.Util.getMillis() / 1000.0, wear);
            ResourceLocation rl = register(out, "gun_finish/" + f.id() + "/" + wear + "/" + hex(original.toString()));
            if (f.animated) {
                Live live = new Live(
                        (DynamicTexture)
                                Minecraft.getInstance().getTextureManager().getTexture(rl),
                        src.argb,
                        src.w,
                        src.h,
                        f,
                        wear);
                live.lastUsed = net.minecraft.Util.getMillis();
                LIVE.put(rl, live);
            }
            CACHE.put(key, rl);
            return rl;
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "gunFinish." + key, "Отделка " + f.id() + " для " + original + " не построена", e);
            FAILED.add(key);
            return original;
        }
    }

    /** Сброс (перезагрузка ресурсов): текстуры освобождаются, при следующем кадре строятся заново. */
    public static void clear() {
        var tm = Minecraft.getInstance().getTextureManager();
        for (ResourceLocation rl : CACHE.values()) tm.release(rl);
        CACHE.clear();
        SOURCES.clear();
        LIVE.clear();
        FAILED.clear();
        GunFinishParts.clear();
    }

    private static ResourceLocation buildNeutral(Src src, BitSet[] masks, float[] partLum, int wear, String key) {
        int w = src.w, h = src.h;
        BitSet paint = masks[0];
        // светотень — в контрасте только крашеных пикселей: светлое дерево и хром не должны загонять тёмную
        // ствольную коробку в низ диапазона (узор на ней выходил почти чёрным)
        int[] painted = new int[paint.cardinality()];
        int n = 0;
        for (int k = paint.nextSetBit(0); k >= 0 && n < painted.length; k = paint.nextSetBit(k + 1))
            painted[n++] = src.argb[k];
        double[] range = GunFinish.lumRange(n > 0 ? painted : src.argb);
        NativeImage out = new NativeImage(w, h, true);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int k = y * w + x, p = src.argb[k];
                int r;
                if (!paint.get(k)) r = p;
                else if (!Float.isNaN(partLum[k])) r = GunFinish.neutralOnPart(p, partLum[k], x, y, w, h, wear);
                else r = GunFinish.neutral(p, range[0], range[1], x, y, w, h, wear);
                out.setPixelRGBA(x, y, (r & 0xFF00FF00) | ((r & 0xFF) << 16) | ((r >> 16) & 0xFF));
            }
        }
        return register(out, "gun_finish/neutral/" + wear + "/" + hex(key));
    }

    private static ResourceLocation register(NativeImage img, String path) {
        ResourceLocation rl = new ResourceLocation("pwpwarfare", path);
        Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(img));
        return rl;
    }

    private static String hex(String s) {
        return Integer.toHexString(s.hashCode());
    }

    /** Родные пиксели текстуры (запоминаются до перезагрузки ресурсов); null — не прочитать. */
    private static Src source(ResourceLocation original) {
        Src known = SOURCES.get(original);
        if (known != null) return known;
        NativeImage img = read(original);
        if (img == null) return null;
        try {
            int w = img.getWidth(), h = img.getHeight();
            int[] argb = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int abgr = img.getPixelRGBA(x, y);
                    argb[y * w + x] = (abgr & 0xFF00FF00) | ((abgr & 0xFF) << 16) | ((abgr >> 16) & 0xFF);
                }
            }
            Src s = new Src(argb, w, h);
            SOURCES.put(original, s);
            return s;
        } finally {
            img.close();
        }
    }

    private static void paint(NativeImage out, int[] src, int w, int h, GunFinish f, double t, int wear) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int r = f.apply(src[y * w + x], x, y, w, h, t, wear);
                out.setPixelRGBA(x, y, (r & 0xFF00FF00) | ((r & 0xFF) << 16) | ((r >> 16) & 0xFF));
            }
        }
    }

    /** Анимация ★ на иконках: видимые недавно текстуры перерисовываются и заливаются в GPU. */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.END || LIVE.isEmpty()) return;
        if (++tickCounter % EVERY_TICKS != 0) return;
        long ms = net.minecraft.Util.getMillis();
        double t = ms / 1000.0;
        for (Live live : LIVE.values()) {
            if (ms - live.lastUsed > IDLE_MS) continue;
            NativeImage img = live.tex.getPixels();
            if (img == null) continue;
            paint(img, live.src, live.w, live.h, live.finish, t, live.wear);
            live.tex.upload();
        }
    }

    /** Родная текстура: из ресурсов (обычный путь или {@code textures/…png}), иначе — скачать из уже загруженной GL-текстуры. */
    private static NativeImage read(ResourceLocation rl) {
        var rm = Minecraft.getInstance().getResourceManager();
        for (ResourceLocation path :
                new ResourceLocation[] {rl, new ResourceLocation(rl.getNamespace(), "textures/" + rl.getPath() + ".png")
                }) {
            Optional<Resource> res = rm.getResource(path);
            if (res.isEmpty()) continue;
            try (InputStream in = res.get().open()) {
                return NativeImage.read(in);
            } catch (java.io.IOException e) {
                LOG.warn("Отделка: не прочитана текстура {}", path, e);
            }
        }
        // TaCZ грузит текстуры паков сам — берём пиксели уже загруженной текстуры прямо из GL
        AbstractTexture tex = Minecraft.getInstance().getTextureManager().getTexture(rl, null);
        if (tex == null) return null;
        RenderSystem.assertOnRenderThread();
        tex.bind();
        int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH);
        int h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
        if (w <= 0 || h <= 0 || w > MAX_SIDE || h > MAX_SIDE) return null;
        NativeImage img = new NativeImage(w, h, false);
        img.downloadTexture(0, false);
        return img;
    }
}
