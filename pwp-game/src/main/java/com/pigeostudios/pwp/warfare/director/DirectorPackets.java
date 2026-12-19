package com.pigeostudios.pwp.warfare.director;

import com.google.gson.JsonObject;
import com.pigeostudios.pwp.warfare.bots.BotFire;
import com.pwp.api.net.Net;
import com.pwp.api.net.Validate;
import com.pwp.api.security.PwpPermissions;
import com.pwp.api.security.StaffPerm;
import com.pwp.coreclient.network.data.AdminAction;
import com.pwp.coreclient.network.data.DataRequests;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * Экран «Режиссёр»: пакет на действие, всё — ADMIN и в аудит-лог ({@link AdminAction#runLocal}). Клиент шлёт только
 * идентификаторы (кого выбрал, id кита, имя сцены); что под ними и где точка — решает сервер по самому режиссёру.
 */
public final class DirectorPackets {
    public static final String DATA_TYPE = "director";

    public static final String KIT = "director.kit";
    public static final String LOADOUT = "director.loadout";
    public static final String CREW = "director.crew";
    public static final String ROUTE = "director.route";
    public static final String GUNNER = "director.gunner";
    public static final String INFANTRY = "director.infantry";
    public static final String STRIKE = "director.strike";
    public static final String TAKE = "director.take";
    public static final String SCENE = "director.scene";
    public static final String ENV = "director.env";
    public static final String CAMERA = "director.camera";

    private DirectorPackets() {}

    private static void run(ServerPlayer s, String action, String details, Supplier<String> body) {
        AdminAction.runLocal(s, action, StaffPerm.DIRECTOR, details, body);
    }

    private static String sel(String spec) {
        return DirectorSelect.parse(spec) == null ? "selection" : null;
    }

    public static void registerData() {
        DataRequests.register(DATA_TYPE, new DataRequests.Handler() {
            @Override
            public CompletableFuture<JsonObject> fetch(ServerPlayer p, JsonObject q) {
                return DataRequests.empty();
            }

            @Override
            public String toJson(ServerPlayer p, JsonObject q, JsonObject r) {
                if (!PwpPermissions.has(p, StaffPerm.DIRECTOR)) {
                    JsonObject o = new JsonObject();
                    o.addProperty("error", AdminAction.ERR_NO_PERMISSION);
                    return o.toString();
                }
                return DirectorService.info(p).toString();
            }
        });
    }

    /** В самый конец канала warfare. */
    public static int register(SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Kit.class, Kit::encode, Kit::decode)
                .c2s(Loadout.class, Loadout::encode, Loadout::decode)
                .c2s(Crew.class, Crew::encode, Crew::decode)
                .c2s(Route.class, Route::encode, Route::decode)
                .c2s(Gunner.class, Gunner::encode, Gunner::decode)
                .c2s(Infantry.class, Infantry::encode, Infantry::decode)
                .c2s(Strike.class, Strike::encode, Strike::decode)
                .c2s(Take.class, Take::encode, Take::decode)
                .c2s(Scene.class, Scene::encode, Scene::decode)
                .c2s(Env.class, Env::encode, Env::decode)
                .c2s(CameraAt.class, CameraAt::encode, CameraAt::decode)
                .nextId();
    }

    /** Кит {@code kit} (или {@code $me} — «как у меня») выбранным ботам. */
    public record Kit(String selection, String kit) implements Net.C2S {
        public static void encode(Kit m, FriendlyByteBuf b) {
            b.writeUtf(m.selection, 48);
            b.writeUtf(m.kit, 64);
        }

        public static Kit decode(FriendlyByteBuf b) {
            return new Kit(b.readUtf(48), b.readUtf(64));
        }

        @Override
        public String validate() {
            return Validate.first(sel(selection), kit.isEmpty() ? "kit" : null);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, KIT, selection + " " + kit, () -> DirectorService.kit(s, DirectorSelect.parse(selection), kit));
        }
    }

    /** Набор снаряжения: {@code save} — мой инвентарь под именем, {@code give} — выбранным, {@code delete}. */
    public record Loadout(String action, String name, String selection) implements Net.C2S {
        public static void encode(Loadout m, FriendlyByteBuf b) {
            b.writeUtf(m.action, 8);
            b.writeUtf(m.name, 32);
            b.writeUtf(m.selection, 48);
        }

        public static Loadout decode(FriendlyByteBuf b) {
            return new Loadout(b.readUtf(8), b.readUtf(32), b.readUtf(48));
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.oneOf("action", action, "save", "give", "delete"),
                    DirectorSelect.cleanName(name) == null ? "name" : null,
                    sel(selection));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, LOADOUT, action + " " + name, () -> switch (action) {
                case "save" -> DirectorService.saveLoadout(s, name);
                case "give" -> DirectorService.giveLoadout(s, DirectorSelect.parse(selection), name);
                default -> DirectorService.deleteLoadout(name);
            });
        }
    }

    /** Посадить выбранных в машину под прицелом: водитель, наводчик, десант, все места; {@code out} — высадить. */
    public record Crew(String selection, String role) implements Net.C2S {
        public static void encode(Crew m, FriendlyByteBuf b) {
            b.writeUtf(m.selection, 48);
            b.writeUtf(m.role, 12);
        }

        public static Crew decode(FriendlyByteBuf b) {
            return new Crew(b.readUtf(48), b.readUtf(12));
        }

        @Override
        public String validate() {
            return Validate.first(
                    sel(selection),
                    Validate.oneOf(
                            "role",
                            role,
                            DirectorDrive.ROLE_DRIVER,
                            DirectorDrive.ROLE_GUNNER,
                            DirectorDrive.ROLE_PASSENGERS,
                            DirectorDrive.ROLE_FILL,
                            DirectorDrive.ROLE_OUT));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, CREW, selection + " " + role, () -> DirectorService.crew(s, DirectorSelect.parse(selection), role));
        }
    }

    /**
     * Маршрут и колонна: {@code add/undo/clear} — точки (где стоит режиссёр), {@code column} — машины с ботами за
     * рулём в колонну, {@code line} — и выстроить их, {@code speed} — скорость (км/ч) и интервал, {@code invert} —
     * руль наоборот. Маршрут дрона ({@link DirectorDrone}): {@code dkey/dundo/dclear} — точки (где глаза режиссёра),
     * {@code dpick} — дрон под прицелом, {@code dfly} — лететь со скоростью {@code speedKmh}, {@code dstop}.
     * Постройки без лопаты ({@link DirectorFob}): {@code fob/fobb/fobr} — ФОБ под прицелом, {@code rally/rallyb/rallyr} —
     * ралли, {@code finish} — достроить постройку под прицелом.
     */
    public record Route(String action, int speedKmh, int gap) implements Net.C2S {
        public static void encode(Route m, FriendlyByteBuf b) {
            b.writeUtf(m.action, 8);
            b.writeVarInt(m.speedKmh);
            b.writeVarInt(m.gap);
        }

        public static Route decode(FriendlyByteBuf b) {
            return new Route(b.readUtf(8), b.readVarInt(), b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.oneOf(
                            "action", action, "add", "undo", "clear", "column", "line", "speed", "invert", "dkey",
                            "dundo", "dclear", "dpick", "dfly", "dstop", "fob", "fobb", "fobr", "rally", "rallyb",
                            "rallyr", "finish"),
                    Validate.range("speed", speedKmh, 3, 120),
                    Validate.range("gap", gap, 4, 60));
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, ROUTE, action + " " + speedKmh + " " + gap, () -> switch (action) {
                case "column" -> DirectorService.column(s, false);
                case "line" -> DirectorService.column(s, true);
                case "speed" -> {
                    DirectorService.routeSettings(speedKmh, gap);
                    yield null;
                }
                case "invert" -> {
                    DirectorDrive.invertSteer = !DirectorDrive.invertSteer;
                    DirectorDrive.reset();
                    yield null;
                }
                case "dkey" -> DirectorDrone.key(s);
                case "dundo" -> DirectorDrone.undo();
                case "dclear" -> DirectorDrone.clear();
                case "dpick" -> DirectorDrone.pick(s);
                case "dfly" -> DirectorDrone.fly(s, speedKmh);
                case "dstop" -> DirectorDrone.stop(s);
                case "fob", "fobb", "fobr", "rally", "rallyb", "rallyr", "finish" -> DirectorFob.run(s, action);
                default -> DirectorService.route(s, action);
            });
        }
    }

    /**
     * Наводчики: {@code off}, {@code point} — по точке под прицелом (огонь на «Мотор!»), {@code aim} — навести и
     * молчать, {@code enemy} — по ближайшему врагу; {@code fire} — один выстрел сейчас (действие, режим не меняет).
     */
    public record Gunner(String mode) implements Net.C2S {
        public static void encode(Gunner m, FriendlyByteBuf b) {
            b.writeUtf(m.mode, 8);
        }

        public static Gunner decode(FriendlyByteBuf b) {
            return new Gunner(b.readUtf(8));
        }

        @Override
        public String validate() {
            return Validate.oneOf(
                    "mode",
                    mode,
                    DirectorScene.GUNNER_OFF,
                    DirectorScene.GUNNER_POINT,
                    DirectorScene.GUNNER_ENEMY,
                    DirectorScene.GUNNER_AIM,
                    DirectorService.GUNNER_FIRE);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, GUNNER, mode, () -> DirectorService.gunner(s, mode));
        }
    }

    /** Пехота на «Мотор!»: {@code here} — к точке под прицелом, {@code stay}, {@code keep} — цель та же; и огонь. */
    public record Infantry(String goal, String fire) implements Net.C2S {
        public static void encode(Infantry m, FriendlyByteBuf b) {
            b.writeUtf(m.goal, 8);
            b.writeUtf(m.fire, 8);
        }

        public static Infantry decode(FriendlyByteBuf b) {
            return new Infantry(b.readUtf(8), b.readUtf(8));
        }

        @Override
        public String validate() {
            return Validate.first(
                    Validate.oneOf("goal", goal, "here", "stay", "keep"), BotFire.byId(fire) == null ? "fire" : null);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, INFANTRY, goal + " " + fire, () -> DirectorService.infantry(s, goal, fire));
        }
    }

    /** Артналёт по точке под прицелом через {@code delay} с после «Мотор!». */
    public record Strike(boolean on, int delay) implements Net.C2S {
        public static void encode(Strike m, FriendlyByteBuf b) {
            b.writeBoolean(m.on);
            b.writeVarInt(m.delay);
        }

        public static Strike decode(FriendlyByteBuf b) {
            return new Strike(b.readBoolean(), b.readVarInt());
        }

        @Override
        public String validate() {
            return Validate.range("delay", delay, 0, 120);
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, STRIKE, on + " " + delay, () -> DirectorService.strike(s, on, delay));
        }
    }

    /** Дубль: {@code remember}, {@code action} («Мотор!»), {@code cut} («Стоп»), {@code reset}, {@code end}. */
    public record Take(String action) implements Net.C2S {
        public static void encode(Take m, FriendlyByteBuf b) {
            b.writeUtf(m.action, 8);
        }

        public static Take decode(FriendlyByteBuf b) {
            return new Take(b.readUtf(8));
        }

        @Override
        public String validate() {
            return Validate.oneOf("action", action, "remember", "action", "cut", "reset", "end");
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, TAKE, action, () -> switch (action) {
                case "remember" -> DirectorService.remember(s);
                case "action" -> DirectorService.action(s);
                case "cut" -> DirectorService.cut();
                case "reset" -> DirectorService.reset(s);
                default -> DirectorService.end(s);
            });
        }
    }

    /** Сцены: {@code save/load/delete} по имени, {@code new}, шаблоны {@code assault} и {@code column}. */
    public record Scene(String action, String name) implements Net.C2S {
        public static void encode(Scene m, FriendlyByteBuf b) {
            b.writeUtf(m.action, 8);
            b.writeUtf(m.name, 32);
        }

        public static Scene decode(FriendlyByteBuf b) {
            return new Scene(b.readUtf(8), b.readUtf(32));
        }

        @Override
        public String validate() {
            String bad = Validate.oneOf("action", action, "save", "load", "delete", "new", "assault", "column");
            if (bad != null) return bad;
            boolean named = action.equals("save") || action.equals("load") || action.equals("delete");
            return named && DirectorSelect.cleanName(name) == null ? "name" : null;
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, SCENE, action + " " + name, () -> switch (action) {
                case "save" -> DirectorService.saveScene(s, name);
                case "load" -> DirectorService.loadScene(s, name);
                case "delete" -> DirectorService.deleteScene(s, name);
                case "new" -> DirectorService.newScene();
                default -> DirectorService.template(s, action);
            });
        }
    }

    /** Съёмка: время суток и погода (пусто — не трогать), бессмертие ботов, неуязвимость машин сцены. */
    public record Env(String time, String weather, boolean immortal, boolean armor) implements Net.C2S {
        public static void encode(Env m, FriendlyByteBuf b) {
            b.writeUtf(m.time, 8);
            b.writeUtf(m.weather, 8);
            b.writeBoolean(m.immortal);
            b.writeBoolean(m.armor);
        }

        public static Env decode(FriendlyByteBuf b) {
            return new Env(b.readUtf(8), b.readUtf(8), b.readBoolean(), b.readBoolean());
        }

        @Override
        public String validate() {
            if (!time.isEmpty() && !DirectorService.TIMES.contains(time)) return "time";
            return !weather.isEmpty() && !DirectorService.WEATHERS.contains(weather) ? "weather" : null;
        }

        @Override
        public void handle(ServerPlayer s) {
            run(
                    s,
                    ENV,
                    time + " " + weather + " " + immortal + " " + armor,
                    () -> DirectorService.env(s, time, weather, immortal, armor));
        }
    }

    /**
     * Камера встаёт в первую позу дубля: сервер сам переносит режиссёра-наблюдателя (иначе скачок дальше 10 блоков
     * за тик сервер отвергает «moved too quickly» и дёргает камеру назад). Только наблюдатель — в бою не телепорт.
     */
    public record CameraAt(double x, double y, double z, float yaw, float pitch) implements Net.C2S {
        public static void encode(CameraAt m, FriendlyByteBuf b) {
            b.writeDouble(m.x);
            b.writeDouble(m.y);
            b.writeDouble(m.z);
            b.writeFloat(m.yaw);
            b.writeFloat(m.pitch);
        }

        public static CameraAt decode(FriendlyByteBuf b) {
            return new CameraAt(b.readDouble(), b.readDouble(), b.readDouble(), b.readFloat(), b.readFloat());
        }

        @Override
        public String validate() {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return "pos";
            if (Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000 || y < -128 || y > 512) return "pos";
            return Float.isFinite(yaw) && Float.isFinite(pitch) ? null : "angle";
        }

        @Override
        public void handle(ServerPlayer s) {
            run(s, CAMERA, String.format(java.util.Locale.ROOT, "%.0f %.0f %.0f", x, y, z), () -> {
                // запрос наблюдателя камеры мог ещё не дойти — камера всегда летит наблюдателем
                if (!s.isSpectator()) s.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
                s.teleportTo(s.serverLevel(), x, y, z, yaw, Math.max(-90, Math.min(90, pitch)));
                return null;
            });
        }
    }
}
