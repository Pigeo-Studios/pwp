package com.pigeostudios.pwp.warfare.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.tutorial.Tutorial;
import com.pigeostudios.pwp.warfare.tutorial.Tutorial.Step;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Обучение новичка на клиенте (этап 5 ROADMAP): шаги — чистый {@link Tutorial}, показ — подсказки
 * {@code tutorial.*} в {@link WarfareHints} (плашка справа сверху, та же система «что дальше»).
 * Прогресс — на аккаунт: {@code config/pwp_tutorial.json} ({@code {"<uuid>": "ROLE", …}}, JsonObject вручную).
 * Выключатель «Обучение новичка» ({@link WarfareUiSettings#TUTORIAL}) — пропустить. Ничего не шлёт на сервер.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TutorialClient {
    private static final Logger LOG = LoggerFactory.getLogger(TutorialClient.class);
    private static final String FILE = "pwp_tutorial.json";

    private static Tutorial tutorial;
    private static UUID owner;
    private static boolean justFinished;
    private static int tickCounter;
    /** Когда показан текущий шаг (мс) — для шагов-пояснений. */
    private static long stepSince = System.currentTimeMillis();
    /** Игрок был в ноке, пока шло обучение (шаг «медик» засчитан). */
    private static boolean sawDowned;
    /** Игрок зажимал рацию (отряд, командиры, прямая), пока шло обучение (шаг «рация» засчитан). */
    private static boolean spokeRadio;
    /** Игрок начинал перевязку бинтом — себя или подъём товарища (шаг «бинт» засчитан). */
    private static boolean usedBandage;
    /** Дальше этого от спавна своего мейна — точно вне мейна (страховка, если состояние зоны не пришло). */
    private static final double FAR_FROM_MAIN = 200.0;

    private TutorialClient() {}

    /** Сейчас показывается шаг {@code s} (обучение включено и не пройдено). */
    public static boolean showing(Step s) {
        return active() && tutorial.step() == s;
    }

    /** Обучение идёт — обычные подсказки тех же шагов (команда/отряд/роль) молчат, чтобы не дублировать. */
    public static boolean active() {
        // в лобби из шагов обучения ничего не сделать (нет команд/отрядов/китов) — только на матч-сервере
        return WarfareUiSettings.TUTORIAL.get()
                && tutorial != null
                && !tutorial.done()
                && ClientData.matchSynced
                && !com.pwp.coreclient.lobby.LobbyHud.isOnLobby()
                && !matchOver();
    }

    /**
     * Бой кончился (победа, итоги): команда есть, а боя и ожидания нет — подсказка обучения не висит поверх итогов.
     * Шаги до деплоя (команда, отряд, роль) идут в ожидании и так не прячутся.
     */
    private static boolean matchOver() {
        if (Minecraft.getInstance().screen instanceof com.pigeostudios.pwp.warfare.client.gui.VictoryScreen)
            return true;
        return tutorial.step().ordinal() >= Step.DEPLOY.ordinal()
                && ClientStaging.hasTeam()
                && !ClientData.isGameStarted
                && !ClientStaging.isWaiting()
                && !ClientStaging.isCountdown();
    }

    /** Обучение только что пройдено (для разовой поздравительной подсказки). */
    public static boolean justFinished() {
        return justFinished;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        if (!p.getUUID().equals(owner)) {
            owner = p.getUUID();
            tutorial = new Tutorial(loadStep(owner));
            justFinished = false;
            spokeRadio = false;
            usedBandage = false;
            stepSince = System.currentTimeMillis();
        }
        // короткое нажатие рации и начало перевязки ловим каждый тик: раз в 10 тиков их можно пропустить
        if (active()) {
            if (RadioPtt.active) spokeRadio = true;
            if (p.isUsingItem() && p.getUseItem().getItem() instanceof com.pigeostudios.pwp.medicine.item.BandageItem)
                usedBandage = true;
        }
        if (++tickCounter % 10 != 0) return;
        if (!active()) {
            stepSince = System.currentTimeMillis(); // время пояснения идёт только пока оно показывается
            return;
        }
        if (ClientData.DOWNED_PLAYERS.contains(p.getId())) sawDowned = true;
        Step before = tutorial.step();
        Step now = tutorial.update(snapshot(p));
        if (now != before) {
            saveStep(owner, now);
            stepSince = System.currentTimeMillis();
            if (now == Step.DONE) justFinished = true;
        }
    }

    /** Живой вне своего мейна: по состоянию зоны с сервера или по расстоянию до спавна мейна. */
    private static boolean outsideMain(LocalPlayer p) {
        if (!ClientSafetyState.inMainZone) return true;
        String team = p.getTeam() != null ? p.getTeam().getName() : "";
        var spawns = "Blue".equalsIgnoreCase(team)
                ? ClientData.blueSpawns
                : "Red".equalsIgnoreCase(team) ? ClientData.redSpawns : null;
        if (spawns == null) return false;
        var main = spawns.get(p.level().dimension().location().toString());
        return main != null && main.distToCenterSqr(p.position()) > FAR_FROM_MAIN * FAR_FROM_MAIN;
    }

    private static Tutorial.Snapshot snapshot(LocalPlayer p) {
        boolean alive = p.isAlive() && !p.isSpectator();
        boolean battle = ClientData.isGameStarted;
        boolean onPoint = false;
        if (battle && alive) {
            for (WarfareWorldData.CapturePoint cp : ClientData.allCapturePoints) {
                if (cp.area != null && cp.area.contains(p.position())) {
                    onPoint = true;
                    break;
                }
            }
        }
        boolean screenFree = Minecraft.getInstance().screen == null;
        return new Tutorial.Snapshot(
                ClientStaging.hasTeam(),
                ClientStaging.mySquad() != null,
                ClientStaging.hasKit(),
                battle,
                alive && outsideMain(p),
                onPoint,
                screenFree ? (int) ((System.currentTimeMillis() - stepSince) / 1000L) : 0,
                sawDowned,
                !ClientData.activeMarkers.isEmpty(),
                spokeRadio,
                usedBandage);
    }

    // ───────────────────────────── файл прогресса ─────────────────────────────

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static JsonObject readAll() {
        Path f = file();
        if (!Files.isRegularFile(f)) return new JsonObject();
        try {
            JsonElement root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
            if (root.isJsonObject()) return root.getAsJsonObject();
        } catch (IOException | RuntimeException ex) {
            LOG.warn("Обучение: не прочитан {} — начинаем с первого шага", f, ex);
        }
        return new JsonObject();
    }

    private static Step loadStep(UUID id) {
        JsonElement e = readAll().get(id.toString());
        if (e == null || !e.isJsonPrimitive()) return Step.TEAM;
        // по имени шага: новые шаги в середине порядка не включают обучение заново у прошедших
        return Step.fromSaved(e.getAsString());
    }

    private static void saveStep(UUID id, Step step) {
        JsonObject all = readAll();
        all.addProperty(id.toString(), step.name());
        try {
            Files.writeString(file(), all.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LOG.warn("Обучение: не записан {}", file(), ex);
        }
    }
}
