package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.staging.StagingService;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.api.DroneLinkPolicy;
import ru.lavafrai.uncomplicatedfpv.entity.AddonDroneEntity;

/**
 * Правила связи дронов uncomplicated-fpv в матче PWP (через API мода {@link DroneLinkPolicy}, без миксина):
 * <ul>
 *   <li>пока дрон устанавливается ({@link WarfareKeys#DRONE_DEPLOYING}) — монитор не подключается;</li>
 *   <li>из своей мейн-зоны дроном не управляют, а зашёл в мейн во время полёта — связь рвётся: оператор не сидит
 *       на базе в безопасности (дальность связи — конфиг мода, 600/450 блоков, до точек от мейна не достаёт).</li>
 * </ul>
 */
public final class DroneLinkRules implements DroneLinkPolicy {

    private DroneLinkRules() {}

    /** Поставить правила, если мод дронов загружен (зовёт {@code WarfareMod.commonSetup}). */
    public static void install() {
        if (ModList.get().isLoaded("uncomplicatedfpv")) Installer.install();
    }

    @Nullable
    @Override
    public Component denyControl(@NotNull ServerPlayer operator, @NotNull AddonDroneEntity drone) {
        if (WarfareData.of(drone).getBoolean(WarfareKeys.DRONE_DEPLOYING)) {
            return Component.translatable("pwpwarfare.drone.link.deploying");
        }
        if (inOwnMain(operator)) return Component.translatable("pwpwarfare.drone.link.main_zone");
        return null;
    }

    @Override
    public boolean keepsLink(@NotNull ServerPlayer operator, @NotNull AddonDroneEntity drone) {
        return !inOwnMain(operator);
    }

    private static boolean inOwnMain(ServerPlayer player) {
        return StagingService.inOwnMain(player, WarfareWorldData.get(player.serverLevel()));
    }

    /** Отдельный класс: ссылки на мод дронов грузятся, только когда он есть. */
    private static final class Installer {
        static void install() {
            DroneLinkPolicy.set(new DroneLinkRules());
        }
    }
}
