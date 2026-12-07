package com.pigeostudios.pwp.warfare.client.gui.map;

import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Имя машины игроку — одно правило: перевод сущности мода на языке клиента (по id реестра) → подпись пула
 * ({@code display}) → null. Ключ пула ({@code vehicleName}) игроку не показывается никогда.
 */
@OnlyIn(Dist.CLIENT)
public final class VehicleNames {
    private VehicleNames() {}

    /** Имя по id сущности и подписи пула; null — назвать нечем (показывать категорию). */
    public static Component of(String vehicleId, String display) {
        ResourceLocation rl = vehicleId == null || vehicleId.isBlank() ? null : ResourceLocation.tryParse(vehicleId);
        // у ENTITY_TYPES есть значение по умолчанию (свинья): неизвестный id — только через containsKey
        if (rl != null && ForgeRegistries.ENTITY_TYPES.containsKey(rl)) {
            var type = ForgeRegistries.ENTITY_TYPES.getValue(rl);
            if (type != null && I18n.exists(type.getDescriptionId())) return type.getDescription();
        }
        return display == null || display.isBlank() ? null : Component.literal(display);
    }

    /** Имя машины площадки; null — назвать нечем. */
    public static Component of(WarfareWorldData.SpawnerInfo s) {
        return s == null ? null : of(s.vehicleId, s.displayName);
    }
}
