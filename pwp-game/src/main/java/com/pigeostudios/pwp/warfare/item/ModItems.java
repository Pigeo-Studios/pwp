package com.pigeostudios.pwp.warfare.item;

import com.pigeostudios.pwp.warfare.block.ModBlocks;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

// Реестр всех предметов мода
// Регистрация предметов через DeferredRegister Forge
public class ModItems {
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, "pwpwarfare");
    public static final RegistryObject<Item> BLUE_APC =
            ITEMS.register("blue_apc", () -> new VehicleMarkerItem("BLUE", "APC", 20, 40));
    public static final RegistryObject<Item> BLUE_TANK =
            ITEMS.register("blue_tank", () -> new VehicleMarkerItem("BLUE", "TANK", 40, 30));
    public static final RegistryObject<Item> BLUE_HELICOPTER =
            ITEMS.register("blue_helicopter", () -> new VehicleMarkerItem("BLUE", "HELICOPTER", 16, 20));
    public static final RegistryObject<Item> RED_APC =
            ITEMS.register("red_apc", () -> new VehicleMarkerItem("RED", "APC", 20, 40));
    public static final RegistryObject<Item> RED_TANK =
            ITEMS.register("red_tank", () -> new VehicleMarkerItem("RED", "TANK", 40, 30));
    public static final RegistryObject<Item> RED_HELICOPTER =
            ITEMS.register("red_helicopter", () -> new VehicleMarkerItem("RED", "HELICOPTER", 16, 20));
    public static final RegistryObject<Item> BLUE_COMBAT_VEHICLE =
            ITEMS.register("blue_combat_vehicle", () -> new VehicleMarkerItem("BLUE", "Combat Vehicle", 10, 30));
    public static final RegistryObject<Item> BLUE_INFANTRY_VEHICLE =
            ITEMS.register("blue_infantry_vehicle", () -> new VehicleMarkerItem("BLUE", "Infantry Vehicle", 5, 20));
    public static final RegistryObject<Item> BLUE_BOAT =
            ITEMS.register("blue_boat", () -> new VehicleMarkerItem("BLUE", "BOAT", 5, 10));
    public static final RegistryObject<Item> BLUE_MOTORCYCLE =
            ITEMS.register("blue_motorcycle", () -> new VehicleMarkerItem("BLUE", "Motorcycle", 2, 10));
    public static final RegistryObject<Item> BLUE_LIGHT_SUPPLY =
            ITEMS.register("blue_light_supply", () -> new SupplyTruckMarkerItem("BLUE", 5, "Light Supply", 80));
    public static final RegistryObject<Item> RED_BOAT =
            ITEMS.register("red_boat", () -> new VehicleMarkerItem("RED", "BOAT", 5, 10));
    public static final RegistryObject<Item> RED_COMBAT_VEHICLE =
            ITEMS.register("red_combat_vehicle", () -> new VehicleMarkerItem("RED", "Combat Vehicle", 10, 30));
    public static final RegistryObject<Item> RED_INFANTRY_VEHICLE =
            ITEMS.register("red_infantry_vehicle", () -> new VehicleMarkerItem("RED", "Infantry Vehicle", 5, 20));
    public static final RegistryObject<Item> BLUE_CAS_HELICOPTER =
            ITEMS.register("blue_cas_helicopter", () -> new VehicleMarkerItem("BLUE", "CAS Helicopter", 40, 20));
    public static final RegistryObject<Item> RED_CAS_HELICOPTER =
            ITEMS.register("red_cas_helicopter", () -> new VehicleMarkerItem("RED", "CAS Helicopter", 40, 20));
    public static final RegistryObject<Item> BLUE_CAS_FIGHTER =
            ITEMS.register("blue_cas_fighter", () -> new VehicleMarkerItem("BLUE", "CAS Fighter", 50, 10));
    public static final RegistryObject<Item> RED_CAS_FIGHTER =
            ITEMS.register("red_cas_fighter", () -> new VehicleMarkerItem("RED", "CAS Fighter", 50, 10));
    public static final RegistryObject<Item> BLUE_STATIC_ZU =
            ITEMS.register("blue_static_zu", () -> new VehicleMarkerItem("BLUE", "Static ZU", 0, 0));
    public static final RegistryObject<Item> BLUE_MOBILE_ZU =
            ITEMS.register("blue_mobile_zu", () -> new VehicleMarkerItem("BLUE", "Mobile ZU", 40, 20));
    public static final RegistryObject<Item> RED_STATIC_ZU =
            ITEMS.register("red_static_zu", () -> new VehicleMarkerItem("RED", "Static ZU", 0, 0));
    public static final RegistryObject<Item> RED_MOBILE_ZU =
            ITEMS.register("red_mobile_zu", () -> new VehicleMarkerItem("RED", "Mobile ZU", 40, 20));
    public static final RegistryObject<Item> RED_MOTORCYCLE =
            ITEMS.register("red_motorcycle", () -> new VehicleMarkerItem("RED", "Motorcycle", 2, 10));
    public static final RegistryObject<Item> RED_LIGHT_SUPPLY =
            ITEMS.register("red_light_supply", () -> new SupplyTruckMarkerItem("RED", 5, "Light Supply", 80));
    public static final RegistryObject<Item> BLUE_SUPPLY_MARKER =
            ITEMS.register("blue_supply_marker", () -> new SupplyTruckMarkerItem("BLUE", 5, "Supply Truck", 100));
    public static final RegistryObject<Item> RED_SUPPLY_MARKER =
            ITEMS.register("red_supply_marker", () -> new SupplyTruckMarkerItem("RED", 5, "Supply Truck", 100));
    public static final RegistryObject<Item> BLUE_SUPPLY_HELICOPTER = ITEMS.register(
            "blue_supply_helicopter", () -> new SupplyTruckMarkerItem("BLUE", 20, "Supply Helicopter", 100));
    public static final RegistryObject<Item> RED_SUPPLY_HELICOPTER = ITEMS.register(
            "red_supply_helicopter", () -> new SupplyTruckMarkerItem("RED", 20, "Supply Helicopter", 100));
    public static final RegistryObject<Item> BLUE_HEAVY_SUPPLY =
            ITEMS.register("blue_heavy_supply", () -> new SupplyTruckMarkerItem("BLUE", 10, "Heavy Supply", 100));
    public static final RegistryObject<Item> RED_HEAVY_SUPPLY =
            ITEMS.register("red_heavy_supply", () -> new SupplyTruckMarkerItem("RED", 10, "Heavy Supply", 100));
    public static final RegistryObject<Item> BLUE_SPG =
            ITEMS.register("blue_spg", () -> new VehicleMarkerItem("BLUE", "SPG", 40, 30));
    public static final RegistryObject<Item> RED_SPG =
            ITEMS.register("red_spg", () -> new VehicleMarkerItem("RED", "SPG", 40, 30));
    public static final RegistryObject<Item> VEHICLE_SPAWNER_ITEM = ITEMS.register(
            "vehicle_spawner", () -> new BlockItem((Block) ModBlocks.VEHICLE_SPAWNER_BLOCK.get(), new Properties()));
    public static final RegistryObject<Item> KIT_SETUP_ITEM = ITEMS.register("kit_setup", () -> new KitSetupItem());
    public static final RegistryObject<Item> FACTION_KIT_SETUP_ITEM =
            ITEMS.register("faction_kit_setup", () -> new FactionKitSetupItem());
    public static final RegistryObject<Item> FACTION_VEHICLE_SETUP_ITEM =
            ITEMS.register("faction_vehicle_setup", () -> new FactionVehicleSetupItem());
    public static final RegistryObject<Item> SKIN_SETUP_ITEM = ITEMS.register("skin_setup", () -> new SkinSetupItem());
    public static final RegistryObject<Item> ENTRENCHING_TOOL =
            ITEMS.register("entrenching_tool", EntrenchingToolItem::new);
    public static final RegistryObject<Item> BINOCULARS = ITEMS.register("binoculars", BinocularsItem::new);
    public static final RegistryObject<Item> SQUAD_LEADER_RADIO = ITEMS.register("squad_leader_radio", RallyItem::new);
    public static final RegistryObject<Item> AGS_AMMO = ITEMS.register("ags_ammo_box", AGSAmmoItem::new);
    public static final RegistryObject<Item> M2_AMMO = ITEMS.register("m2_ammo_box", M2AmmoItem::new);
    public static final RegistryObject<Item> AGS_PROJECTILE_ITEM =
            ITEMS.register("ags_projectile", () -> new Item(new Properties()));
    public static final RegistryObject<Item> MAIN_SUPPLY_ITEM = ITEMS.register(
            "main_supply", () -> new BlockItem((Block) ModBlocks.MAIN_SUPPLY_BLOCK.get(), new Properties()));
    public static final RegistryObject<Item> AMMO_BAG =
            ITEMS.register("ammo_bag", () -> new AmmoBagItem((Block) ModBlocks.AMMO_BAG_BLOCK.get(), new Properties()));
    public static final RegistryObject<Item> GAME_START_TRIGGER_ITEM = ITEMS.register(
            "game_start_trigger", () -> new BlockItem((Block) ModBlocks.GAME_START_TRIGGER.get(), new Properties()));
    public static final RegistryObject<Item> DRONE_AMMO_POUCH =
            ITEMS.register("drone_ammo_pouch", () -> new Item(new Properties().stacksTo(8)));

    public static void register(IEventBus eventBus) {
        ITEMS.register(eventBus);
    }
}
