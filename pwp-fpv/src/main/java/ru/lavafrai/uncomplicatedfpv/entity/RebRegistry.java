package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Глушилки (РЭБ), которые сейчас в мире. PWP: раньше помехи искали перебором всех сущностей мира — каждый тик на
 * каждый управляемый дрон; теперь глушилка сама встаёт в реестр при входе в мир и уходит при выходе.
 * Сервер и клиент — разные миры, у каждого свой набор.
 *
 * <p>Слабый ключ мир сам не отпустит: глушилки в значении держат его через {@code level()}. Поэтому запись мира
 * снимается явно — при выгрузке мира ({@link LevelEvent.Unload}) и при выходе клиента из игры
 * ({@link #forgetClientLevels}, зовёт клиентский {@code ClientDroneIndex}).
 */
@Mod.EventBusSubscriber(modid = "uncomplicatedfpv")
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

    /** Мир выгружен (сервер или клиент): его глушилки больше не нужны, мир можно собрать. */
    @SubscribeEvent
    public static void onLevelUnload(@NotNull LevelEvent.Unload event) {
        synchronized (RebRegistry.class) {
            BY_LEVEL.remove(event.getLevel());
        }
    }

    /** Выход клиента из игры: снять все клиентские миры (миры встроенного сервера не трогаем). */
    public static synchronized void forgetClientLevels() {
        BY_LEVEL.keySet().removeIf(Level::isClientSide);
    }

    private static final BaseRebEntity<?>[] EMPTY = new BaseRebEntity<?>[0];
}
