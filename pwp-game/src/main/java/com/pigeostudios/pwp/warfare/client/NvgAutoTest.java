package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.server.LayerSkyService;
import com.pwp.api.match.layer.NvgDevice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Самопроверка картинки ПНВ без рук ({@code -Dpwp.nvg.autotest=true}, как галерея UI): клиент в любом мире ставит
 * <b>себе</b> ночь (только картинка, сервер не знает), по очереди включает приборы, туман и снимает кадры в
 * {@code screenshots/nvg_autotest_*.png}, потом закрывается. Право на ПНВ здесь не проверяется — это только вид.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
final class NvgAutoTest {
    private static final Logger LOG = LoggerFactory.getLogger(NvgAutoTest.class);
    private static final boolean ON = Boolean.getBoolean("pwp.nvg.autotest");
    /** Тиков в мире до первого кадра (прогрузка чанков) и между шагами (шторка + прогрев ~0,8 с). */
    private static final int SETTLE = 300, STEP = 50;

    private static int ticks;

    private NvgAutoTest() {}

    /**
     * Шаг: погода, прибор, наклон взгляда (отрицательный — вверх, на звёзды) и «лампа» — светящийся блок только на
     * клиенте в 8 блоках перед глазами (ореол засветки).
     */
    private record Step(String name, String weather, int fog, NvgDevice device, float pitch, boolean lamp) {
        Step(String name, String weather, int fog, NvgDevice device) {
            this(name, weather, fog, device, 0F, false);
        }
    }

    private static final Step[] STEPS = {
        new Step("0_night_off", "clear", 0, null),
        new Step("1_mono", "clear", 0, NvgDevice.MONO),
        new Step("2_pnv10t", "clear", 0, NvgDevice.PNV10T),
        new Step("3_fcb2200", "clear", 0, NvgDevice.FCB2200),
        new Step("4_gpnvg", "clear", 0, NvgDevice.GPNVG),
        new Step("5_fog_off", "fog", 80, null),
        new Step("6_fog_mono", "fog", 80, NvgDevice.MONO),
        new Step("7_rain_gpnvg", "rain", 0, NvgDevice.GPNVG),
        new Step("8_sky_gpnvg", "clear", 0, NvgDevice.GPNVG, -45F, false),
        new Step("9_sky_mono", "clear", 0, NvgDevice.MONO, -45F, false),
        new Step("10_lamp_off", "clear", 0, null, 0F, true),
        new Step("11_lamp_mono", "clear", 0, NvgDevice.MONO, 0F, true),
        new Step("12_lamp_pnv10t", "clear", 0, NvgDevice.PNV10T, 0F, true)
    };

    /** Где поставлена клиентская лампа (null — нет). */
    private static BlockPos lamp;

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent event) {
        if (!ON || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            ticks = 0;
            return;
        }
        ticks++;
        // ночь только у себя: сервер каждую секунду шлёт своё время — ставим каждый тик
        mc.level.setDayTime(18_000L);
        if (mc.screen != null) mc.setScreen(null);
        int i = (ticks - SETTLE) / STEP;
        if (ticks < SETTLE) {
            apply(STEPS[0]);
            return;
        }
        if (i >= STEPS.length) {
            LOG.info("ПНВ-самопроверка: кадры сняты, выход");
            mc.stop();
            return;
        }
        Step s = STEPS[i];
        int inStep = (ticks - SETTLE) % STEP;
        if (inStep == 0) apply(s);
        if (inStep == STEP - 1) {
            Screenshot.grab(
                    mc.gameDirectory,
                    "nvg_autotest_" + s.name + ".png",
                    mc.getMainRenderTarget(),
                    msg -> LOG.info("ПНВ-самопроверка: {} — {}", s.name, msg.getString()));
        }
    }

    private static void apply(Step s) {
        ClientLayerSky.accept(new LayerSkyService.Sky("autotest", "", "", "night", s.weather, s.fog, false, "all"));
        ClientLayerSky.debugNvg(s.device);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        mc.player.setXRot(s.pitch);
        mc.player.xRotO = s.pitch;
        if (s.lamp && lamp == null) {
            // только у себя: сервер про блок не знает, после выхода мир не меняется
            Vec3 look = Vec3.directionFromRotation(0F, mc.player.getYRot());
            BlockPos at = BlockPos.containing(mc.player.getEyePosition().add(look.scale(8.0)));
            if (mc.level.getBlockState(at).isAir()) {
                mc.level.setBlock(at, Blocks.GLOWSTONE.defaultBlockState(), 3);
                lamp = at;
            }
        }
    }
}
