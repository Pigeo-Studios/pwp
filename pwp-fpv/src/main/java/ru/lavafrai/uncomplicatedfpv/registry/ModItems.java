package ru.lavafrai.uncomplicatedfpv.registry;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.jetbrains.annotations.NotNull;
import ru.lavafrai.uncomplicatedfpv.item.AddonDroneItem;
import ru.lavafrai.uncomplicatedfpv.item.DroneRelayItem;
import ru.lavafrai.uncomplicatedfpv.item.RadioItem;
import ru.lavafrai.uncomplicatedfpv.item.RebItem;
import ru.lavafrai.uncomplicatedfpv.item.RebMiniItem;
import ru.lavafrai.uncomplicatedfpv.item.Shahed136Item;

public final class ModItems {
    @NotNull
    public static final ModItems INSTANCE = new ModItems();

    @NotNull
    public static final DeferredRegister<Item> ITEMS;

    @NotNull
    public static final RegistryObject<Item> MAVIC_DRONE_WITH_DROP;

    @NotNull
    public static final RegistryObject<Item> MAVIC_DRONE_NO_DROP;

    @NotNull
    public static final RegistryObject<Item> FPV_DRONE;

    @NotNull
    public static final RegistryObject<Item> REB;

    @NotNull
    public static final RegistryObject<Item> REB_MINI;

    @NotNull
    public static final RegistryObject<Item> SHAHED136;

    @NotNull
    public static final RegistryObject<Item> RADIO;

    /** PWP: ретранслятор связи дронов. */
    @NotNull
    public static final RegistryObject<Item> DRONE_RELAY;

    private ModItems() {}

    public static final void register(@NotNull IEventBus eventBus) {
        ITEMS.register(eventBus);
    }

    private static final AddonDroneItem.EntityTypeAccessor MAVIC_DRONE_WITH_DROP$lambda$0$0() {
        return AddonDroneItem.Companion.fromType(ModEntityTypes.MAVIC_DRONE_WITH_DROP);
    }

    private static final Item MAVIC_DRONE_WITH_DROP$lambda$0() {
        Properties var10002 = new Properties().stacksTo(1);
        return new AddonDroneItem(var10002, ModItems::MAVIC_DRONE_WITH_DROP$lambda$0$0, null);
    }

    private static final AddonDroneItem.EntityTypeAccessor MAVIC_DRONE_NO_DROP$lambda$0$0() {
        return AddonDroneItem.Companion.fromType(ModEntityTypes.MAVIC_DRONE_NO_DROP);
    }

    private static final Item MAVIC_DRONE_NO_DROP$lambda$0() {
        Properties var10002 = new Properties().stacksTo(1);
        return new AddonDroneItem(var10002, ModItems::MAVIC_DRONE_NO_DROP$lambda$0$0, null);
    }

    private static final AddonDroneItem.EntityTypeAccessor FPV_DRONE$lambda$0$0() {
        return AddonDroneItem.Companion.fromType(ModEntityTypes.FPV_DRONE);
    }

    private static final Item FPV_DRONE$lambda$0() {
        Properties var10002 = new Properties().stacksTo(1);
        return new AddonDroneItem(var10002, ModItems::FPV_DRONE$lambda$0$0, null);
    }

    private static final Item REB$lambda$0() {
        Properties var10002 = new Properties().stacksTo(16);
        return new RebItem(var10002);
    }

    private static final Item REB_MINI$lambda$0() {
        Properties var10002 = new Properties().stacksTo(16);
        return new RebMiniItem(var10002);
    }

    private static final Item SHAHED136$lambda$0() {
        Properties var10002 = new Properties().stacksTo(1);
        return new Shahed136Item(var10002);
    }

    private static final Item RADIO$lambda$0() {
        Properties var10002 = new Properties().stacksTo(1);
        return new RadioItem(var10002);
    }

    static {
        DeferredRegister var10000 = DeferredRegister.create(ForgeRegistries.ITEMS, "uncomplicatedfpv");
        ITEMS = var10000;
        RegistryObject var0 = ITEMS.register("mavic_drone_with_drop", ModItems::MAVIC_DRONE_WITH_DROP$lambda$0);
        MAVIC_DRONE_WITH_DROP = var0;
        RegistryObject var1 = ITEMS.register("mavic_drone_no_drop", ModItems::MAVIC_DRONE_NO_DROP$lambda$0);
        MAVIC_DRONE_NO_DROP = var1;
        RegistryObject var2 = ITEMS.register("fpv_drone", ModItems::FPV_DRONE$lambda$0);
        FPV_DRONE = var2;
        RegistryObject var3 = ITEMS.register("reb", ModItems::REB$lambda$0);
        REB = var3;
        RegistryObject var4 = ITEMS.register("reb_mini", ModItems::REB_MINI$lambda$0);
        REB_MINI = var4;
        RegistryObject var5 = ITEMS.register("shahed136", ModItems::SHAHED136$lambda$0);
        SHAHED136 = var5;
        RegistryObject var6 = ITEMS.register("radio", ModItems::RADIO$lambda$0);
        RADIO = var6;
        DRONE_RELAY = ITEMS.register("drone_relay", () -> new DroneRelayItem(new Properties().stacksTo(4)));
    }
}
