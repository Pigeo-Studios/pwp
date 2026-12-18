package com.pigeostudios.pwp.warfare.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.vehicles.CrewRules;
import com.pigeostudios.pwp.warfare.vehicles.VehicleCategory;
import com.pigeostudios.pwp.warfare.vehicles.VehicleGuide;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.match.GameModes;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.KeyNames;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Гайд по технике в HUD (docs/VEHICLE_GUIDE.md): сел в машину — в левом стеке карточка «Имя · Категория» и строки
 * {@link VehicleGuide}: что это, кто нужен, твоё место, ремонт и БК, если подбили. Первые {@link
 * VehicleGuide#FULL_SHOWS} посадок каждого вида — полная, дальше — свёрнутая. Пересел — свёрнутая про новое место.
 * Счётчик посадок — {@code config/pwp_vehicle_guide.json}; выключить — «Настройки интерфейса PWP».
 */
@OnlyIn(Dist.CLIENT)
public final class VehicleGuideHud {
    private static final Logger LOG = LoggerFactory.getLogger(VehicleGuideHud.class);
    private static final String FILE = "pwp_vehicle_guide.json";

    private static UUID vehicle;
    private static int seat = -2;
    private static boolean full;
    private static long until;
    private static long shownAt;
    private static KeyMapping changeSeat;
    private static KeyMapping engine;
    private static KeyMapping dismount;
    // клавиши ищутся по имени один раз, и «нет такой» (мод не стоит) — тоже запоминается
    private static boolean changeSeatLooked;
    private static boolean engineLooked;
    /** С какого тика ждём запись машины от сервера (первая посадка); -1 — не ждём. */
    private static long waitSince = -1;
    /** Сколько ждать запись машины: у чужой/неотмеченной её не будет — тогда карточка без категории, как раньше. */
    private static final long WAIT_RECORD_TICKS = 40;

    // запись машины — по UUID, пока список техники тот же (сервер присылает новый список целиком)
    private static UUID recId;
    private static List<WarfareWorldData.VehicleRecord> recList;
    private static WarfareWorldData.VehicleRecord recCached;

    // строки карточки — пересобираются, только когда сменилось то, из чего они строятся
    private static List<VehicleGuide.Line> cardLines = List.of();
    private static WarfareWorldData.VehicleRecord cardRec;
    private static int cardSeat = Integer.MIN_VALUE;
    private static boolean cardFull;
    private static String cardKit;
    private static String cardMode;
    private static boolean cardBuilt;

    private VehicleGuideHud() {}

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        Entity root =
                mc.player.getVehicle() == null ? null : mc.player.getVehicle().getRootVehicle();
        if (!(root instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity v)) {
            vehicle = null;
            seat = -2;
            waitSince = -1;
            return;
        }
        long now = mc.level.getGameTime();
        int mySeat = v.getSeatIndex(mc.player);
        WarfareWorldData.VehicleRecord rec = record(v.getUUID());
        String category = rec == null || rec.category == null ? "" : rec.category;
        if (!v.getUUID().equals(vehicle)) {
            // запись машины ещё не пришла — вид по пустой категории посчитал бы посадку не тому виду: ждём
            if (rec == null && WarfareUiSettings.VEHICLE_GUIDE.get()) {
                if (waitSince < 0 || now < waitSince) waitSince = now;
                if (now - waitSince < WAIT_RECORD_TICKS) return;
            }
            waitSince = -1;
            vehicle = v.getUUID();
            seat = mySeat;
            if (!WarfareUiSettings.VEHICLE_GUIDE.get()) {
                until = 0;
                return;
            }
            VehicleGuide.Kind kind = VehicleGuide.kindOf(category);
            int shown = shown(kind);
            full = VehicleGuide.showFull(shown);
            saveShown(kind, shown + 1);
            shownAt = now;
            until = now + VehicleGuide.seconds(full, lines(rec, mySeat, full)) * 20L;
        } else if (mySeat != seat) {
            seat = mySeat;
            if (!WarfareUiSettings.VEHICLE_GUIDE.get()) return;
            full = false;
            shownAt = now;
            until = now + VehicleGuide.seconds(false, lines(rec, mySeat, false)) * 20L;
        }
        if (now >= until || !WHud.hudVisible()) return;
        float o = Math.min(1F, (until - now) / 20F) * Math.min(1F, (now - shownAt + 1) / 4F);
        // листаем по VehicleGuide.PER_PAGE строк: левая колонка вмещает только 2–3 плашки
        draw(g, mc, v, category, VehicleGuide.page(lines(rec, mySeat, full), now - shownAt), o);
    }

    /** Строки карточки; та же машина, место, кит и режим — прошлый список, без пересборки. */
    private static List<VehicleGuide.Line> lines(WarfareWorldData.VehicleRecord rec, int mySeat, boolean full) {
        String kit = ClientData.myCurrentKit;
        String mode = ClientData.gameMode;
        if (cardBuilt
                && rec == cardRec
                && mySeat == cardSeat
                && full == cardFull
                && java.util.Objects.equals(kit, cardKit)
                && java.util.Objects.equals(mode, cardMode)) return cardLines;
        cardLines = buildLines(rec, mySeat, full);
        cardRec = rec;
        cardSeat = mySeat;
        cardFull = full;
        cardKit = kit;
        cardMode = mode;
        cardBuilt = true;
        return cardLines;
    }

    private static List<VehicleGuide.Line> buildLines(WarfareWorldData.VehicleRecord rec, int mySeat, boolean full) {
        String category = rec == null || rec.category == null ? "" : rec.category;
        String type = rec == null ? "" : rec.type;
        boolean kitOk = CrewRules.hasCorrectKit(type, ClientData.myCurrentKit);
        VehicleGuide.Context ctx =
                new VehicleGuide.Context(category, type, mySeat, kitOk, GameModes.isTraining(ClientData.gameMode));
        return full ? VehicleGuide.full(ctx) : VehicleGuide.compact(ctx);
    }

    private static void draw(
            GuiGraphics g, Minecraft mc, Entity v, String category, List<VehicleGuide.Line> lines, float o) {
        var font = PWPTheme.Fonts.display();
        var stack = WHud.zones().left();
        String catKey = VehicleCategory.langKey(category);
        String value = catKey == null ? "" : Component.translatable(catKey).getString();
        WHud.stackPlate(
                g,
                font,
                stack,
                WarfareIcon.VEHICLE,
                v.getType().getDescription(),
                value,
                WTheme.HUD_VALUE,
                -1F,
                PWPTheme.Colors.ACCENT,
                o);
        for (VehicleGuide.Line line : lines) {
            Object[] args = new Object[line.keys().size()];
            for (int i = 0; i < args.length; i++)
                args[i] = keyName(mc, line.keys().get(i));
            WHud.hintPlate(
                    g,
                    font,
                    stack,
                    line.warn() ? WarfareIcon.PERSON : null,
                    Component.translatable(line.key(), args),
                    line.warn() ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT,
                    o);
        }
    }

    /** Имя клавиши по раскладке игрока ({@code KeyNames.of}); клавиши нет (мод не стоит) — «?». */
    public static Component keyName(Minecraft mc, VehicleGuide.KeyRef ref) {
        KeyMapping k =
                switch (ref) {
                    case VEHICLE_MENU -> ModKeyBindings.VEHICLE_MENU_KEY;
                    case CHANGE_SEAT -> {
                        if (!changeSeatLooked) {
                            changeSeat = byName(mc, "key.superbwarfare.change_seat");
                            changeSeatLooked = true;
                        }
                        yield changeSeat;
                    }
                    case ENGINE -> {
                        if (!engineLooked) {
                            engine = byName(mc, "key.fcp.engine_toggle");
                            engineLooked = true;
                        }
                        yield engine;
                    }
                        // у техники SBW своя клавиша выхода (по умолчанию не Shift) — подсказка берёт её
                    case DISMOUNT -> dismount != null
                            ? dismount
                            : (dismount = orElse(byName(mc, "key.superbwarfare.dismount"), mc.options.keyShift));
                };
        return k == null ? Component.literal("?") : KeyNames.of(k);
    }

    private static KeyMapping orElse(KeyMapping k, KeyMapping fallback) {
        return k != null ? k : fallback;
    }

    private static KeyMapping byName(Minecraft mc, String name) {
        for (KeyMapping k : mc.options.keyMappings) if (name.equals(k.getName())) return k;
        return null;
    }

    private static WarfareWorldData.VehicleRecord record(UUID id) {
        List<WarfareWorldData.VehicleRecord> list = ClientData.clientVehicles;
        if (id.equals(recId) && list == recList) return recCached;
        WarfareWorldData.VehicleRecord found = null;
        for (var r : list)
            if (id.equals(r.uuid)) {
                found = r;
                break;
            }
        recId = id;
        recList = list;
        recCached = found;
        return found;
    }

    // ───────────────────────────── счётчик посадок ─────────────────────────────

    private static JsonObject cache;

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve(FILE);
    }

    private static JsonObject all() {
        if (cache != null) return cache;
        cache = new JsonObject();
        Path f = file();
        if (Files.isRegularFile(f)) {
            try {
                JsonElement root = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8));
                if (root.isJsonObject()) cache = root.getAsJsonObject();
            } catch (IOException | RuntimeException ex) {
                LOG.warn("Гайд по технике: не прочитан {} — показы с нуля", f, ex);
            }
        }
        return cache;
    }

    static int shown(VehicleGuide.Kind kind) {
        JsonElement e = all().get(kind.id());
        try {
            return e != null && e.isJsonPrimitive() ? e.getAsInt() : 0;
        } catch (NumberFormatException ex) {
            LOG.warn("Гайд по технике: счётчик «{}» не число", kind.id(), ex);
            return 0;
        }
    }

    static void saveShown(VehicleGuide.Kind kind, int n) {
        JsonObject a = all();
        int v = Math.min(n, 999);
        // счётчик упёрся в потолок — файл тот же, не пишем его с потока рендера на каждой посадке
        JsonElement old = a.get(kind.id());
        if (old != null && old.isJsonPrimitive() && old.getAsJsonPrimitive().isNumber() && old.getAsInt() == v) return;
        a.addProperty(kind.id(), v);
        try {
            Files.writeString(file(), a.toString(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LOG.warn("Гайд по технике: не записан {}", file(), ex);
        }
    }
}
