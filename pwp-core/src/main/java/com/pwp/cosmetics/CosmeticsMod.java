package com.pwp.cosmetics;

import com.pwp.cosmetics.network.PacketCosmeticEquip;
import com.pwp.cosmetics.network.PacketCosmeticEquipResult;
import java.util.Optional;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.simple.SimpleChannel;

/** Косметика (часть pwp-core). Пакеты — в канале core ({@link com.pwp.coreclient.network.PacketHandler}). */
public class CosmeticsMod {

    public static final String MODID = "pwp_cosmetics";
    public static final SimpleChannel NETWORK = com.pwp.coreclient.network.PacketHandler.INSTANCE;

    public CosmeticsMod() {
        // скины стволов: GunDisplayId на стволах инвентаря (этап 11)
        WeaponSkinService.init();
        // титул и нашивка, которые видят другие (этап 8)
        CosmeticLooks.init();
        if (net.minecraftforge.fml.loading.FMLEnvironment.dist == net.minecraftforge.api.distmarker.Dist.CLIENT) {
            // тест-стенд UI (/pwpui): регистрирует экраны только при включённом стенде
            com.pwp.cosmetics.gui.CosmeticsUiFixtures.register();
        }
    }

    /** Регистрирует пакеты косметики в канале core начиная с {@code id}; возвращает следующий свободный id. */
    public static int registerPackets(SimpleChannel ch, int id) {
        ch.registerMessage(
                id++,
                PacketCosmeticEquip.class,
                PacketCosmeticEquip::encode,
                PacketCosmeticEquip::decode,
                com.pwp.api.net.PacketFloodGuard.guard(PacketCosmeticEquip::handle),
                Optional.of(NetworkDirection.PLAY_TO_SERVER));
        ch.registerMessage(
                id++,
                PacketCosmeticEquipResult.class,
                PacketCosmeticEquipResult::encode,
                PacketCosmeticEquipResult::decode,
                PacketCosmeticEquipResult::handle,
                Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        return id;
    }
}
