package ru.lavafrai.uncomplicatedfpv.entity;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;

/**
 * Ретрансляторы связи дронов в мирах сервера (PWP) — как {@link RebRegistry}: встают сами при входе в мир, без
 * перебора всех сущностей на каждый дрон. Только сервер (клиенту расчёт связи не нужен).
 */
@Mod.EventBusSubscriber(modid = "uncomplicatedfpv")
public final class RelayRegistry {
    private static final Map<Level, Set<DroneRelayEntity>> BY_LEVEL = new WeakHashMap<>();
    private static final DroneRelayEntity[] EMPTY = new DroneRelayEntity[0];

    private RelayRegistry() {}

    static synchronized void add(@NotNull DroneRelayEntity relay) {
        BY_LEVEL.computeIfAbsent(relay.level(), l -> Collections.newSetFromMap(new IdentityHashMap<>()))
                .add(relay);
    }

    static synchronized void remove(@NotNull DroneRelayEntity relay) {
        Set<DroneRelayEntity> set = BY_LEVEL.get(relay.level());
        if (set != null) set.remove(relay);
    }

    /** Снимок ретрансляторов мира. */
    @NotNull
    public static synchronized DroneRelayEntity[] in(@NotNull Level level) {
        Set<DroneRelayEntity> set = BY_LEVEL.get(level);
        return set == null || set.isEmpty() ? EMPTY : set.toArray(EMPTY);
    }

    @SubscribeEvent
    public static void onLevelUnload(@NotNull LevelEvent.Unload event) {
        synchronized (RelayRegistry.class) {
            BY_LEVEL.remove(event.getLevel());
        }
    }
}
