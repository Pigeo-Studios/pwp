package com.pigeostudios.pwp.warfare.ammo;

import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * Магазины как в Squad поверх TaCZ — общее клиента и сервера: подсумок ({@link MagazinePouch}) лежит на стволе тегом
 * {@link #TAG} (сервер пишет при перезарядке, клиент читает для HUD), запас — россыпь TaCZ в инвентаре.
 */
public final class MagazineAmmo {
    private MagazineAmmo() {}

    /** Патроны запасных магазинов на стволе, от полного к пустому. */
    public static final String TAG = "PwpMags";

    /** Запас бесконечен (творческий ящик TaCZ) — магазинов нет, перезарядка как у TaCZ. */
    public static final int ENDLESS = -1;

    /** Подсумок со ствола; тега нет — {@code null} (свежий ствол кита: магазины соберёт {@link MagazinePouch}). */
    public static int[] read(ItemStack gun) {
        CompoundTag tag = gun.getTag();
        return tag != null && tag.contains(TAG, Tag.TAG_INT_ARRAY) ? tag.getIntArray(TAG) : null;
    }

    public static void write(ItemStack gun, int[] pouch) {
        gun.getOrCreateTag().putIntArray(TAG, pouch);
    }

    /**
     * Россыпь патронов ствола в инвентаре (патроны и ящики TaCZ) или {@link #ENDLESS}. Тот же набор слотов, что
     * берёт TaCZ при перезарядке (основной, броня, вторая рука).
     */
    public static int reserve(Inventory inv, ItemStack gun, ResourceLocation ammoId) {
        int reserve = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (s.getItem() instanceof IAmmo ammo) {
                if (ammo.isAmmoOfGun(gun, s)) reserve += s.getCount();
            } else if (s.getItem() instanceof IAmmoBox box) {
                if (box.isAllTypeCreative(s)) return ENDLESS;
                if (ammoId != null && ammoId.equals(box.getAmmoId(s))) {
                    if (box.isCreative(s)) return ENDLESS;
                    reserve += box.getAmmoCount(s);
                }
            }
        }
        return reserve;
    }
}
