package com.pigeostudios.pwp.warfare.server;

import com.pwp.api.match.layer.Layer;
import com.pwp.api.match.layer.NightLights;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Фонари на ночном слое ({@link Layer#flashlights}): после выдачи кита сервер сам ставит насадку-фонарь в слот LASER
 * каждого ствола TaCZ на поясе, если ствол её принимает ({@link NightLights#pick}). Киты не меняются, днём фонаря
 * нет. Зовётся из {@code ResupplyHandler.applyKitToPlayer} — единой точки выдачи (спавн, смена роли, режиссёр).
 */
public final class NightLightsService {
    private static final Logger LOG = LoggerFactory.getLogger(NightLightsService.class);

    private NightLightsService() {}

    /** Довесить фонари на стволы игрока, если слой ночной. */
    public static void equip(ServerPlayer player) {
        Layer layer = LayerSkyService.current();
        if (!com.pwp.api.match.layer.NightShelf.flashlights(layer)
                || !ModList.get().isLoaded("tacz")) return;
        Inventory inv = player.getInventory();
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack gun = inv.getItem(slot);
            IGun igun = IGun.getIGunOrNull(gun);
            if (igun == null) continue;
            try {
                boolean taken = !igun.getAttachment(gun, AttachmentType.LASER).isEmpty();
                NightLights.pick(taken, id -> igun.allowAttachment(gun, attachment(id)))
                        .ifPresent(id -> igun.installAttachment(gun, attachment(id)));
            } catch (RuntimeException e) {
                LOG.warn("Фонарь на ствол {} не встал", gun.getItem(), e);
            }
        }
    }

    private static ItemStack attachment(String id) {
        return AttachmentItemBuilder.create().setId(new ResourceLocation(id)).build();
    }
}
