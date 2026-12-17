package ru.lavafrai.uncomplicatedfpv.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;
import ru.lavafrai.uncomplicatedfpv.entity.RebRegistry;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;

/**
 * Клиентский список дронов и Шахедов клиентского мира: ведётся событиями входа/выхода сущности, чтобы обработчики
 * звука и эффектов не обходили {@code level.entitiesForRendering()} каждый тик. Устаревшие записи (удалённые,
 * из прежнего мира) отбрасываются при выдаче списка.
 */
@OnlyIn(Dist.CLIENT)
public final class ClientDroneIndex {
    private static final Set<AddonDroneEntity> DRONES = new LinkedHashSet<>();
    private static final Set<Shahed136Entity> SHAHEDS = new LinkedHashSet<>();
    private static final List<AddonDroneEntity> DRONE_SNAPSHOT = new ArrayList<>();
    private static final List<Shahed136Entity> SHAHED_SNAPSHOT = new ArrayList<>();

    private ClientDroneIndex() {}

    public static void onJoin(@NotNull EntityJoinLevelEvent event) {
        if (event.isCanceled() || !event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        if (entity instanceof AddonDroneEntity drone) DRONES.add(drone);
        else if (entity instanceof Shahed136Entity shahed) SHAHEDS.add(shahed);
    }

    public static void onLeave(@NotNull EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) return;
        Entity entity = event.getEntity();
        if (entity instanceof AddonDroneEntity drone) DRONES.remove(drone);
        else if (entity instanceof Shahed136Entity shahed) SHAHEDS.remove(shahed);
    }

    /**
     * Выход из игры: списки держат сущности (а через них — весь прежний клиентский мир), пока их не отбросит
     * следующий снимок; чистим сразу. Заодно — клиентские миры реестра глушилок.
     */
    public static void onLoggingOut(@NotNull ClientPlayerNetworkEvent.LoggingOut event) {
        DRONES.clear();
        SHAHEDS.clear();
        DRONE_SNAPSHOT.clear();
        SHAHED_SNAPSHOT.clear();
        RebRegistry.forgetClientLevels();
    }

    /** Живые дроны текущего мира. Список общий и переиспользуется: не хранить и не менять. */
    public static List<AddonDroneEntity> drones() {
        return snapshot(DRONES, DRONE_SNAPSHOT);
    }

    /** Живые Шахеды текущего мира. Список общий и переиспользуется: не хранить и не менять. */
    public static List<Shahed136Entity> shaheds() {
        return snapshot(SHAHEDS, SHAHED_SNAPSHOT);
    }

    private static <T extends Entity> List<T> snapshot(Set<T> source, List<T> out) {
        out.clear();
        Object level = Minecraft.getInstance().level;
        for (Iterator<T> it = source.iterator(); it.hasNext(); ) {
            T entity = it.next();
            if (entity.isRemoved() || entity.level() != level) {
                it.remove();
                continue;
            }
            out.add(entity);
        }
        return out;
    }
}
