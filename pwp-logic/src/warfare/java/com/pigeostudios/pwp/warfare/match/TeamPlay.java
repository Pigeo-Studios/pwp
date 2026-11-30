package com.pigeostudios.pwp.warfare.match;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Очки за командную игру (фича 1, docs/AAS_FEATURES.md) — защита от фарма: кто и когда получает очко. Сами очки
 * категорий — {@link ScoreRules}; здесь только «засчитать или нет». Время — тики сервера ({@code GameClock}).
 *
 * <ul>
 *   <li>FOB_BUILT — раз на место и игрока ({@link Once});
 *   <li>RALLY_PLACED — не чаще раза в 2 мин ({@link Cooldown});
 *   <li>SPAWN_ON — союзник (не сам владелец) появился на твоём ФОБе/ралли, раз в 30 с с одного игрока;
 *   <li>FOB_KILL / RALLY_KILL — последний вражеский атакующий за минуту до гибели ({@link Attackers}); свой разбор
 *       не считается;
 *   <li>DEFEND — 30 с на своей точке, где есть враг, без простоя ({@link DefendClock});
 *   <li>TRANSPORT — пассажир вышел не ближе 150 блоков от посадки, раз в 5 мин на пассажира ({@link Rides});
 *   <li>VEHICLE_ASSIST — урон по вражеской машине за 30 с до уничтожения, кроме добившего ({@link VehicleHits}).
 * </ul>
 */
public final class TeamPlay {
    private TeamPlay() {}

    public static final long SECOND = 20L;
    public static final long RALLY_COOLDOWN = 120 * SECOND;
    public static final long SPAWN_COOLDOWN = 30 * SECOND;
    public static final long ATTACK_MEMORY = 60 * SECOND;
    public static final int DEFEND_SECONDS = 30;
    /** Без движения и поворота дольше — защита не идёт (AFK на точке). */
    public static final int DEFEND_IDLE_SECONDS = 45;

    public static final double TRANSPORT_MIN_BLOCKS = 150;
    public static final long TRANSPORT_COOLDOWN = 5 * 60 * SECOND;
    public static final long ASSIST_WINDOW = 30 * SECOND;

    /** Засчитать ключ один раз за матч (ФОБ: «место|игрок»). */
    public static final class Once {
        private final Set<String> seen = new HashSet<>();

        public boolean first(String key) {
            return key != null && seen.add(key);
        }
    }

    /** Не чаще раза в {@code cooldown} тиков на ключ. Метка — абсолютное «до», перезаписывается. */
    public static final class Cooldown {
        private final long cooldown;
        private final Map<String, Long> until = new HashMap<>();

        public Cooldown(long cooldown) {
            this.cooldown = cooldown;
        }

        public boolean take(String key, long now) {
            if (key == null) return false;
            Long u = until.get(key);
            if (u != null && now < u) return false;
            until.put(key, now + cooldown);
            return true;
        }
    }

    /** Ключ места ФОБа: блок радио (для «раз на место»). */
    public static String placeKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    /** SPAWN_ON: владелец точки получает очко, если появился не он сам; раз в 30 с с одного игрока. */
    public static final class Spawns {
        private final Cooldown cd = new Cooldown(SPAWN_COOLDOWN);

        public boolean credit(String owner, String spawner, long now) {
            if (owner == null || owner.isEmpty() || spawner == null || owner.equals(spawner)) return false;
            return cd.take(owner + ">" + spawner, now);
        }
    }

    /** Кто последним бил постройку (ФОБ, ралли) — с командой и временем. */
    public static final class Attackers {
        private record Hit(String player, String team, long at) {}

        private final Map<String, Hit> last = new HashMap<>();

        public void hit(String structure, String player, String team, long now) {
            if (structure == null || player == null || player.isEmpty()) return;
            last.put(structure, new Hit(player, team == null ? "" : team, now));
        }

        /**
         * Кому засчитать гибель постройки команды {@code ownerTeam}: последний атакующий из другой команды не старше
         * минуты; иначе null. Запись снимается.
         */
        public String killer(String structure, String ownerTeam, long now) {
            Hit h = last.remove(structure);
            if (h == null || now - h.at > ATTACK_MEMORY) return null;
            if (h.team.isEmpty() || h.team.equalsIgnoreCase(ownerTeam)) return null;
            return h.player;
        }

