package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.server.LayerSkyService;
import com.pwp.api.match.layer.NvgDevice;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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

    /** Блок сцены относительно глаз: вперёд по взгляду, вверх, вправо (в блоках). */
    private record Put(double fwd, double up, double side, BlockState state) {}

    private static final Put[] NONE = {};
    private static final Put[] LAMP = {new Put(8, 0, 0, Blocks.GLOWSTONE.defaultBlockState())};

    /**
     * Шаг: погода, прибор, наклон взгляда (отрицательный — вверх, на звёзды), сцена — блоки только на клиенте перед
     * глазами (ореол засветки), {@code bob} — камера в фазе покачивания шага (маска источника не должна «съезжать»).
     */
    private record Step(String name, String weather, int fog, NvgDevice device, float pitch, Put[] scene, boolean bob) {
        Step(String name, String weather, int fog, NvgDevice device) {
            this(name, weather, fog, device, 0F, NONE, false);
        }

        Step(String name, NvgDevice device, Put... scene) {
            this(name, "clear", 0, device, 0F, scene, false);
        }
    }

    /** Стенка 3×3 в {@code fwd} блоках, сдвинутая вправо на {@code side} (закрывает часть источника). */
    private static Put[] wall(double fwd, double side, Put... extra) {
        List<Put> out = new ArrayList<>(List.of(extra));
        for (int y = -1; y <= 1; y++) {
            for (int x = -1; x <= 1; x++) out.add(new Put(fwd, y, side + x, Blocks.STONE.defaultBlockState()));
        }
        return out.toArray(Put[]::new);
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
        new Step("8_sky_gpnvg", "clear", 0, NvgDevice.GPNVG, -45F, NONE, false),
        new Step("9_sky_mono", "clear", 0, NvgDevice.MONO, -45F, NONE, false),
        new Step("10_lamp_off", null, LAMP),
        new Step("11_lamp_mono", NvgDevice.MONO, LAMP),
        new Step("12_lamp_pnv10t", NvgDevice.PNV10T, LAMP),
        // факел и фонарь: светится пламя/колба, а не весь куб воздуха вокруг
        new Step("13_torch_off", null, new Put(5, 0, 0, Blocks.TORCH.defaultBlockState())),
        new Step("14_torch_mono", NvgDevice.MONO, new Put(5, 0, 0, Blocks.TORCH.defaultBlockState())),
        new Step("15_lantern_pnv10t", NvgDevice.PNV10T, new Put(5, 0, 1, Blocks.LANTERN.defaultBlockState())),
        // стена закрывает левую половину светокамня: закрытая часть не светит
        new Step("16_wall_off", null, wall(5, -1.5, LAMP[0])),
        new Step("17_wall_mono", NvgDevice.MONO, wall(5, -1.5, LAMP[0])),
        // вдали — ореол той же ширины, вплотную — блок на пол-экрана с той же каймой
        new Step("18_far_mono", NvgDevice.MONO, new Put(30, 0, 0, Blocks.GLOWSTONE.defaultBlockState())),
        new Step("19_close_mono", NvgDevice.MONO, new Put(2.5, 0, 0, Blocks.GLOWSTONE.defaultBlockState())),
        new Step("20_bob_mono", "clear", 0, NvgDevice.MONO, 0F, LAMP, true)
    };

    /** Клиентские блоки текущей сцены (вернуть в воздух при смене шага). */
    private static final List<BlockPos> placed = new ArrayList<>();
    /** Покачивание камеры шага включено. */
    private static boolean bob;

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
        if (bob) {
            // фаза шага с заметным сдвигом и наклоном камеры (GameRenderer.bobView), каждый тик — иначе тик гасит
            mc.player.walkDist = mc.player.walkDistO = 0.25F;
            mc.player.bob = mc.player.oBob = 0.1F;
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
        bob = s.bob;
        // только у себя: сервер про блоки не знает, после выхода мир не меняется
        for (BlockPos at : placed) mc.level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
        placed.clear();
        Vec3 look = Vec3.directionFromRotation(0F, mc.player.getYRot());
        Vec3 right = new Vec3(-look.z, 0, look.x);
        for (Put put : s.scene) {
            BlockPos at = BlockPos.containing(mc.player
                    .getEyePosition()
                    .add(look.scale(put.fwd))
                    .add(0, put.up, 0)
                    .add(right.scale(put.side)));
            if (!mc.level.getBlockState(at).isAir()) continue;
            mc.level.setBlock(at, put.state, 3);
            placed.add(at);
        }
    }
}
