package ru.lavafrai.uncomplicatedfpv.api;

import java.util.Objects;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

/**
 * Правила игры поверх мода (PWP): можно ли взять дрон под управление, держится ли связь, дальность на этой карте.
 * Мод не знает про матч — сервер игры ставит свою политику через {@link #set}. Без неё мод ведёт себя как оригинал.
 * Все методы зовутся только на серверном потоке.
 */
public interface DroneLinkPolicy {

    /**
     * Причина отказа взять дрон под управление (покажется игроку в экшенбар) или {@code null} — можно.
     * Например, дрон ещё устанавливается или оператор в своей мейн-зоне.
     */
    @Nullable
    default Component denyControl(@NotNull ServerPlayer operator, @NotNull AddonDroneEntity drone) {
        return null;
    }

    /**
     * Связь держится? Проверяется раз в пересчёт сигнала. {@code false} — обрыв связи (как за пределом дальности).
     * Например, оператор во время полёта зашёл в мейн.
     */
    default boolean keepsLink(@NotNull ServerPlayer operator, @NotNull AddonDroneEntity drone) {
        return true;
    }

    /** Множитель дальности связи из конфига для этого дрона (карта, режим). 1 — как в конфиге. */
    default double rangeMultiplier(@NotNull AddonDroneEntity drone) {
        return 1.0;
    }

    DroneLinkPolicy DEFAULT = new DroneLinkPolicy() {};

    /** Текущая политика. */
    @NotNull
    static DroneLinkPolicy get() {
        return Holder.policy;
    }

    /** Поставить политику (сервер игры при старте). */
    static void set(@NotNull DroneLinkPolicy policy) {
        Holder.policy = Objects.requireNonNull(policy);
    }

    final class Holder {
        private static volatile DroneLinkPolicy policy = DEFAULT;

        private Holder() {}
    }
}
