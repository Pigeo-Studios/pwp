package com.pigeostudios.pwp.warfare.vehicles;

import com.pwp.api.match.GameModes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

/**
 * Выбор дивизии и раздача её техники по слотам карты (этап 6 ROADMAP). Чистая логика: вызывающий даёт слоты
 * (в порядке {@code vehicleSpawners} карты), пул фракции (имя машины → роль) и дивизии фракции.
 */
public final class DivisionPlan {
    private DivisionPlan() {}

    /** Слот карты: роль или явная машина (обратная совместимость — явная машина дивизией не меняется). */
    public record Slot(String role, String vehicleName) {}

    /** Назначение слота: машина (null — слот пуст в этой дивизии), время респавна (0 — из пула фракции). */
    public record Pick(String vehicleName, int respawnSeconds) {
        public static final Pick EMPTY = new Pick(null, 0);
    }

    /**
     * Дивизия для команды: {@code requestedId} (выбор лобби/админа), если есть у фракции; иначе случайная из
     * подходящих режиму и размеру карты; нет подходящих — случайная любая; дивизий нет — null (прежний пул).
     * Малый режим ({@link GameModes#isSmall}: «Плацдарм», «Стычка») — как малая карта ({@link #sizeFor}).
     */
    public static Division choose(
            List<Division> divisions, String requestedId, String mode, Division.MapSize size, Random rng) {
        return choose(divisions, requestedId, mode, size, false, rng);
    }

    /** Как {@link #choose}; {@code richSmall} — малый бой с дивизиями средней карты ({@link #sizeFor}). */
    public static Division choose(
            List<Division> divisions,
            String requestedId,
            String mode,
            Division.MapSize size,
            boolean richSmall,
            Random rng) {
        if (divisions == null || divisions.isEmpty()) return null;
        size = sizeFor(mode, size, richSmall);
        if (requestedId != null && !requestedId.isBlank()) {
            for (Division d : divisions) if (d.id().equalsIgnoreCase(requestedId.trim())) return d;
        }
        List<Division> from = candidates(divisions, mode, size, richSmall);
        return from.get(rng.nextInt(from.size()));
    }

    /** Из чего выбирать: подходящие режиму и размеру карты, а если таких нет — все. */
    public static List<Division> candidates(List<Division> divisions, String mode, Division.MapSize size) {
        return candidates(divisions, mode, size, false);
    }

    /** Как {@link #candidates(List, String, Division.MapSize)}; {@code richSmall} — см. {@link #sizeFor}. */
    public static List<Division> candidates(
            List<Division> divisions, String mode, Division.MapSize size, boolean richSmall) {
        if (divisions == null || divisions.isEmpty()) return List.of();
        Division.MapSize s = sizeFor(mode, size, richSmall);
        List<Division> fitting = new ArrayList<>();
        for (Division d : divisions) if (d.fits(mode, s)) fitting.add(d);
        return fitting.isEmpty() ? divisions : fitting;
    }

    /**
     * Размер карты для выбора дивизии: в малом режиме — {@link Division.MapSize#SMALL} (лёгкая дивизия: снабжение,
     * транспорт, MRAP), даже если участок лежит на большой карте (takmachka — 2,5 км, по границе вышла бы танковая);
     * иначе — как есть.
     */
    public static Division.MapSize sizeFor(String mode, Division.MapSize size) {
        return sizeFor(mode, size, false);
    }

    /**
     * {@code richSmall} ({@code community.lowOnlineBattle}: мало онлайна, малый бой вместо разминки) — малому режиму
     * дивизии средней карты ({@link Division.MapSize#MEDIUM}: лёгкая, общевойсковая, механизированная…), чтобы
     * техники было побольше; танковые (только {@code LARGE}) всё равно не выпадают. Разминку не трогает.
     */
    public static Division.MapSize sizeFor(String mode, Division.MapSize size, boolean richSmall) {
        if (!GameModes.isSmall(mode)) return size;
        return richSmall && !GameModes.isWarmup(mode) ? Division.MapSize.MEDIUM : Division.MapSize.SMALL;
    }

    /** Порядок категорий в {@link #everything}: от логистики к авиации, как площадки стоят в мейне. */
    private static final List<String> EVERYTHING_ORDER = List.of(
            "SUPPLY",
            "TRANSPORT",
            "MOTORCYCLE",
            "MRAP",
            "APC",
            "IFV",
            "TANK",
            "AA",
            "HELI_TRANSPORT",
            "HELI_ATTACK",
            "CAS_FIGHTER");

