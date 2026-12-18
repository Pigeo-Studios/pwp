package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.build.SupplyCredit;
import com.pigeostudios.pwp.warfare.build.TruckSupply;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.MainZoneFireGuard;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * Логистика как в Squad — единственная точка: у грузовика снабжения один бак стройки и боеприпасов
 * ({@link WarfareKeys#VEHICLE_BUILD} + {@link WarfareKeys#VEHICLE_MATS} ≤ {@link WarfareKeys#VEHICLE_MAX_MATS}),
 * выгрузка в свой ФОБ и загрузка (мейн — бесплатно, ФОБ — перенос) — пункты меню техники (J), правила —
 * {@link TruckSupply}. Раньше грузовик сбрасывал ящики (стройки или патронов), ящики служили мини-ФОБом и бесплатно
 * чинили технику.
 */
public final class LogisticsService {
    private LogisticsService() {}

    /** Сделать машину логистической: ёмкость из конфига, запас пополам. */
    public static void initTruck(Entity v) {
        WarfareData d = WarfareData.of(v);
        int cap = WarfareConfig.SUPPLY_TRUCK_CAPACITY.get();
        d.putBoolean(WarfareKeys.IS_SUPPLY_TRUCK, true);
        d.putInt(WarfareKeys.VEHICLE_MAX_MATS, cap);
        d.putInt(WarfareKeys.VEHICLE_BUILD, TruckSupply.half(cap));
        d.putInt(WarfareKeys.VEHICLE_MATS, TruckSupply.half(cap));
    }

    public static boolean isTruck(Entity v) {
        return WarfareData.of(v).getBoolean(WarfareKeys.IS_SUPPLY_TRUCK);
    }

    public static int build(Entity v) {
        return WarfareData.of(v).getInt(WarfareKeys.VEHICLE_BUILD);
    }

    public static int ammo(Entity v) {
        return WarfareData.of(v).getInt(WarfareKeys.VEHICLE_MATS);
    }

    public static int capacity(Entity v) {
        return WarfareData.of(v).getInt(WarfareKeys.VEHICLE_MAX_MATS);
    }

    /** Ближайший построенный ФОБ своей команды в радиусе стройки от машины; null — нет. */
    public static HubBlockEntity nearbyFob(ServerLevel level, Entity v, String team) {
        return nearbyFob(level, v, team, false);
    }

    /**
     * Ближайший ФОБ своей команды в радиусе стройки от машины; {@code unbuilt} — и недостроенный (как в Squad:
     * логистику выгружают у радио сразу, ещё до достройки лопатой). null — нет.
     */
    public static HubBlockEntity nearbyFob(ServerLevel level, Entity v, String team, boolean unbuilt) {
        WarfareWorldData data = WarfareWorldData.get(level);
        double r = WarfareConfig.HUB_BUILD_RADIUS.get();
        String dim = level.dimension().location().toString();
        HubBlockEntity best = null;
        double bestD = r * r;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if ((!h.constructed && !unbuilt) || !team.equalsIgnoreCase(h.team) || !dim.equals(h.dimension)) continue;
            double d = h.pos.getCenter().distanceToSqr(v.position());
            if (d <= bestD && level.getBlockEntity(h.pos) instanceof HubBlockEntity hub) {
                best = hub;
                bestD = d;
            }
        }
        return best;
    }

    /**
     * Построенный ФОБ своей команды в радиусе стройки от блока, в том же измерении (куда идёт возврат материалов при
     * разборе постройки). null — нет: возврата нет.
     */
    public static HubBlockEntity nearbyFob(ServerLevel level, net.minecraft.core.BlockPos pos, String team) {
        if (team == null) return null;
        WarfareWorldData data = WarfareWorldData.get(level);
        double r = WarfareConfig.HUB_BUILD_RADIUS.get();
        String dim = level.dimension().location().toString();
        HubBlockEntity best = null;
        double bestD = r * r;
        for (WarfareWorldData.HubInfo h : data.structures.hubs) {
            if (!h.constructed || !team.equalsIgnoreCase(h.team) || !dim.equals(h.dimension)) continue;
            double d = h.pos.distSqr(pos);
            if (d <= bestD && level.getBlockEntity(h.pos) instanceof HubBlockEntity hub) {
                best = hub;
                bestD = d;
            }
        }
        return best;
    }

    /**
     * Что можно сделать с грузовиком здесь: [выгрузить (у своего ФОБа, и недостроенного), забрать с ФОБа (только
     * достроенного), загрузить на мейне].
     */
    public static boolean[] context(ServerLevel level, Entity v, String team) {
        boolean main = MainZoneFireGuard.inAnyMainZone(v);
        boolean anyFob = nearbyFob(level, v, team, true) != null;
        boolean builtFob = anyFob && nearbyFob(level, v, team) != null;
        return new boolean[] {anyFob, builtFob, main};
    }

    private static boolean unloads(Job job) {
        return job == Job.UNLOAD_BUILD || job == Job.UNLOAD_AMMO || job == Job.UNLOAD_ALL;
    }

    // ================================================================ перенос во времени (как удержание в Squad)

    /** Что делает задача переноса. */
    public enum Job {
        UNLOAD_BUILD,
        UNLOAD_AMMO,
        UNLOAD_ALL,
        LOAD_BUILD,
        LOAD_AMMO,
        SPLIT
    }

    /** Задача переноса у машины: идёт по {@link TruckSupply#RATE_PER_SECOND} в секунду, пока цель не достигнута. */
    private static final class Task {
        final Job job;
        final java.util.UUID player;
        final net.minecraft.world.phys.Vec3 start;
        final ServerLevel level;
        int remaining; // LOAD_*: сколько ещё забрать
        int targetBuild, targetAmmo; // SPLIT
        int moved;

        Task(Job job, ServerPlayer p, Entity v) {
            this.job = job;
            this.player = p.getUUID();
            this.start = v.position();
            this.level = p.serverLevel();
        }
    }

    private static final java.util.Map<Integer, Task> TASKS = new java.util.HashMap<>();

    /** Груз грузовика сидящим в нём (раз в секунду): запас, ёмкость, где стоит (0 поле, 1 ФОБ, 2 мейн, 3 недостроенный ФОБ), идёт ли перенос. */
    public record Cargo(int entityId, int build, int ammo, int cap, int where, boolean busy)
            implements com.pwp.api.net.Net.S2C {
        public static void encode(Cargo m, net.minecraft.network.FriendlyByteBuf b) {
            b.writeVarInt(m.entityId);
            b.writeVarInt(m.build);
            b.writeVarInt(m.ammo);
            b.writeVarInt(m.cap);
            b.writeByte(m.where);
            b.writeBoolean(m.busy);
        }

        public static Cargo decode(net.minecraft.network.FriendlyByteBuf b) {
            return new Cargo(
                    b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readByte(), b.readBoolean());
        }

        @Override
        public void handleClient() {
            com.pigeostudios.pwp.warfare.client.ClientLogistics.onCargo(entityId, build, ammo, cap, where, busy);
        }
    }

    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new com.pwp.api.net.Net.Registrar(ch, id)
                .s2c(Cargo.class, Cargo::encode, Cargo::decode)
                .nextId();
    }

    /** Разослать груз сидящим в грузовиках. */
    private static void sendCargo(net.minecraft.server.MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Entity root = p.getRootVehicle();
            if (root == p || !isTruck(root)) continue;
            String team = WarfareData.of(root).getString(WarfareKeys.VEHICLE_TEAM);
            // у своего ФОБа — «выгрузить»; у недостроенного (выгружать можно сразу) — ещё и «достройте лопатой»
            int where;
            if (MainZoneFireGuard.inAnyMainZone(root)) where = 2;
            else if (nearbyFob(p.serverLevel(), root, team) != null) where = 1;
            else where = nearbyFob(p.serverLevel(), root, team, true) != null ? 3 : 0;
            com.pigeostudios.pwp.warfare.network.PacketHandler.INSTANCE.send(
                    net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p),
                    new Cargo(
                            root.getId(),
                            build(root),
                            ammo(root),
                            capacity(root),
                            where,
                            TASKS.containsKey(root.getId())));
        }
    }

    public static void init() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.addListener(LogisticsService::onTick);
    }

    /**
     * Начать перенос (пункт меню техники). Тот же пункт ещё раз — отмена; другой пункт — заменяет текущий.
     * {@code buildPercent} — только для {@link Job#SPLIT}.
     */
    public static synchronized void start(ServerPlayer p, Entity v, Job job, int buildPercent) {
        if (!isTruck(v) || com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(v)) return;
        Task cur = TASKS.get(v.getId());
        if (cur != null && cur.job == job) {
            TASKS.remove(v.getId());
            PlayerFeedback.info(p, "pwpwarfare.msg.logistics.cancelled", cur.moved, build(v), ammo(v));
            return;
        }
        String team = WarfareData.of(v).getString(WarfareKeys.VEHICLE_TEAM);
        boolean main = MainZoneFireGuard.inAnyMainZone(v);
        if (job == Job.SPLIT && !main) {
            PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.split_main_only");
            return;
        }
        if (job != Job.SPLIT) {
            // выгрузка — и у недостроенного ФОБа (как в Squad), забрать — только с достроенного
            boolean anyFob = nearbyFob(p.serverLevel(), v, team, true) != null;
            if (!anyFob) {
                PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.no_fob");
                return;
            }
            if (!unloads(job) && nearbyFob(p.serverLevel(), v, team) == null) {
                PlayerFeedback.deny(p, "pwpwarfare.msg.logistics.fob_not_built");
                return;
            }
        }
        Task t = new Task(job, p, v);
        if (job == Job.LOAD_BUILD || job == Job.LOAD_AMMO) t.remaining = TruckSupply.STEP;
        if (job == Job.SPLIT) {
            int cap = capacity(v);
            t.targetBuild = TruckSupply.splitBuild(cap, buildPercent);
            t.targetAmmo = cap - t.targetBuild;
        }
        TASKS.put(v.getId(), t);
        progress(p, t, v);
    }

    private static void onTick(net.minecraftforge.event.TickEvent.ServerTickEvent e) {
        if (e.phase != net.minecraftforge.event.TickEvent.Phase.END) return;
        if (com.pwp.api.time.GameClock.serverTicks(e.getServer()) % 20 != 0) return;
        synchronized (LogisticsService.class) {
            sendCargo(e.getServer());
            if (TASKS.isEmpty()) return;
            // пауза матча: перенос груза стоит вместе со всеми (задачи не теряются)
            var overworld = e.getServer().overworld();
            if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isPaused(overworld)) return;
            var it = TASKS.entrySet().iterator();
            while (it.hasNext()) {
                var en = it.next();
                Task t = en.getValue();
                Entity v = t.level.getEntity(en.getKey());
                ServerPlayer p = e.getServer().getPlayerList().getPlayer(t.player);
                String stop =
                        v == null || !v.isAlive() || com.pigeostudios.pwp.warfare.events.VehicleLossEvents.isWreck(v)
                                ? "pwpwarfare.msg.logistics.cancelled"
                                : step(t, v);
                if (stop == null) {
                    if (p != null) progress(p, t, v);
                    continue;
                }
                it.remove();
                if (p != null) {
                    if (v != null) PlayerFeedback.info(p, stop, t.moved, build(v), ammo(v));
                    else PlayerFeedback.info(p, stop, t.moved, 0, 0);
                }
            }
        }
    }

    /** Один шаг задачи; null — продолжаем, иначе ключ итогового сообщения (args: перенесено, стройка, патроны). */
    private static String step(Task t, Entity v) {
        if (v.position().distanceToSqr(t.start) > 9) return "pwpwarfare.msg.logistics.moved";
        WarfareData d = WarfareData.of(v);
        int rate = TruckSupply.RATE_PER_SECOND;
        if (t.job == Job.SPLIT) {
            if (!MainZoneFireGuard.inAnyMainZone(v)) return "pwpwarfare.msg.logistics.moved";
            int b = build(v), a = ammo(v);
            // сначала уменьшаем то, чего больше цели (освобождаем бак), затем добираем недостающее
            int nb = b > t.targetBuild ? TruckSupply.stepTowards(b, t.targetBuild, rate) : b;
            int na = a > t.targetAmmo ? TruckSupply.stepTowards(a, t.targetAmmo, rate) : a;
            int room = capacity(v) - nb - na;
            if (nb < t.targetBuild) nb = Math.min(TruckSupply.stepTowards(nb, t.targetBuild, rate), nb + room);
            room = capacity(v) - nb - na;
            if (na < t.targetAmmo) na = Math.min(TruckSupply.stepTowards(na, t.targetAmmo, rate), na + room);
            t.moved += Math.abs(nb - b) + Math.abs(na - a);
            d.putInt(WarfareKeys.VEHICLE_BUILD, nb);
            d.putInt(WarfareKeys.VEHICLE_MATS, na);
            d.putInt(
                    WarfareKeys.VEHICLE_FOB_LOADED,
                    SupplyCredit.afterMainSplit(d.getInt(WarfareKeys.VEHICLE_FOB_LOADED), nb + na));
            return nb == t.targetBuild && na == t.targetAmmo ? "pwpwarfare.msg.logistics.done" : null;
        }
        String team = d.getString(WarfareKeys.VEHICLE_TEAM);
        boolean unload = unloads(t.job);
        HubBlockEntity fob = nearbyFob(t.level, v, team, unload);
        if (fob == null) return "pwpwarfare.msg.logistics.no_fob";
        if (unload) {
            boolean buildPool = t.job == Job.UNLOAD_BUILD;
            if (t.job == Job.UNLOAD_ALL) {
                // пул стройки ФОБа полон — дальше патроны (раньше выгрузка кончалась с патронами в машине)
                Boolean b = TruckSupply.unloadAllBuild(build(v), ammo(v), fob.getMaterials(), fob.getAmmo());
                if (b == null) return "pwpwarfare.msg.logistics.done";
                buildPool = b;
            }
            var key = buildPool ? WarfareKeys.VEHICLE_BUILD : WarfareKeys.VEHICLE_MATS;
            int n = Math.min(rate, TruckSupply.unload(d.getInt(key), buildPool ? fob.getMaterials() : fob.getAmmo()));
            if (n <= 0) return "pwpwarfare.msg.logistics.done";
            d.putInt(key, d.getInt(key) - n);
            if (buildPool) fob.addMaterials(n);
            else fob.addAmmo(n);
            t.moved += n;
            // подвоз в зачёт — только привезённое с мейна (взятое с ФОБа помечено и не считается)
            SupplyCredit.Unload u = SupplyCredit.unload(n, d.getInt(WarfareKeys.VEHICLE_FOB_LOADED));
            d.putInt(WarfareKeys.VEHICLE_FOB_LOADED, u.fobLoadedLeft());
            ServerPlayer p = t.level.getServer().getPlayerList().getPlayer(t.player);
            if (p != null && u.credited() > 0)
                com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get().recordSuppliesDelivered(p, u.credited());
            return null;
        }
        boolean buildPool = t.job == Job.LOAD_BUILD;
        var key = buildPool ? WarfareKeys.VEHICLE_BUILD : WarfareKeys.VEHICLE_MATS;
        int available = buildPool ? fob.getMaterials() : fob.getAmmo();
        int n = Math.min(Math.min(rate, t.remaining), TruckSupply.load(build(v), ammo(v), capacity(v), available));
        if (n <= 0) return "pwpwarfare.msg.logistics.done";
        d.putInt(key, d.getInt(key) + n);
        if (buildPool) fob.consumeMaterials(n);
        else fob.consumeAmmo(n);
        d.putInt(
                WarfareKeys.VEHICLE_FOB_LOADED,
                SupplyCredit.loadFromFob(d.getInt(WarfareKeys.VEHICLE_FOB_LOADED), n, build(v) + ammo(v)));
        t.remaining -= n;
        t.moved += n;
        return t.remaining <= 0 ? "pwpwarfare.msg.logistics.done" : null;
    }

    /** Строка над хотбаром: что идёт и сколько сейчас в машине. */
    private static void progress(ServerPlayer p, Task t, Entity v) {
        p.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(
                                "pwpwarfare.msg.logistics.progress",
                                net.minecraft.network.chat.Component.translatable("pwpwarfare.msg.logistics.job."
                                        + t.job.name().toLowerCase(java.util.Locale.ROOT)),
                                build(v),
                                ammo(v),
                                capacity(v))
                        .withStyle(net.minecraft.ChatFormatting.YELLOW),
                true);
    }
}
