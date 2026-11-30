package ru.lavafrai.uncomplicatedfpv;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeConfigSpec.Builder;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;
import net.minecraftforge.fml.config.ModConfig.Type;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;

@EventBusSubscriber(modid = "uncomplicatedfpv", bus = Bus.MOD)
public final class Config {
    @NotNull
    public static final Config INSTANCE = new Config();

    @NotNull
    private static final Builder serverBuilder = new Builder();

    @NotNull
    public static final ForgeConfigSpec SERVER_SPEC;

    private Config() {}

    public static final void register() {
        ModLoadingContext var10000 = ModLoadingContext.get();
        Type var10001 = Type.SERVER;
        ForgeConfigSpec var10002 = SERVER_SPEC;
        var10000.registerConfig(var10001, var10002);
    }

    static {
        Builder var0 = serverBuilder;
        ServerConfig.init(var0);
        ForgeConfigSpec var10000 = var0.build();
        SERVER_SPEC = var10000;
    }
}
