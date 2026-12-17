package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.finish.FinishBake;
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
 * <p>3D-модель, основной путь ({@code gunFinishBake}, docs/COSMETICS_DESIGN.md): узор запечён в текстуру по текселям в
 * системе модели ({@link FinishBake}) — считается в фоновом потоке, до готовности ствол рисуется родным. Кэш ограничен
 * по видеопамяти ({@link #BUDGET_BYTES}), пиксели в оперативной памяти не хранятся.
 *
 * <p>3D-модель, прежний путь (★ и выключенное запекание): текстура по карте материалов ({@link GunFinishParts.Parts#masks}) — пиксели кубиков, которые отделка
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
        /** Когда последний раз перерисована ({@code Util.getMillis}). */
        long lastPaint;

        Live(DynamicTexture tex, int[] src, int w, int h, GunFinish finish, int wear) {
            this.tex = tex;
            this.src = src;
            this.w = w;
            this.h = h;
            this.finish = finish;
            this.wear = wear;
        }
    }

    /** Родные пиксели текстуры (ARGB) и когда их последний раз брали ({@code Util.getMillis}). */
    private static final class Src {
        final int[] argb;
        final int w, h;
        long lastUsed;

        Src(int[] argb, int w, int h) {
            this.argb = argb;
            this.w = w;
            this.h = h;
        }

        long bytes() {
            return (long) argb.length * 4;
        }
    }

    private static final Map<ResourceLocation, Live> LIVE = new HashMap<>();
    /** Те же живые текстуры по порядку — перерисовка по кругу ({@link #liveCursor}). */
    private static final java.util.List<Live> LIVE_ORDER = new java.util.ArrayList<>();
    /**
     * Не рисовалась дольше — не перерисовываем. Иконка видимого слота запрашивается каждый кадр, так что порог с запасом
     * выше кадра даже на 5 FPS; закрыл инвентарь — перерисовка встаёт через 0,4 с (было 2 с).
     */
    private static final long IDLE_MS = 400;
    /** Кадр анимации — не чаще раза в столько мс (10 кадров в секунду, как раньше раз в 2 тика). */
    private static final long PAINT_MS = 100;
    /**
     * Пикселей на перерисовку за тик клиента (запас копится не больше чем на 2 тика). Обычная иконка слота — десятки
     * тысяч пикселей: несколько ★ в хотбаре идут на прежних 10 кадрах; огромная текстура — реже, кадр не рвётся.
     */
    private static final long PIXELS_PER_TICK = 64 * 1024;

    private static long paintCredit;
    private static int liveCursor;
    private static final Logger LOG = LoggerFactory.getLogger(GunFinishTextures.class);
    /** Готовая текстура в кэше: сколько весит в видеопамяти и когда последний раз рисовалась. */
    private static final class Entry {
        final ResourceLocation rl;
        final long bytes;
        long lastUsed;

        Entry(ResourceLocation rl, long bytes) {
            this.rl = rl;
            this.bytes = bytes;
            this.lastUsed = net.minecraft.Util.getMillis();
        }
    }

    private static final Map<String, Entry> CACHE = new HashMap<>();

    /** Ключ иконки ({@link #forStack}) без строк: по нему — готовая строка ключа {@link #CACHE}. */
    private record IconKey(GunFinish f, ResourceLocation original, int wear) {}

    /**
     * Ключ 3D-текстуры ({@link #neutralFor}) без строк. Модель — по {@code identityHashCode}, как в строковом ключе;
     * {@code bakeFinish == null} — не запекание (тогда seed и nt не участвуют).
     */
    private record ModelKey(
            char variant,
            int modelId,
            boolean lod,
            String gunId,
            ResourceLocation original,
            int wear,
            GunFinish bakeFinish,
            int seed,
            boolean noTint) {}

    /** Строки ключей, собранные раньше: рендер ствола не склеивает строку каждый кадр. Сброс — {@link #clear}. */
    private static final Map<Object, String> KEY_STRINGS = new HashMap<>();
    /** Предохранитель роста памятки ключей (это лишь кэш строк — сброс ничего не ломает). */
    private static final int KEY_STRINGS_MAX = 8192;
    /**
     * Потолок видеопамяти под текстуры отделок: запечённая текстура своя на каждую пару «ствол × отделка × износ × узор
     * экземпляра», в матче на сотню игроков их набегают сотни. Сверх потолка уходят давно не рисовавшиеся.
     */
    private static final long BUDGET_BYTES = 160L << 20;
    /** Текстуру, которую рисовали только что, не вытесняем (иначе мигание на кадре). */
    private static final long KEEP_MS = 3000;

    private static long cacheBytes;
    /** Запекается в фоне прямо сейчас (ключи кэша). */
    private static final Set<String> PENDING = new HashSet<>();
    /** Перезагрузка ресурсов обесценивает фоновые задачи: результат со старым номером выбрасывается. */
    private static int generation;

    private static final java.util.concurrent.ExecutorService BAKER =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "pwp-finish-bake");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });
    /** Запекать узор в текстуру ({@code gunFinishBake}); выкл — прежний путь, цвет кубика целиком. */
    public static volatile java.util.function.BooleanSupplier bakeEnabled = () -> true;

    /** Родные пиксели по текстуре — в порядке обращения (LRU: первым идёт давно не нужный). */
    private static final Map<ResourceLocation, Src> SOURCES = new java.util.LinkedHashMap<>(16, 0.75f, true);
    /**
     * Потолок оперативной памяти под родные пиксели ({@link #SOURCES}): одна текстура — до 16 МБ. Сверх потолка уходят
     * давно не нужные; взятые за последние {@link #KEEP_MS} не трогаем (их читают каждый кадр — иначе перечитывание
     * текстуры на каждом кадре), понадобится снова — прочтётся заново.
     */
    private static final long SOURCES_BUDGET_BYTES = 64L << 20;

    private static long sourcesBytes;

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
        // ★ (свечение и движение — только вершинным цветом) и отладка разметки — прежним путём
        boolean bake = bakeEnabled.getAsBoolean() && !f.animated && !GunFinishRender.DEBUG_PARTS;
        boolean tintOk = !GunFinishRender.tintBroken();
        if (!bake && !tintOk) return original; // кубики не красятся — серую основу показывать нельзя
        char variant = GunFinishRender.DEBUG_PARTS ? 'D' : f.wrap() ? 'W' : 'N';
        String key = modelKey(new ModelKey(
                variant,
                System.identityHashCode(model),
                refModel != null,
                gunId,
                original,
                wear,
                bake ? f : null,
                bake ? ctx.seed() : 0,
                bake && !tintOk));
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
            Entry done = CACHE.get(key);
            Predicate<Material> painted =
                    GunFinishRender.DEBUG_PARTS ? m -> m != Material.SKIP : m -> GunParts.paints(f, m);
            if (done == null && bake) {
                // запекание — в фоне: до готовности ствол рисуется родным (доли секунды), кадр не дёргается
                if (PENDING.add(key)) bakeAsync(key, src, parts, painted, f, wear, ctx.seed(), tintOk);
                return original;
            }
            if (done == null) {
                done = put(
                        key,
                        buildNeutral(
                                src,
                                parts.masks(src.w, src.h, painted),
                                parts.partLum(src.w, src.h, src.argb, painted),
                                wear),
                        "gun_finish/neutral/" + wear + "/" + hex(key));
            }
            done.lastUsed = net.minecraft.Util.getMillis();
            GunFinishRender.begin(stack, parts, bake ? parts.plan(src.w, src.h) : null);
            return done.rl;
        } catch (RuntimeException e) {
            LogOnce.warn(LOG, "gunFinish." + key, "Отделка " + f.id() + " для " + original + " не построена", e);
            FAILED.add(key);
            return original;
        }
    }

    /** Строка ключа {@link #CACHE} для 3D-текстуры — склеивается один раз на сочетание. */
    private static String modelKey(ModelKey k) {
        String s = KEY_STRINGS.get(k);
        if (s != null) return s;
        s = k.variant() + "|" + k.modelId() + (k.lod() ? "|lod" : "") + "|" + k.gunId() + "|" + k.original() + "|"
                + k.wear()
                + (k.bakeFinish() != null
                        ? "|B|" + k.bakeFinish().id() + "|" + k.seed() + (k.noTint() ? "|nt" : "")
                        : "");
        rememberKey(k, s);
        return s;
    }

    private static void rememberKey(Object k, String s) {
        if (KEY_STRINGS.size() >= KEY_STRINGS_MAX) KEY_STRINGS.clear();
        KEY_STRINGS.put(k, s);
    }

    /** План, карта материалов и узор считаются в фоновом потоке; в видеопамять текстура уходит на потоке рендера. */
    private static void bakeAsync(
            String key,
            Src src,
            GunFinishParts.Parts parts,
            Predicate<Material> painted,
            GunFinish f,
            int wear,
            int seed,
            boolean tintOk) {
        int gen = generation;
        BAKER.execute(() -> {
            int[] out = null;
            try {
                long t0 = System.nanoTime();
                FinishBake.Plan plan = parts.plan(src.w, src.h);
                BitSet paint = parts.masks(src.w, src.h, painted)[0];
                if (!tintOk) {
                    // вершинный цвет не работает (миксин кубиков не встал): серую основу не оставляем — такие
                    // тексели остаются родными, отделка видна там, где запечена
                    for (int k = paint.nextSetBit(0); k >= 0; k = paint.nextSetBit(k + 1))
                        if (!plan.owned(k)) paint.clear(k);
                }
                float[] partLum = parts.partLum(src.w, src.h, src.argb, painted);
                out = FinishBake.bake(plan, src.argb, paint, partLum, paintedRange(src, paint), f, wear, seed);
                if (GunFinishRender.DEBUG_LOG)
                    LOG.info(
                            "Отделка {}: запечена {}x{} за {} мс — кубиков запечено {}, цветом {}, по соседям {}",
                            f.id(),
                            src.w,
                            src.h,
                            (System.nanoTime() - t0) / 1_000_000,
                            plan.count(FinishBake.Mode.BAKED),
                            plan.count(FinishBake.Mode.TINT),
                            plan.count(FinishBake.Mode.FOLLOW));
            } catch (RuntimeException e) {
                LogOnce.warn(LOG, "gunFinish.bake." + key, "Отделка " + f.id() + " не запечена (" + key + ")", e);
            }
            int[] result = out;
            Minecraft.getInstance().execute(() -> {
                if (gen != generation) return; // ресурсы перезагружены, пока считали
                PENDING.remove(key);
                if (result == null) {
                    FAILED.add(key);
                    return;
                }
                NativeImage img = new NativeImage(src.w, src.h, false);
                for (int y = 0; y < src.h; y++) {
                    for (int x = 0; x < src.w; x++) {
                        int r = result[y * src.w + x];
                        img.setPixelRGBA(x, y, (r & 0xFF00FF00) | ((r & 0xFF) << 16) | ((r >> 16) & 0xFF));
                    }
                }
                put(key, img, "gun_finish/baked/" + f.id() + "/" + hex(key));
            });
        });
    }

    /** Диапазон яркости крашеных пикселей (светотень там, где средняя яркость детали неизвестна). */
    private static double[] paintedRange(Src src, BitSet paint) {
        int[] painted = new int[paint.cardinality()];
        int n = 0;
        for (int k = paint.nextSetBit(0); k >= 0 && n < painted.length; k = paint.nextSetBit(k + 1))
            painted[n++] = src.argb[k];
        return GunFinish.lumRange(n > 0 ? painted : src.argb);
    }

    /**
     * Текстуру — в видеопамять и в кэш; пиксели в оперативной памяти сразу освобождаются (статичной текстуре они не
     * нужны). Сверх потолка {@link #BUDGET_BYTES} вытесняются давно не рисовавшиеся.
     */
    private static Entry put(String key, NativeImage img, String path) {
        ResourceLocation rl = new ResourceLocation("pwpwarfare", path);
        long bytes = (long) img.getWidth() * img.getHeight() * 4;
        Minecraft.getInstance().getTextureManager().register(rl, new Uploaded(img));
        Entry e = new Entry(rl, bytes);
        Entry old = CACHE.put(key, e);
        if (old != null) cacheBytes -= old.bytes;
        cacheBytes += bytes;
        evict();
        return e;
    }

    private static void evict() {
        if (cacheBytes <= BUDGET_BYTES) return;
        long now = net.minecraft.Util.getMillis();
        var tm = Minecraft.getInstance().getTextureManager();
        java.util.List<Map.Entry<String, Entry>> all = new java.util.ArrayList<>(CACHE.entrySet());
        all.sort(java.util.Comparator.comparingLong(x -> x.getValue().lastUsed));
        for (Map.Entry<String, Entry> x : all) {
            if (cacheBytes <= BUDGET_BYTES * 3 / 4) break;
            Entry e = x.getValue();
            if (now - e.lastUsed < KEEP_MS) continue;
            // анимированная (★) тоже уходит, если давно не рисовалась: сначала из перерисовки, потом из видеопамяти
            Live live = LIVE.remove(e.rl);
            if (live != null) forgetLive(live);
            tm.release(e.rl);
            CACHE.remove(x.getKey());
            cacheBytes -= e.bytes;
        }
    }

    /** Убрать живую текстуру из круга перерисовки, не сбив курсор {@link #liveCursor} с очередной. */
    private static void forgetLive(Live live) {
        int i = LIVE_ORDER.indexOf(live);
        if (i < 0) return;
        LIVE_ORDER.remove(i);
        if (i < liveCursor) liveCursor--;
    }

    /** Статичная текстура: залита в видеопамять один раз, копии пикселей в оперативной памяти нет. */
    private static final class Uploaded extends AbstractTexture {
        Uploaded(NativeImage img) {
            RenderSystem.assertOnRenderThread();
            try (img) {
                com.mojang.blaze3d.platform.TextureUtil.prepareImage(getId(), img.getWidth(), img.getHeight());
                bind();
                img.upload(0, 0, 0, false);
            }
        }

        @Override
        public void load(net.minecraft.server.packs.resources.ResourceManager rm) {}
    }

    /** Плоская текстура (иконка слота): узор по картинке, как в превью. Нет отделки — {@code original}. */
    public static ResourceLocation forStack(ItemStack stack, ResourceLocation original) {
        if (original == null || stack == null || !stack.hasTag()) return original;
        GunFinish f = GunFinish.of(stack.getTag().getString(GunFinish.TAG));
        if (f == null) return original;
        int wear = Math.max(0, Math.min(999, stack.getTag().getInt(GunFinish.WEAR_TAG))) / 25 * 25;
        IconKey ik = new IconKey(f, original, wear);
        String key = KEY_STRINGS.get(ik);
        if (key == null) {
            key = "P|" + f.id() + "|" + original + "|" + wear;
            rememberKey(ik, key);
        }
        Entry done = CACHE.get(key);
        if (done != null) {
            done.lastUsed = net.minecraft.Util.getMillis();
            Live live = LIVE.get(done.rl);
            if (live != null) live.lastUsed = done.lastUsed;
            return done.rl;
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
            String path = "gun_finish/" + f.id() + "/" + wear + "/" + hex(original.toString());
            if (!f.animated) return put(key, out, path).rl;
            ResourceLocation rl = register(out, path);
            {
                Live live = new Live(
                        (DynamicTexture)
                                Minecraft.getInstance().getTextureManager().getTexture(rl),
                        src.argb,
                        src.w,
                        src.h,
                        f,
                        wear);
                live.lastUsed = net.minecraft.Util.getMillis();
                live.lastPaint = live.lastUsed;
                Live old = LIVE.put(rl, live);
                if (old != null) LIVE_ORDER.remove(old);
                LIVE_ORDER.add(live);
            }
            Entry prev = CACHE.put(key, new Entry(rl, (long) src.w * src.h * 4));
            if (prev != null) cacheBytes -= prev.bytes;
            cacheBytes += (long) src.w * src.h * 4;
            evict(); // только что созданная рисуется сейчас — KEEP_MS её бережёт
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
        for (Entry e : CACHE.values()) tm.release(e.rl);
        CACHE.clear();
        cacheBytes = 0;
        PENDING.clear();
        generation++;
        SOURCES.clear();
        sourcesBytes = 0;
        LIVE.clear();
        LIVE_ORDER.clear();
        liveCursor = 0;
        paintCredit = 0;
        KEY_STRINGS.clear();
        FAILED.clear();
        GunFinishParts.clear();
    }

    private static NativeImage buildNeutral(Src src, BitSet[] masks, float[] partLum, int wear) {
        int w = src.w, h = src.h;
        BitSet paint = masks[0];
        // светотень — в контрасте только крашеных пикселей: светлое дерево и хром не должны загонять тёмную
        // ствольную коробку в низ диапазона (узор на ней выходил почти чёрным)
        double[] range = paintedRange(src, paint);
        NativeImage out = new NativeImage(w, h, false);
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
        return out;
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
        if (known != null) {
            known.lastUsed = net.minecraft.Util.getMillis();
            return known;
        }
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
            s.lastUsed = net.minecraft.Util.getMillis();
            Src old = SOURCES.put(original, s);
            if (old != null) sourcesBytes -= old.bytes();
            sourcesBytes += s.bytes();
            evictSources(s.lastUsed);
            return s;
        } finally {
            img.close();
        }
    }

    /**
     * Сверх {@link #SOURCES_BUDGET_BYTES} — убрать давно не нужные родные пиксели (с начала порядка обращения).
     * Фоновое запекание держит свой {@link Src} само, ему уход из кэша не мешает.
     */
    private static void evictSources(long now) {
        if (sourcesBytes <= SOURCES_BUDGET_BYTES) return;
        for (var it = SOURCES.values().iterator(); it.hasNext() && sourcesBytes > SOURCES_BUDGET_BYTES; ) {
            Src s = it.next();
            if (now - s.lastUsed < KEEP_MS) break; // дальше по порядку — только свежее
            it.remove();
            sourcesBytes -= s.bytes();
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

    /**
     * Анимация ★ на иконках: видимые недавно текстуры перерисовываются и заливаются в GPU. Только поток клиента (он же
     * поток рендера). По кругу и в пределах {@link #PIXELS_PER_TICK}: каждая видимая — не чаще {@link #PAINT_MS}.
     */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onClientTick(net.minecraftforge.event.TickEvent.ClientTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.END || LIVE_ORDER.isEmpty()) return;
        paintCredit = Math.min(paintCredit + PIXELS_PER_TICK, 2 * PIXELS_PER_TICK);
        long ms = net.minecraft.Util.getMillis();
        double t = ms / 1000.0;
        int n = LIVE_ORDER.size();
        for (int i = 0; i < n && paintCredit > 0; i++) {
            if (liveCursor >= n) liveCursor = 0;
            Live live = LIVE_ORDER.get(liveCursor++);
            if (ms - live.lastUsed > IDLE_MS || ms - live.lastPaint < PAINT_MS) continue;
            NativeImage img = live.tex.getPixels();
            if (img == null) continue;
            paint(img, live.src, live.w, live.h, live.finish, t, live.wear);
            live.tex.upload();
            live.lastPaint = ms;
            paintCredit -= (long) live.w * live.h;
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
