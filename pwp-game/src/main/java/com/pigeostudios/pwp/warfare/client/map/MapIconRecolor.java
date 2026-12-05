package com.pigeostudios.pwp.warfare.client.map;

import com.mojang.blaze3d.platform.NativeImage;
import com.pigeostudios.pwp.warfare.map.MapIconRoles;
import com.pwp.coreclient.gui.theme.TeamColors;
import com.pwp.coreclient.ui.color.TeamPalette;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Значки карты, компаса и меток в мире в цветах режима цветового зрения (docs/COLORBLIND.md). Код рисует
 * {@code map_icons/<база>_g/_r/_y.png} как раньше; при палитре, отличной от обычной, или при включённых формах здесь
 * собираются их копии из «карт ролей» генератора ({@link MapIconRoles}) и регистрируются под ТЕМИ ЖЕ
 * ResourceLocation — {@link TextureManager#register} подменяет текстуру для всех, кто её рисует. Обычная палитра без
 * форм — подмена снимается ({@link TextureManager#release}), рисуются файлы из jar.
 *
 * <p>Пересборка — на клиентском (рендер-) потоке в конце тика: настройка может смениться при загрузке файла, когда
 * текстур ещё нет.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class MapIconRecolor {
    private static final Logger LOG = LoggerFactory.getLogger(MapIconRecolor.class);
    private static final String DIR = "textures/gui/map_icons/";

    private static volatile boolean dirty;
    private static List<MapIconRoles.Entry> entries;
    private static final Map<String, int[]> ROLE_CACHE = new HashMap<>();
    private static final List<ResourceLocation> OVERRIDDEN = new ArrayList<>();

    private MapIconRecolor() {}

    /** Подписка на палитру (из настройки клиента warfare). */
    public static void init() {
        TeamColors.onChange(() -> dirty = true);
    }

    /** После перезагрузки ресурсов (F3+T, ресурс-пак) — пересобрать из свежих карт ролей. */
    public static void onResourcesReloaded() {
        ROLE_CACHE.clear();
        entries = null;
        dirty = true;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !dirty) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return; // идёт загрузка ресурсов — дождаться
        dirty = false;
        try {
            rebuild(mc, TeamColors.palette(), TeamColors.shapes());
        } catch (RuntimeException ex) {
            LOG.warn("Значки карты: не перекрашены под режим цвета — остаются обычные", ex);
        }
    }

    private static void rebuild(Minecraft mc, TeamPalette palette, boolean shapes) {
        TextureManager tm = mc.getTextureManager();
        for (ResourceLocation rl : OVERRIDDEN) tm.release(rl);
        OVERRIDDEN.clear();
        if (palette.equals(TeamPalette.NORMAL) && !shapes) return;
        if (entries == null) entries = MapIconRoles.parse(readIndex(mc));
        int n = 0;
        for (MapIconRoles.Entry en : entries) {
            int[] role = role(mc, en.roleFor(shapes));
            if (role == null) continue;
            int body = MapIconRoles.bodyColor(palette, en);
            int side = (int) Math.round(Math.sqrt(role.length));
            NativeImage img = new NativeImage(side, side, true);
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    img.setPixelRGBA(x, y, toAbgr(MapIconRoles.compose(role[y * side + x], body, en.plate())));
                }
            }
            ResourceLocation rl = new ResourceLocation("pwpwarfare", DIR + en.target() + ".png");
            tm.register(rl, new DynamicTexture(img));
            OVERRIDDEN.add(rl);
            n++;
        }
        LOG.info("Значки карты: {} перекрашено под режим {} (формы: {})", n, palette.vision(), shapes);
    }

    private static List<String> readIndex(Minecraft mc) {
        List<String> lines = new ArrayList<>();
        Optional<Resource> res =
                mc.getResourceManager().getResource(new ResourceLocation("pwpwarfare", DIR + "roles/index.txt"));
        if (res.isEmpty()) {
            LOG.warn("Значки карты: нет roles/index.txt — перекраска под режим цвета выключена");
            return lines;
        }
        try (BufferedReader r =
                new BufferedReader(new InputStreamReader(res.get().open(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) lines.add(l);
        } catch (IOException ex) {
            LOG.warn("Значки карты: не прочитан roles/index.txt", ex);
        }
        return lines;
    }

    /** Пиксели карты ролей (ARGB построчно), с кэшем до перезагрузки ресурсов. */
    private static int[] role(Minecraft mc, String name) {
        int[] cached = ROLE_CACHE.get(name);
        if (cached != null) return cached;
        Optional<Resource> res =
                mc.getResourceManager().getResource(new ResourceLocation("pwpwarfare", DIR + "roles/" + name + ".png"));
        if (res.isEmpty()) {
            LOG.warn("Значки карты: нет карты ролей {}", name);
            return null;
        }
        try (InputStream in = res.get().open();
                NativeImage img = NativeImage.read(in)) {
            int w = img.getWidth(), h = img.getHeight();
            if (w != h) {
                LOG.warn("Значки карты: карта ролей {} не квадратная ({}x{})", name, w, h);
                return null;
            }
            int[] px = new int[w * h];
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) px[y * w + x] = fromAbgr(img.getPixelRGBA(x, y));
            }
            ROLE_CACHE.put(name, px);
            return px;
        } catch (IOException ex) {
            LOG.warn("Значки карты: не прочитана карта ролей {}", name, ex);
            return null;
        }
    }

    /** NativeImage хранит пиксель как ABGR. */
    private static int toAbgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb >> 16) & 0xFF) | ((argb & 0xFF) << 16);
    }

    private static int fromAbgr(int abgr) {
        return toAbgr(abgr);
    }
}
