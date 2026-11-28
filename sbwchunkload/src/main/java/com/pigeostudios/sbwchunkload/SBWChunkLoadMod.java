package com.pigeostudios.sbwchunkload;

import com.pigeostudios.sbwchunkload.config.ChunkLoadingConfig;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Server-side chunk ticketing for Superb Warfare projectiles.
 *
 * <p>TaCZ and PointBlank are optional, runtime-detected integrations: they are
 * not declared as dependencies in {@code mods.toml} and are never bundled.</p>
 */
@Mod("sbwchunkload")
public class SBWChunkLoadMod {

    private static final Logger LOGGER = LogManager.getLogger("sbwchunkload");

    public SBWChunkLoadMod() {
        ModLoadingContext.get()
                .registerConfig(ModConfig.Type.SERVER, ChunkLoadingConfig.SPEC, "sbwchunkload-server.toml");
        LOGGER.info("[sbwchunkload] 2.4.1 loaded (server-side; TaCZ/PointBlank optional).");
    }
}
