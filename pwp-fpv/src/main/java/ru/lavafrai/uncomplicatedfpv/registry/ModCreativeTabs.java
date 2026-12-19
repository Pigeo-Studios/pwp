package ru.lavafrai.uncomplicatedfpv.registry;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTab.ItemDisplayParameters;
import net.minecraft.world.item.CreativeModeTab.Output;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.NotNull;

public final class ModCreativeTabs {
    @NotNull
    public static final ModCreativeTabs INSTANCE = new ModCreativeTabs();

    @NotNull
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS;

    @NotNull
    public static final RegistryObject<CreativeModeTab> UNCOMPLICATED_FPV_DRONES;

    private ModCreativeTabs() {}

    public static final void register(@NotNull IEventBus eventBus) {
        CREATIVE_TABS.register(eventBus);
    }

    private static final ItemStack UNCOMPLICATED_FPV_DRONES$lambda$0$0() {
        return new ItemStack(ModItems.MAVIC_DRONE_WITH_DROP.get());
    }

    private static final void UNCOMPLICATED_FPV_DRONES$lambda$0$1(ItemDisplayParameters var0, Output output) {
        Object var10001 = ModItems.MAVIC_DRONE_WITH_DROP.get();
        output.accept((ItemLike) var10001);
        var10001 = ModItems.MAVIC_DRONE_NO_DROP.get();
        output.accept((ItemLike) var10001);
        var10001 = ModItems.FPV_DRONE.get();
        output.accept((ItemLike) var10001);
        var10001 = ModItems.SHAHED136.get();
        output.accept((ItemLike) var10001);
        var10001 = ModItems.RADIO.get();
        output.accept((ItemLike) var10001);
        var10001 = ModItems.REB.get();
        output.accept((ItemLike) var10001);
        var10001 = ModItems.REB_MINI.get();
        output.accept((ItemLike) var10001);
        output.accept(ModItems.DRONE_RELAY.get());
    }

    private static final CreativeModeTab UNCOMPLICATED_FPV_DRONES$lambda$0() {
        return CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.uncomplicatedfpv"))
                .icon(ModCreativeTabs::UNCOMPLICATED_FPV_DRONES$lambda$0$0)
                .displayItems(ModCreativeTabs::UNCOMPLICATED_FPV_DRONES$lambda$0$1)
                .build();
    }

    static {
        DeferredRegister var10000 = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "uncomplicatedfpv");
        CREATIVE_TABS = var10000;
        RegistryObject var0 =
                CREATIVE_TABS.register("uncomplicatedfpv", ModCreativeTabs::UNCOMPLICATED_FPV_DRONES$lambda$0);
        UNCOMPLICATED_FPV_DRONES = var0;
    }
}
