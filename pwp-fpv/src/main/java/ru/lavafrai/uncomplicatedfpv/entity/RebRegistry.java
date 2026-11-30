package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;

/**
 * Глушилки (РЭБ), которые сейчас в мире. PWP: раньше помехи искали перебором всех сущностей мира — каждый тик на
 * каждый управляемый дрон; теперь глушилка сама встаёт в реестр при входе в мир и уходит при выходе.
 * Сервер и клиент — разные миры, у каждого свой набор.
 */
public final class RebRegistry {
    private static final Map<Level, Set<BaseRebEntity<?>>> BY_LEVEL = new WeakHashMap<>();

    private RebRegistry() {}

    static synchronized void add(@NotNull BaseRebEntity<?> reb) {
        BY_LEVEL.computeIfAbsent(reb.level(), l -> Collections.newSetFromMap(new java.util.IdentityHashMap<>()))
                .add(reb);
    }

    static synchronized void remove(@NotNull BaseRebEntity<?> reb) {
        Set<BaseRebEntity<?>> set = BY_LEVEL.get(reb.level());
        if (set != null) set.remove(reb);
    }

    /** Снимок глушилок мира (копия: обход не ломается, если глушилка уйдёт по ходу). */
    @NotNull
    public static synchronized BaseRebEntity<?>[] in(@NotNull Level level) {
        Set<BaseRebEntity<?>> set = BY_LEVEL.get(level);
        return set == null || set.isEmpty() ? EMPTY : set.toArray(EMPTY);
    }

    private static final BaseRebEntity<?>[] EMPTY = new BaseRebEntity<?>[0];
}
