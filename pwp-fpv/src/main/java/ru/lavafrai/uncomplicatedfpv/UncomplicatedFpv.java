package ru.lavafrai.uncomplicatedfpv;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import ru.lavafrai.uncomplicatedfpv.client.ClientBootstrap;
import ru.lavafrai.uncomplicatedfpv.network.ModNetworking;
import ru.lavafrai.uncomplicatedfpv.registry.ModCreativeTabs;
import ru.lavafrai.uncomplicatedfpv.registry.ModEntityTypes;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;
import ru.lavafrai.uncomplicatedfpv.registry.ModSounds;
import software.bernie.geckolib.GeckoLib;

/** Uncomplicated FPV (автор lava_frai) — форк PWP на Java. Дроны FPV и Mavic, РЭБ, Шахед поверх SBW. */
@Mod(UncomplicatedFpv.MODID)
public final class UncomplicatedFpv {
    @NotNull
    public static final String MODID = "uncomplicatedfpv";

    @NotNull
    public static final Companion Companion = new Companion();

    private static final Logger LOGGER = LogUtils.getLogger();

    public UncomplicatedFpv() {
        GeckoLib.initialize();
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        modBus.addListener(this::commonSetup);
        ModItems.register(modBus);
        ModEntityTypes.register(modBus);
        ModCreativeTabs.register(modBus);
        ModSounds.register(modBus);
        Config.register();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientBootstrap.init(modBus));
    }

    private void commonSetup(@NotNull FMLCommonSetupEvent event) {
        event.enqueueWork(ModNetworking::init);
        LOGGER.info("Uncomplicated FPV (PWP fork) started.");
    }

    public static Logger getLOGGER() {
        return LOGGER;
    }

    @NotNull
    public static ResourceLocation id(@NotNull String path) {
        return new ResourceLocation(MODID, path);
    }

    /** Совместимость с вызовами из декомпилированного кода ({@code UncomplicatedFpv.Companion.id(...)}). */
    public static final class Companion {
        private Companion() {}

        public Logger getLOGGER() {
            return LOGGER;
        }

        @NotNull
        public ResourceLocation id(@NotNull String path) {
            return new ResourceLocation(MODID, path);
        }
    }
}
