package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.server.LayerSkyService;
import com.pwp.api.match.layer.NvgDevice;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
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

    /**
     * Блок сцены относительно глаз: вперёд по взгляду, вверх, вправо (в блоках); {@code grid} — по сетке блоков от блока
     * глаз вдоль ближайшей стороны света (комната без щелей при любом повороте).
     */
    private record Put(double fwd, double up, double side, BlockState state, boolean grid) {
        Put(double fwd, double up, double side, BlockState state) {
            this(fwd, up, side, state, false);
        }
    }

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
        new Step("20_bob_mono", "clear", 0, NvgDevice.MONO, 0F, LAMP, true),
        // закрытая комната без света: в ПНВ темно и зернисто, а не как на улице; с проёмом — улица за ним светлее
        new Step("21_room_off", null, room(false)),
        new Step("22_room_mono", NvgDevice.MONO, room(false)),
        new Step("23_room_gpnvg", NvgDevice.GPNVG, room(false)),
        new Step("24_window_mono", NvgDevice.MONO, room(true)),
        // тьма NightDarkness + фонарь Open Lights (тестовый луч от глаз, без ствола): пятно света в темноте
        new Step("25_beam_off", null, NONE),
        new Step("26_beam_room_off", null, room(false)),
        new Step("27_beam_lamp_off", null, wall(6, 0, new Put(4, -1, 2, Blocks.TORCH.defaultBlockState())))
    };

    /** Комната 9×9 из камня вокруг глаз (пол — земля), {@code window} — проём 3×2 в стене перед взглядом. */
    private static Put[] room(boolean window) {
        List<Put> out = new ArrayList<>();
        BlockState stone = Blocks.STONE.defaultBlockState();
        for (int f = -4; f <= 4; f++) {
            for (int sd = -4; sd <= 4; sd++) {
                out.add(new Put(f, 2, sd, stone, true));
                if (Math.abs(f) != 4 && Math.abs(sd) != 4) continue;
                for (int up = -1; up <= 1; up++) {
                    if (window && f == 4 && Math.abs(sd) <= 1 && up <= 0) continue;
                    out.add(new Put(f, up, sd, stone, true));
                }
            }
        }
        return out.toArray(Put[]::new);
    }

    /** Клиентские блоки текущей сцены (вернуть в воздух при смене шага). */
    private static final List<BlockPos> placed = new ArrayList<>();
    /** Что стояло на месте блоков сцены (трава, снег) — вернуть после шага. */
    private static final List<BlockState> replaced = new ArrayList<>();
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
        Beam.init();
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
            Beam.on = false;
            LOG.info("ПНВ-самопроверка: кадры сняты, выход");
            mc.stop();
            return;
        }
        Step s = STEPS[i];
        Beam.on = s.name.contains("_beam");
        int inStep = (ticks - SETTLE) % STEP;
        if (inStep == 0) apply(s);
        if (inStep == STEP - 1) {
            BlockPos eye = BlockPos.containing(mc.player.getEyePosition());
            LOG.info(
                    "ПНВ-самопроверка: {} — свет у глаз: небо {}, блоки {}; {}; луч Open Lights: {}",
                    s.name,
                    mc.level.getBrightness(LightLayer.SKY, eye),
                    mc.level.getBrightness(LightLayer.BLOCK, eye),
                    NightDarkness.debugLine(),
                    FlashlightReach.status());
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
        for (int k = placed.size() - 1; k >= 0; k--) mc.level.setBlock(placed.get(k), replaced.get(k), 3);
        placed.clear();
        replaced.clear();
        Vec3 look = Vec3.directionFromRotation(0F, mc.player.getYRot());
        Vec3 right = new Vec3(-look.z, 0, look.x);
        BlockPos eyeBlock = BlockPos.containing(mc.player.getEyePosition());
        Direction ahead = Direction.fromYRot(mc.player.getYRot());
        Direction toRight = ahead.getClockWise();
        for (Put put : s.scene) {
            BlockPos at = put.grid
                    ? eyeBlock.relative(ahead, (int) put.fwd)
                            .relative(toRight, (int) put.side)
                            .above((int) put.up)
                    : BlockPos.containing(mc.player
                            .getEyePosition()
                            .add(look.scale(put.fwd))
                            .add(0, put.up, 0)
                            .add(right.scale(put.side)));
            BlockState was = mc.level.getBlockState(at);
            // комната (grid) ставится и поверх травы/снега — иначе щели; одиночные блоки — только в воздух
            if (put.grid ? was.isCollisionShapeFullBlock(mc.level, at) : !was.isAir()) continue;
            mc.level.setBlock(at, put.state, 3);
            placed.add(at);
            replaced.add(was);
        }
        // свет клиентских блоков: пересчитать сразу и перестроить секции (иначе комната «светится» небом)
        mc.level.getChunkSource().getLightEngine().runLightUpdates();
        for (BlockPos at : placed) {
            mc.levelRenderer.setSectionDirtyWithNeighbors(
                    SectionPos.blockToSectionCoord(at.getX()),
                    SectionPos.blockToSectionCoord(at.getY()),
                    SectionPos.blockToSectionCoord(at.getZ()));
        }
    }

    /**
     * Тестовый луч Open Lights от глаз (как фонарь TACZ Open Lights, профиль по умолчанию): шаги {@code *_beam*}.
     * Рефлексией — Open Lights необязателен и не в compileOnly.
     */
    private static final class Beam {
        static boolean on;
        private static boolean tried;
        private static Object key;
        private static java.lang.reflect.Method spot, defaults, add;

        static {
            if (ON) register();
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static void register() {
            try {
                Class<?> event = Class.forName("com.cappleapple.openlights.api.client.CollectLightsEvent");
                Class<?> keyCls = Class.forName("com.cappleapple.openlights.api.client.LightKey");
                Class<?> lights = Class.forName("com.cappleapple.openlights.api.client.BeamLights");
                Class<?> profiles = Class.forName("com.cappleapple.openlights.beam.BeamProfiles");
                Class<?> profile = Class.forName("com.cappleapple.openlights.beam.BeamProfile");
                Class<?> def = Class.forName("com.cappleapple.openlights.api.client.LightDefinition");
                key = keyCls.getConstructor(net.minecraft.resources.ResourceLocation.class, java.util.UUID.class)
                        .newInstance(
                                new net.minecraft.resources.ResourceLocation("pwpwarfare", "autotest"),
                                new java.util.UUID(0x5057504E5647L, 1L));
                spot = lights.getMethod("spot", Vec3.class, Vec3.class, Vec3.class, profile);
                defaults = profiles.getMethod("clientDefaults");
                add = event.getMethod("add", keyCls, def);
                net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(
                        net.minecraftforge.eventbus.api.EventPriority.NORMAL,
                        false,
                        (Class) event,
                        (java.util.function.Consumer) Beam::collect);
            } catch (ReflectiveOperationException | LinkageError ex) {
                LOG.warn("ПНВ-самопроверка: Open Lights нет — шаги с лучом без фонаря", ex);
            }
        }

        static void init() {
            if (!tried) tried = true; // загрузка класса регистрирует слушатель
        }

        private static void collect(Object event) {
            Minecraft mc = Minecraft.getInstance();
            if (!on || mc.player == null) return;
            try {
                Vec3 eye = mc.player.getEyePosition(mc.getFrameTime());
                Vec3 look = mc.player.getViewVector(mc.getFrameTime());
                Vec3 at = eye.add(look.scale(0.3)).add(0, -0.15, 0);
                add.invoke(event, key, spot.invoke(null, at, look, new Vec3(0, 1, 0), defaults.invoke(null)));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                com.pwp.api.util.LogOnce.warn(LOG, "nvg-autotest-beam", "ПНВ-самопроверка: луч не добавлен", ex);
            }
        }
    }
}
