package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.LayerSkyService;
import com.pwp.api.match.layer.LayerSky;
import com.pwp.api.match.layer.LayerTime;
import com.pwp.api.match.layer.LayerWeather;
import com.pwp.coreclient.lobby.LayerText;
import com.pwp.coreclient.ui.KeyNames;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Небо слоя на клиенте ({@link LayerSkyService.Sky}): туман слоя (дальность одна на всех — {@link LayerSky}), серая
 * дымка «Тумана», потолок яркости ночью (настройка «Яркость» не превращает ночь в день) и ПНВ — клавиша (N) → сервер
 * проверяет право → {@link LayerSkyService.NvgState} → картинка прибора {@link NvgPostEffect} (усиление света, зерно,
 * труба, засветка). Время и погоду мира ставит сервер.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class ClientLayerSky {
    /** ПНВ: включить/выключить (право по слою проверяет сервер). По умолчанию N. */
    public static final KeyMapping NVG_KEY = new KeyMapping(
            "key.pwpwarfare.nvg",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_N,
            "key.categories.pwpwarfare");

    /** Клавиша ПНВ шлемов WRB-Armor ({@code warbornrenewed}). */
    private static final String WRB_NVG_KEY = "key.warbornrenewed.nvg_toggle";

    /** Запасной фильтр ПНВ (шейдер не загрузился): зелёный поверх мира, под HUD. */
    private static final int NVG_TINT = 0x3818FF40;
    /** Тёмная виньетка запасного фильтра по краям. */
    private static final int NVG_EDGE = 0x70000800;
    /** Прогрев трубки после включения, мс. */
    private static final long NVG_WARMUP_MS = 450;
    /** Дальность прибора в блоках: ясно / осадки (капли и брызги гасят картинку раньше). */
    private static final float NVG_RANGE = 96F;

    private static final float NVG_RANGE_WET = 64F;

    private static volatile LayerSkyService.Sky sky;
    /** ПНВ включён (решает сервер, {@link LayerSkyService.NvgState}). */
    private static volatile boolean nvgOn;

    private static long nvgOnAt;
    /** Яркость игрока до потолка ночи; NaN — потолок не ставили. */
    private static double savedGamma = Double.NaN;

    private ClientLayerSky() {}

    /** Пакет сервера: слой матча (пустой id — слоя нет). */
    public static void accept(LayerSkyService.Sky s) {
        sky = s == null || s.layer().isEmpty() ? null : s;
        if (sky == null) nvgOn = false;
        if (!dark()) restoreGamma();
    }

    /** Пакет сервера: ПНВ включён/выключен. Звук — тонкий писк трубки (в шлеме WRB свой звук у мода). */
    public static void nvgState(boolean on) {
        if (on == nvgOn) return;
        nvgOn = on;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (on) nvgOnAt = net.minecraft.Util.getMillis();
        if (p == null || helmetDown(p)) return;
        p.playSound(on ? SoundEvents.BEACON_ACTIVATE : SoundEvents.BEACON_DEACTIVATE, 0.25F, 2.0F);
    }

    /** Текущий слой матча или null. */
    public static LayerSkyService.Sky current() {
        return sky;
    }

    private static boolean dark() {
        LayerSkyService.Sky s = sky;
        return s != null && LayerTime.of(s.time()).dark();
    }

    private static boolean nvgAvailable() {
        LayerSkyService.Sky s = sky;
        return s != null && ("all".equals(s.nvg()) || "leaders".equals(s.nvg()));
    }

    /**
     * Добавка к подписи «карта · режим» на заставке: «Ночь, туман · ПНВ — N». null — день и ясно или слоя нет (и в превью
     * галереи).
     */
    public static Component introSuffix() {
        LayerSkyService.Sky s = sky;
        if (s == null) return null;
        Component skyText = LayerText.sky(s.time(), s.weather());
        if (skyText == null) return null;
        MutableComponent out = Component.empty().append(skyText);
        if (nvgAvailable() && dark()) {
            out.append(" · ").append(Component.translatable("pwpwarfare.nvg.hint", KeyNames.of(NVG_KEY)));
        }
        return out;
    }

    // ---------- туман ----------

    @SubscribeEvent
    public static void onFog(ViewportEvent.RenderFog event) {
        LayerSkyService.Sky s = sky;
        if (s == null || s.fog() <= 0 || event.getType() != FogType.NONE) return;
        float far = LayerSky.farPlane(event.getFarPlaneDistance(), s.fog());
        float near = LayerSky.nearPlane(event.getNearPlaneDistance(), far, s.fog());
        if (far == event.getFarPlaneDistance() && near == event.getNearPlaneDistance()) return;
        event.setFarPlaneDistance(far);
        event.setNearPlaneDistance(near);
        // Forge 47: без отмены событие изменённые границы не применяет
        event.setCanceled(true);
    }

    /** «Туман» — серая дымка вместо голубого неба на горизонте; яркость остаётся от времени суток. */
    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        LayerSkyService.Sky s = sky;
        if (s == null || LayerWeather.of(s.weather()) != LayerWeather.FOG) return;
        float lum = Math.max(event.getRed(), Math.max(event.getGreen(), event.getBlue()));
        float grey = 0.78F * lum;
        event.setRed(event.getRed() * 0.35F + grey * 0.65F);
        event.setGreen(event.getGreen() * 0.35F + grey * 0.66F);
        event.setBlue(event.getBlue() * 0.35F + grey * 0.68F);
    }

    // ---------- яркость и ПНВ ----------

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        while (NVG_KEY.consumeClick()) {
            // вне слоя (лобби, старый матч) клавиша молчит: на ней ничего нет
            if (sky == null || mc.player == null || helmetKeyDoesIt(mc)) continue;
            PacketHandler.INSTANCE.sendToServer(new LayerSkyService.NvgToggle());
        }
        capGamma(mc);
    }

    /**
     * В шлеме WRB с ПНВ клавиша мода на той же кнопке (в сборке обе на N) сама опускает очки, сервер подхватывает NBT
     * шлема ({@code LayerSkyService.syncHelmets}). Свой запрос в этом случае переключил бы очки второй раз — назад.
     */
    private static boolean helmetKeyDoesIt(Minecraft mc) {
        if (com.pigeostudios.pwp.warfare.util.NvgHelmets.worn(mc.player).isEmpty()) return false;
        for (KeyMapping k : mc.options.keyMappings) {
            if (WRB_NVG_KEY.equals(k.getName())) return !k.isUnbound() && k.same(NVG_KEY);
        }
        return false;
    }

    /** Ночью «Яркость» не выше {@link LayerSky#NIGHT_GAMMA_CAP}: свою настройку игрок получит обратно после боя. */
    private static void capGamma(Minecraft mc) {
        if (!dark()) {
            restoreGamma();
            return;
        }
        LayerSkyService.Sky s = sky;
        OptionInstance<Double> gamma = mc.options.gamma();
        double now = gamma.get();
        double capped = LayerSky.gamma(now, LayerTime.of(s.time()));
        if (capped >= now) return;
        // игрок поднял яркость (или первый тик ночи) — запомнить его значение и прижать
        savedGamma = now;
        gamma.set(capped);
    }

    private static void restoreGamma() {
        if (Double.isNaN(savedGamma)) return;
        Minecraft mc = Minecraft.getInstance();
        OptionInstance<Double> gamma = mc.options.gamma();
        double cap = LayerSky.NIGHT_GAMMA_CAP;
        // вернуть, только если сейчас стоит наш потолок (игрок мог сам убавить ниже)
        if (Math.abs(gamma.get() - cap) < 1e-6) {
            gamma.set(savedGamma);
            mc.options.save();
        }
        savedGamma = Double.NaN;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        sky = null;
        nvgOn = false;
        restoreGamma();
    }

    private static boolean helmetDown(LocalPlayer p) {
        return com.pigeostudios.pwp.warfare.util.NvgHelmets.down(com.pigeostudios.pwp.warfare.util.NvgHelmets.worn(p));
    }

    /** Рисовать наш прибор: ночь, сервер включил, живой, очки шлема WRB не опущены (там картинка мода). */
    private static boolean nvgVisible() {
        if (!nvgOn || !dark()) return false;
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && p.isAlive() && !helmetDown(p);
    }

    /** Глубина мира для дальности прибора — до рук (их проход стирает глубину). */
    @SubscribeEvent
    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_LEVEL && nvgVisible()) NvgPostEffect.captureDepth();
    }

    /** Картинка ПНВ поверх мира и рук, до HUD; шейдер недоступен — простой зелёный фильтр. */
    @SubscribeEvent
    public static void onRenderGui(RenderGuiEvent.Pre event) {
        if (!nvgVisible()) return;
        float warm = Math.min(1F, (net.minecraft.Util.getMillis() - nvgOnAt) / (float) NVG_WARMUP_MS);
        float power = warm * warm * (3F - 2F * warm);
        LayerSkyService.Sky s = sky;
        float range = s != null && LayerWeather.of(s.weather()).precipitation() ? NVG_RANGE_WET : NVG_RANGE;
        if (NvgPostEffect.render(power, range)) return;
        var g = event.getGuiGraphics();
        int w = event.getWindow().getGuiScaledWidth();
        int h = event.getWindow().getGuiScaledHeight();
        g.fill(0, 0, w, h, NVG_TINT);
        int edge = Math.max(8, Math.min(w, h) / 10);
        g.fillGradient(0, 0, w, edge, NVG_EDGE, 0);
        g.fillGradient(0, h - edge, w, h, 0, NVG_EDGE);
    }

    /** Регистрация клавиши ПНВ на шине мода. */
    @OnlyIn(Dist.CLIENT)
    @Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        private Keys() {}

        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(NVG_KEY);
        }
    }
}
