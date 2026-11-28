package com.pigeostudios.sbwchunkload.debug;

import com.pigeostudios.sbwchunkload.classifier.ProjectileClassifier;
import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Writes one clear integration report to the server log at startup.
 *
 * <p>This is deliberately non-fatal: TaCZ and PointBlank are optional and the
 * mod must start even when they are absent. The report tells admins exactly
 * which classes were found, so a missing addon is never a guessing game.</p>
 */
@Mod.EventBusSubscriber(modid = "sbwchunkload", bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class IntegrationDiagnostics {

    private static final Logger LOGGER = LogManager.getLogger("sbwchunkload");

    private IntegrationDiagnostics() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        LOGGER.info("[sbwchunkload] Optional integrations are NOT required dependencies "
                + "(TaCZ and PointBlank may be absent).");
        for (String line : ProjectileClassifier.integrationReport().split("\n")) {
            LOGGER.info("[sbwchunkload] {}", line);
        }

        if (modLoaded("tacz") && !classPresent("com.tacz.guns.entity.EntityKineticBullet")) {
            LOGGER.warn("[sbwchunkload] TaCZ is installed, but EntityKineticBullet was not found. "
                    + "Check the TaCZ version; projectile tracking for TaCZ will stay inactive.");
        }
        if (modLoaded("pointblank") && !classPresent("com.vicmatskiv.pointblank.entity.ProjectileLike")) {
            LOGGER.warn("[sbwchunkload] PointBlank is installed, but ProjectileLike was not found. "
                    + "Use extraProjectileClasses/extraProjectilePackagePrefixes for this version.");
        }
        LOGGER.info(
                "[sbwchunkload] toggles: SBW={} TaCZ={} PointBlank={} addons={}",
                ChunkLoadingConfig.TRACK_SBW.get(),
                ChunkLoadingConfig.TRACK_TACZ.get(),
                ChunkLoadingConfig.TRACK_POINTBLANK.get(),
                ChunkLoadingConfig.TRACK_EXTRA_PROJECTILES.get());
    }

    private static boolean modLoaded(String modId) {
        try {
            return ModList.get() != null && ModList.get().isLoaded(modId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean classPresent(String className) {
        try {
            Class.forName(className, false, IntegrationDiagnostics.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }
}
