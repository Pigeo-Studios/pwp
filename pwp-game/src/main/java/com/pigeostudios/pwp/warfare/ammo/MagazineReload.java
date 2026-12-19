package com.pigeostudios.pwp.warfare.ammo;

import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.item.ModernKineticGunScriptAPI;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.FeedType;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Перезарядка магазинами, как в Squad (сервер). TaCZ доливает магазин россыпью: {@code consumeAmmoFromPlayer(нужно)}
 * → {@code putAmmoInMagazine(взято)} — так делают и встроенная перезарядка, и Lua-скрипты ганпаков. Миксин
 * {@code TaczMagazineReloadMixin} подменяет «взято» так, чтобы в стволе оказался самый полный магазин подсумка, а
 * вынутый вернулся в подсумок со своими патронами ({@link MagazinePouch#reload}). Патроны не теряются и не берутся из
 * воздуха: в инвентаре остаётся ровно сумма подсумка.
 *
 * <p>Только игрок в выживании/приключении, подача {@link FeedType#MAGAZINE} (трубчатые дробовики и ленты — как у TaCZ),
 * без бесконечной перезарядки и «пустышек» TaCZ, без творческого ящика.
 */
public final class MagazineReload {
    private MagazineReload() {}

    /** Вызов {@code consumeAmmoFromPlayer} изнутри подмены — мимо миксина (серверный поток, без гонок). */
    private static boolean inner;

    public static boolean inner() {
        return inner;
    }

    /**
     * Сколько вернуть скрипту вместо «взято из инвентаря»; {@code null} — не наш случай, TaCZ как есть.
     *
     * @param needed запрошено скриптом
     */
    public static Integer consume(ModernKineticGunScriptAPI api, int needed) {
        if (!(api.getShooter() instanceof ServerPlayer player) || player.isCreative() || player.isSpectator())
            return null;
        if (!api.isReloadingNeedConsumeAmmo() || api.useInventoryAmmo()) return null;
        ItemStack gun = api.getItemStack();
        AbstractGunItem item = api.getAbstractGunItem();
        CommonGunIndex index = api.getGunIndex();
        if (gun == null || item == null || index == null || item.useDummyAmmo(gun)) return null;
        GunData data = index.getGunData();
        if (data.getReloadData().getType() != FeedType.MAGAZINE
                || data.getReloadData().isInfinite()) return null;
        // полная доливка магазина — это перезарядка; иные вызовы (по патрону, затвор) — не трогаем
        if (needed <= 0 || needed != api.getNeededAmmoAmount()) return null;
        ResourceLocation ammoId = data.getAmmoId();
        int reserve = MagazineAmmo.reserve(player.getInventory(), gun, ammoId);
        if (reserve == MagazineAmmo.ENDLESS) return null;
        int magSize = AttachmentDataUtils.getAmmoCountWithAttachment(gun, data);
        int loaded = item.getCurrentAmmoCount(gun);
        MagazinePouch.Swap swap = MagazinePouch.reload(MagazineAmmo.read(gun), reserve, magSize, loaded);
        if (swap == null) return 0;
        int result;
        if (swap.insert() >= loaded) {
            // вставленный полнее вынутого: из россыпи берём только разницу, вынутый «остаётся» её частью
            inner = true;
            try {
                result = api.consumeAmmoFromPlayer(swap.insert() - loaded);
            } finally {
                inner = false;
            }
        } else {
            // вставленный пустее: лишнее из ствола — обратно в россыпь (это и есть вынутый магазин)
            int back = loaded - swap.insert();
            item.setCurrentAmmoCount(gun, swap.insert());
            giveAmmo(player, ammoId, back);
            result = 0;
        }
        MagazineAmmo.write(gun, swap.pouch());
        return result;
    }

    private static void giveAmmo(ServerPlayer player, ResourceLocation ammoId, int count) {
        ItemStack proto = AmmoItemBuilder.create().setId(ammoId).setCount(1).build();
        int left = count;
        while (left > 0) {
            int n = Math.min(left, Math.max(1, proto.getMaxStackSize()));
            ItemStack add = proto.copy();
            add.setCount(n);
            if (!player.getInventory().add(add)) player.drop(add, false);
            left -= n;
        }
    }
}