    /**
     * «Стрельбище» (docs/VEHICLE_GUIDE.md): синтетическая дивизия из всего пула фракции — по одной машине, респаун
     * {@code respawnSeconds}. Универсальные площадки ({@code GROUND}/{@code AIR}) получают каждую машину пула, а не
     * набор одной дивизии. Порядок — по {@link #EVERYTHING_ORDER}, внутри категории — по имени.
     */
    public static Division everything(String faction, Map<String, String> poolRoleByVehicle, int respawnSeconds) {
        List<Map.Entry<String, String>> list = new ArrayList<>(new TreeMap<>(poolRoleByVehicle).entrySet());
        list.sort(java.util.Comparator.comparingInt(e -> {
            int i = EVERYTHING_ORDER.indexOf(Division.norm(e.getValue()));
            return i < 0 ? EVERYTHING_ORDER.size() : i;
        }));
        List<Division.Entry> entries = new ArrayList<>();
        for (Map.Entry<String, String> e : list) {
            if (Division.norm(e.getValue()).isEmpty()) continue;
            entries.add(new Division.Entry(e.getValue(), e.getKey(), 1, respawnSeconds));
        }
        return new Division(
                faction == null ? "" : faction,
                "training_all",
                "Вся техника",
                java.util.Set.of(),
                java.util.Set.of(),
                entries);
    }

    /**
     * Раздать машины по слотам. {@code division == null} — прежнее поведение: слоту роли — первая по алфавиту
     * машина пула с этой ролью. С дивизией: записи роли разворачиваются по {@code count} в очередь, слоты роли
     * получают их по порядку; не хватило машин — слот пуст. Машины, которых нет в пуле, пропускаются
     * (их видно в {@link #problems}). Результат — по индексу слота.
     */
    public static List<Pick> assign(List<Slot> slots, Map<String, String> poolRoleByVehicle, Division division) {
        List<Pick> out = new ArrayList<>(slots.size());
        Map<String, Deque<Pick>> queues = division == null ? null : queues(division, poolRoleByVehicle);
        List<Integer> generic = new ArrayList<>();
        for (Slot s : slots) {
            if ((s.vehicleName() == null || s.vehicleName().isBlank()) && VehicleCategory.isGeneric(s.role())) {
                generic.add(out.size());
                out.add(Pick.EMPTY); // заполняется вторым проходом — остатком дивизии
                continue;
            }
            if (s.vehicleName() != null && !s.vehicleName().isBlank()) {
                out.add(poolRoleByVehicle.containsKey(s.vehicleName()) ? new Pick(s.vehicleName(), 0) : Pick.EMPTY);
                continue;
            }
            String role = Division.norm(s.role());
            if (role.isEmpty()) {
                out.add(Pick.EMPTY);
                continue;
            }
            if (queues == null) {
                out.add(legacyPick(role, poolRoleByVehicle.entrySet()));
            } else {
                Deque<Pick> q = queues.get(role);
                out.add(q == null || q.isEmpty() ? Pick.EMPTY : q.pollFirst());
            }
        }
        fillGeneric(out, slots, generic, queues, division, poolRoleByVehicle);
        return out;
    }

