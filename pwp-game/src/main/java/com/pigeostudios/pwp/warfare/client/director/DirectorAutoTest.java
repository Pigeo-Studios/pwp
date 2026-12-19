package com.pigeostudios.pwp.warfare.client.director;

import com.pigeostudios.pwp.warfare.director.DirectorPackets;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Прогон «Режиссёра» по сценарию без рук — для стенда и пробных дублей (как {@code UiGalleryShooter} для галереи).
 * Включается только флагом JVM клиента {@code -Dpwp.director.autotest=<файл>}; стартует, когда игрок в мире.
 * Строки сценария (# — комментарий): {@code wait <с>}, {@code cmd <команда без />}, {@code look <yaw> <pitch>},
 * {@code send <kit|loadout|crew|route|gunner|infantry|strike|take|scene|env> <аргументы>}, {@code action},
 * {@code send gunner <off|point|aim|enemy|fire>} ({@code fire} — один выстрел сейчас, как только ствол наведён),
 * {@code send drone <key|undo|clear|pick|fly [км/ч]|stop>} (полёт дрона по точкам и подрыв в конце),
 * {@code send fob <build|rally|finish> [blue|red]} (ФОБ или ралли под прицелом сразу целыми, достроить постройку),
 * {@code reset}, {@code camera <key|clear|mode|target|start|stop|speed|ramp|radius|height|orbit|behind> [число/режим]},
 * режимы камеры {@code path|orbit|follow|shell|watch|pov}; настройки «за снарядом» — {@code camera shell<параметр> N}
 * ({@link DirectorShellCamera#set}: behind, up, side, lead, radius, pick, hold, back, rise, smooth, blend, drift, roll,
 * bullets),
 * {@code screen <0..4>}, {@code close}, {@code team <BLUE|RED|AUTO>}, {@code shot <имя>}, {@code burst <имя> <кадров> <каждые N тиков>},
 * {@code quit}. Кадры — в {@code screenshots/director/}. Действия идут теми же пакетами, что у экрана: права
 * проверяет сервер.
 */
@OnlyIn(Dist.CLIENT)
@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class DirectorAutoTest {
    private static final Logger LOG = LoggerFactory.getLogger(DirectorAutoTest.class);
    private static final String SCRIPT = System.getProperty("pwp.director.autotest", "");

    private static List<String> lines;
    private static int pc;
    private static int waitTicks = 100; // дать миру прогрузиться
    private static String burstName;
    private static int burstLeft;
    private static int burstEvery;
    private static int burstTick;
    private static int burstIndex;

    private DirectorAutoTest() {}

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (SCRIPT.isEmpty() || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (lines == null && !load()) return;
        if (burstLeft > 0 && ++burstTick >= burstEvery) {
            burstTick = 0;
            burstLeft--;
            shot(String.format(Locale.ROOT, "%s_%03d", burstName, burstIndex++));
        }
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        while (pc < lines.size() && waitTicks == 0) {
            String line = lines.get(pc++).trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                run(mc, line);
            } catch (RuntimeException e) {
                LOG.warn("[DIRECTOR-TEST] строка «{}» не выполнена", line, e);
            }
        }
    }

    private static boolean load() {
        try {
            lines = new ArrayList<>(Files.readAllLines(Path.of(SCRIPT), StandardCharsets.UTF_8));
            LOG.info("[DIRECTOR-TEST] сценарий {}: {} строк", SCRIPT, lines.size());
            return true;
        } catch (IOException e) {
            LOG.warn("[DIRECTOR-TEST] сценарий не прочитан: {}", SCRIPT, e);
            lines = List.of();
            return false;
        }
    }

    private static void run(Minecraft mc, String line) {
        LOG.info("[DIRECTOR-TEST] {}", line);
        String[] a = line.split("\\s+");
        switch (a[0]) {
            case "wait" -> waitTicks = Math.max(1, Math.round(Float.parseFloat(a[1]) * 20));
            case "cmd" -> mc.player.connection.sendCommand(line.substring(4).trim());
            case "look" -> {
                mc.player.setYRot(Float.parseFloat(a[1]));
                mc.player.setXRot(Float.parseFloat(a[2]));
                mc.player.yRotO = mc.player.getYRot();
                mc.player.xRotO = mc.player.getXRot();
            }
            case "send" -> DirectorClient.send(packet(a));
            case "action" -> DirectorClient.action();
            case "reset" -> DirectorClient.reset();
            case "camera" -> camera(a);
            case "screen" -> {
                DirectorScreen.openTab(Integer.parseInt(a[1]));
                DirectorClient.request();
            }
            case "close" -> mc.setScreen(null);
                // своя команда — тем же пакетом, что экран выбора (без команды полная синхронизация снова откроет
                // выбор)
            case "team" -> com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.sendToServer(
                    new com.pigeostudios.pwp.warfare.network.PacketTeamSelect(a[1]));
            case "shot" -> shot(a[1]);
            case "burst" -> {
                burstName = a[1];
                burstLeft = Integer.parseInt(a[2]);
                burstEvery = Math.max(1, Integer.parseInt(a[3]));
                burstTick = burstEvery;
                burstIndex = 0;
            }
            case "quit" -> mc.stop();
            default -> LOG.warn("[DIRECTOR-TEST] неизвестная команда: {}", line);
        }
    }

    /** {@code send fob build|rally|finish [blue|red]}: действие маршрута fob/rally/finish (+ b/r — команда). */
    private static String fob(String[] a) {
        String what = a[2].equals("build") ? "fob" : a[2];
        if (what.equals("finish") || a.length < 4) return what;
        return what + (a[3].equalsIgnoreCase("red") ? "r" : "b");
    }

    private static Object packet(String[] a) {
        String p = a[1];
        return switch (p) {
            case "kit" -> new DirectorPackets.Kit(a[2], a[3]);
            case "loadout" -> new DirectorPackets.Loadout(a[2], a[3], a[4]);
            case "crew" -> new DirectorPackets.Crew(a[2], a[3]);
            case "route" -> new DirectorPackets.Route(
                    a[2], a.length > 3 ? Integer.parseInt(a[3]) : 0, a.length > 4 ? Integer.parseInt(a[4]) : 0);
            case "gunner" -> new DirectorPackets.Gunner(a[2]);
                // маршрут дрона идёт пакетом маршрута: действие с приставкой d, скорость — км/ч
            case "drone" -> new DirectorPackets.Route("d" + a[2], a.length > 3 ? Integer.parseInt(a[3]) : 60, 14);
            case "fob" -> new DirectorPackets.Route(fob(a), 60, 14);
            case "infantry" -> new DirectorPackets.Infantry(a[2], a.length > 3 ? a[3] : "");
            case "strike" -> new DirectorPackets.Strike(Boolean.parseBoolean(a[2]), Integer.parseInt(a[3]));
            case "take" -> new DirectorPackets.Take(a[2]);
            case "scene" -> new DirectorPackets.Scene(a[2], a.length > 3 ? a[3] : "");
            case "env" -> new DirectorPackets.Env(
                    a[2].equals("-") ? "" : a[2],
                    a[3].equals("-") ? "" : a[3],
                    Boolean.parseBoolean(a[4]),
                    Boolean.parseBoolean(a[5]));
            default -> throw new IllegalArgumentException("пакет " + p);
        };
    }

    private static void camera(String[] a) {
        switch (a[1]) {
            case "key" -> DirectorCamera.addKey();
            case "clear" -> DirectorCamera.KEYS.clear();
            case "mode" -> DirectorCamera.mode = DirectorCamera.Mode.valueOf(a[2].toUpperCase(Locale.ROOT));
            case "target" -> {
                if (!DirectorCamera.pickTarget()) LOG.warn("[DIRECTOR-TEST] цели под прицелом нет");
            }
            case "start" -> {
                if (!DirectorCamera.start()) LOG.warn("[DIRECTOR-TEST] камера не стартовала");
            }
            case "stop" -> DirectorCamera.stop();
            case "speed" -> DirectorCamera.speed = Integer.parseInt(a[2]);
            case "ramp" -> DirectorCamera.ramp = Integer.parseInt(a[2]);
            case "radius" -> DirectorCamera.radius = Integer.parseInt(a[2]);
            case "orbit" -> DirectorCamera.orbitSpeed = Integer.parseInt(a[2]);
            case "behind" -> DirectorCamera.behind = Integer.parseInt(a[2]);
            case "height" -> DirectorCamera.height = Integer.parseInt(a[2]);
            default -> {
                boolean shell =
                        a[1].startsWith("shell") && a.length > 2 && DirectorShellCamera.set(a[1].substring(5), a[2]);
                if (!shell) LOG.warn("[DIRECTOR-TEST] camera: неизвестно {}", a[1]);
            }
        }
    }

    private static void shot(String name) {
        Minecraft mc = Minecraft.getInstance();
        try {
            Files.createDirectories(mc.gameDirectory.toPath().resolve("screenshots/director"));
        } catch (IOException e) {
            LOG.warn("[DIRECTOR-TEST] нет папки кадров", e);
        }
        // состояние — в момент снимка (запись файла идёт позже, в фоне)
        LOG.info(
                "[DIRECTOR-TEST] кадр {}: глаза {} поворот {}/{} камера {} время {} {} экран {} чанки {} эффекты {}",
                name,
                mc.player == null ? "-" : mc.player.getEyePosition(),
                mc.player == null ? 0 : mc.player.getYRot(),
                mc.player == null ? 0 : mc.player.getXRot(),
                mc.getCameraEntity() == null
                        ? "-"
                        : mc.getCameraEntity().getClass().getSimpleName(),
                mc.level == null ? -1 : mc.level.getDayTime(),
                mc.gameMode == null ? "-" : mc.gameMode.getPlayerMode(),
                mc.screen == null ? "-" : mc.screen.getClass().getSimpleName(),
                mc.levelRenderer.getChunkStatistics(),
                mc.player == null ? "-" : mc.player.getActiveEffects());
        Screenshot.grab(mc.gameDirectory, "director/" + name + ".png", mc.getMainRenderTarget(), msg -> {});
    }
}