        public void forget(String structure) {
            last.remove(structure);
        }
    }

    /** DEFEND: секунды на своей точке под угрозой без простоя; каждые 30 — одно очко. */
    public static final class DefendClock {
        private static final class State {
            double x, z;
            float yaw, pitch;
            long lastActiveSec = Long.MIN_VALUE / 2;
            int seconds;
        }

        private final Map<String, State> states = new HashMap<>();

        /**
         * Раз в секунду для каждого живого бойца. {@code threatened} — он на точке своей команды, и на ней враг.
         *
         * @return true — набралось {@link #DEFEND_SECONDS} секунд защиты: засчитать DEFEND
         */
        public boolean tick(
                String player, long nowSec, boolean threatened, double x, double z, float yaw, float pitch) {
            State s = states.computeIfAbsent(player, k -> new State());
            boolean moved = Math.abs(x - s.x) > 0.5
                    || Math.abs(z - s.z) > 0.5
                    || Math.abs(yaw - s.yaw) > 3F
                    || Math.abs(pitch - s.pitch) > 3F;
            if (moved) {
                s.x = x;
                s.z = z;
                s.yaw = yaw;
                s.pitch = pitch;
                s.lastActiveSec = nowSec;
            }
            if (!threatened || nowSec - s.lastActiveSec > DEFEND_IDLE_SECONDS) return false;
            if (++s.seconds < DEFEND_SECONDS) return false;
            s.seconds = 0;
            return true;
        }

        public void forget(String player) {
            states.remove(player);
        }
    }

    /** TRANSPORT: точка посадки пассажира; водителю очко, если пассажир вышел далеко. */
    public static final class Rides {
        private record Boarding(double x, double z) {}

        private final Map<String, Boarding> boarded = new HashMap<>();
        private final Cooldown perPassenger = new Cooldown(TRANSPORT_COOLDOWN);

        public void board(String passenger, double x, double z) {
            if (passenger != null) boarded.put(passenger, new Boarding(x, z));
        }

        /**
         * Пассажир вышел. Засчитать водителю, если: водитель есть и это не сам пассажир, они в одной команде, путь от
         * посадки не меньше {@link #TRANSPORT_MIN_BLOCKS}, у пассажира прошло 5 мин с прошлого зачёта.
         */
        public boolean exit(String passenger, String driver, boolean sameTeam, double x, double z, long now) {
            Boarding b = passenger == null ? null : boarded.remove(passenger);
            if (b == null || driver == null || driver.isEmpty() || driver.equals(passenger) || !sameTeam) return false;
            double dx = x - b.x, dz = z - b.z;
            if (dx * dx + dz * dz < TRANSPORT_MIN_BLOCKS * TRANSPORT_MIN_BLOCKS) return false;
            return perPassenger.take(passenger, now);
        }
    }

    /** VEHICLE_ASSIST: кто бил машину (с командой и временем). */
    public static final class VehicleHits {
        private record Hit(String team, long at) {}

        private final Map<String, Map<String, Hit>> byVehicle = new HashMap<>();

        public void hit(String vehicle, String player, String team, long now) {
            if (vehicle == null || player == null || player.isEmpty()) return;
            byVehicle
                    .computeIfAbsent(vehicle, k -> new HashMap<>())
                    .put(player, new Hit(team == null ? "" : team, now));
        }

        /**
         * Машина команды {@code vehicleTeam} уничтожена игроком {@code destroyer}: помощники — били её из другой
         * команды за 30 с до гибели, кроме добившего. Запись машины снимается (одна машина — один зачёт).
         */
        public Set<String> assistants(String vehicle, String vehicleTeam, String destroyer, long now) {
            Map<String, Hit> hits = byVehicle.remove(vehicle);
            Set<String> out = new LinkedHashSet<>();
            if (hits == null) return out;
            for (Map.Entry<String, Hit> e : hits.entrySet()) {
                Hit h = e.getValue();
                if (e.getKey().equals(destroyer)) continue;
                if (now - h.at > ASSIST_WINDOW) continue;
                if (h.team.isEmpty() || h.team.equalsIgnoreCase(vehicleTeam)) continue;
                out.add(e.getKey());
            }
            return out;
        }

        public void forget(String vehicle) {
            byVehicle.remove(vehicle);
        }
    }
}