    /**
     * Универсальные площадки ({@link VehicleCategory#GROUND}/{@link VehicleCategory#AIR}): машины дивизии, которым не
     * хватило слотов своей роли, — по кругу ролей в порядке дивизии (снабжение, транспорт, MRAP, БТР… снова снабжение),
     * чтобы на карте с N площадками вышел разнообразный набор, а не N грузовиков. Без дивизии — по одной машине пула
     * на роль (первая по алфавиту), тоже по кругу.
     */
    private static void fillGeneric(
            List<Pick> out,
            List<Slot> slots,
            List<Integer> generic,
            Map<String, Deque<Pick>> queues,
            Division division,
            Map<String, String> pool) {
        if (generic.isEmpty()) return;
        List<String> roles = new ArrayList<>();
        Map<String, Deque<Pick>> left = new HashMap<>();
        if (queues != null) {
            for (Division.Entry e : division.vehicles()) if (!roles.contains(e.role())) roles.add(e.role());
            left = queues;
        } else {
            for (Map.Entry<String, String> e : new TreeMap<>(pool).entrySet()) {
                String r = Division.norm(e.getValue());
                if (r.isEmpty() || left.containsKey(r)) continue;
                roles.add(r);
                left.computeIfAbsent(r, k -> new ArrayDeque<>()).add(new Pick(e.getKey(), 0));
            }
        }
        for (String kind : new String[] {VehicleCategory.GROUND, VehicleCategory.AIR}) {
            List<Deque<Pick>> ring = new ArrayList<>();
            for (String r : roles) {
                Deque<Pick> q = left.get(r);
                if (q != null && VehicleCategory.fitsGeneric(kind, r)) ring.add(q);
            }
            int at = 0;
            for (int pad : generic) {
                if (!Division.norm(slots.get(pad).role()).equals(kind)) continue;
                Pick next = null;
                for (int tried = 0; tried < ring.size() && next == null; tried++, at++) {
                    Deque<Pick> q = ring.get(at % ring.size());
                    if (!q.isEmpty()) next = q.pollFirst();
                }
                if (next == null) break;
                out.set(pad, next);
            }
        }
    }

    private static Map<String, Deque<Pick>> queues(Division d, Map<String, String> pool) {
        Map<String, Deque<Pick>> q = new HashMap<>();
        for (Division.Entry e : d.vehicles()) {
            if (!pool.containsKey(e.vehicleName())) continue;
            Deque<Pick> dq = q.computeIfAbsent(e.role(), k -> new ArrayDeque<>());
            for (int i = 0; i < e.count(); i++) dq.addLast(new Pick(e.vehicleName(), e.respawnSeconds()));
        }
        return q;
    }

    private static Pick legacyPick(String role, Collection<Map.Entry<String, String>> pool) {
        String best = null;
        for (Map.Entry<String, String> e : pool) {
            if (role.equalsIgnoreCase(e.getValue())
                    && (best == null || e.getKey().compareTo(best) < 0)) {
                best = e.getKey();
            }
        }
        return best == null ? Pick.EMPTY : new Pick(best, 0);
    }

    /**
     * Замечания для админа: машина дивизии отсутствует в пуле фракции, роль записи не совпадает с ролью машины
     * в пуле, машин роли больше, чем слотов роли на карте (лишние не появятся).
     */
    public static List<String> problems(List<Slot> slots, Map<String, String> poolRoleByVehicle, Division d) {
        List<String> out = new ArrayList<>();
        if (d == null) return out;
        Map<String, Integer> slotsByRole = new HashMap<>();
        for (Slot s : slots) {
            if (s.vehicleName() == null || s.vehicleName().isBlank()) {
                slotsByRole.merge(Division.norm(s.role()), 1, Integer::sum);
            }
        }
        Map<String, Integer> wanted = new HashMap<>();
        for (Division.Entry e : d.vehicles()) {
            String poolRole = poolRoleByVehicle.get(e.vehicleName());
            if (poolRole == null) {
                out.add("missing:" + e.vehicleName());
                continue;
            }
            if (!Division.norm(poolRole).equals(e.role())) out.add("role:" + e.vehicleName() + ":" + poolRole);
            wanted.merge(e.role(), e.count(), Integer::sum);
        }
        // Остаток ролей идёт на универсальные площадки: замечание — когда не хватает и их
        int groundExtra = 0, airExtra = 0;
        int ground = slotsByRole.getOrDefault(VehicleCategory.GROUND, 0);
        int air = slotsByRole.getOrDefault(VehicleCategory.AIR, 0);
        for (Map.Entry<String, Integer> w : wanted.entrySet()) {
            int have = slotsByRole.getOrDefault(w.getKey(), 0);
            int extra = Math.max(0, w.getValue() - have);
            if (extra == 0) continue;
            boolean isAir = VehicleCategory.isAir(w.getKey());
            if ((isAir ? air : ground) == 0) out.add("slots:" + w.getKey() + ":" + w.getValue() + ">" + have);
            else if (isAir) airExtra += extra;
            else groundExtra += extra;
        }
        if (ground > 0 && groundExtra > ground) {
            out.add("slots:" + VehicleCategory.GROUND + ":" + groundExtra + ">" + ground);
        }
        if (air > 0 && airExtra > air) out.add("slots:" + VehicleCategory.AIR + ":" + airExtra + ">" + air);
        return out;
    }
}
