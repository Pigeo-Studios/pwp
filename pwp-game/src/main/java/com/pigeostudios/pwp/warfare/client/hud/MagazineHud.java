package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.hud.MagazineRow;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.Rect;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAmmo;
import com.tacz.guns.api.item.IAmmoBox;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Ряд магазинов под блоком оружия TaCZ (как в Squad): заряженный — крупный и опустошается по остатку, запасные —
 * мелкие. Правило — {@link MagazineRow}; место — свободная полоса под {@link HudZones#gunHud()} (TaCZ кончает
 * рисовать на {@code h−25}). Запас пересчитывается раз в {@link #RECOUNT_TICKS}: обход инвентаря не покадровый.
 */
@OnlyIn(Dist.CLIENT)
public final class MagazineHud {
    private MagazineHud() {}

    private static final int MAX_ICONS = 8;
    private static final int RECOUNT_TICKS = 5;
    /** Заряженный магазин и запасной (GUI-пиксели). */
    private static final int BIG_W = 6, BIG_H = 12, SMALL_W = 4, SMALL_H = 9, STEP = 2;

    private static long countedAt = Long.MIN_VALUE;
    private static ItemStack countedFor = ItemStack.EMPTY;
    private static int reserve;
    private static int magSize;
    private static boolean endless;

    public static void render(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.player.isSpectator()) return;
        ItemStack gun = mc.player.getMainHandItem();
        IGun iGun = IGun.getIGunOrNull(gun);
        if (iGun == null) return;
        long now = mc.level.getGameTime();
        if (gun != countedFor || now - countedAt >= RECOUNT_TICKS || now < countedAt) {
            countedFor = gun;
            countedAt = now;
            recount(mc.player.getInventory(), gun, iGun);
        }
        if (magSize <= 0) return;
        int current = iGun.getCurrentAmmoCount(gun) + (iGun.hasBulletInBarrel(gun) ? 1 : 0);
        draw(
                g,
                WHud.zones(),
                mc.getWindow().getGuiScaledWidth(),
                MagazineRow.of(current, magSize, endless ? 0 : reserve, MAX_ICONS),
                endless);
    }

    /** Ряд магазинов по готовому виду (игра и галерея HUD — одна отрисовка). */
    public static void draw(GuiGraphics g, HudZones z, int guiW, MagazineRow.View v, boolean endless) {
        Rect hud = z.gunHud();
        int right = hud.right() - HudZones.EDGE;
        int bottom = hud.bottom() + HudZones.GUN_HUD_BOTTOM - 3;
        // узкое окно: хотбар доходит до блока оружия — ряд не рисуем, чтобы не лечь на слоты
        if (guiW / 2 + 95 > hud.x()) return;
        Font font = Minecraft.getInstance().font;
        int x = right;
        if (endless) {
            String inf = "∞";
            x -= font.width(inf);
            g.drawString(font, inf, x, bottom - font.lineHeight + 1, WTheme.HUD_VALUE, true);
            x -= STEP + 1;
        } else if (v.more() > 0) {
            String more = "+" + v.more();
            x -= font.width(more);
            g.drawString(font, more, x, bottom - font.lineHeight + 1, WTheme.HUD_VALUE, true);
            x -= STEP + 1;
        }
        // запасные — справа налево: неполный крайний справа, заряженный — крайний слева, крупный
        if (v.partial() > 0F) {
            x -= SMALL_W;
            mag(g, x, bottom - SMALL_H, SMALL_W, SMALL_H, v.partial(), false);
            x -= STEP;
        }
        for (int i = 0; i < v.full(); i++) {
            x -= SMALL_W;
            mag(g, x, bottom - SMALL_H, SMALL_W, SMALL_H, 1F, false);
            x -= STEP;
        }
        x -= BIG_W + 1;
        mag(g, x, bottom - BIG_H, BIG_W, BIG_H, v.loaded(), v.loaded() <= 0.25F);
    }

    /** Магазин: тёмный корпус с контуром, заливка снизу по остатку; пустеющий заряженный — цвет опасности. */
    private static void mag(GuiGraphics g, int x, int y, int w, int h, float fill, boolean low) {
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xB0000000);
        g.fill(x, y, x + w, y + h, 0x50FFFFFF);
        int fh = Math.round(h * Math.max(0F, Math.min(1F, fill)));
        if (fh > 0)
            g.fill(x, y + h - fh, x + w, y + h, 0xFF000000 | ((low ? WTheme.HUD_DANGER : WTheme.HUD_VALUE) & 0xFFFFFF));
    }

    private static void recount(Inventory inv, ItemStack gun, IGun iGun) {
        reserve = 0;
        endless = false;
        ResourceLocation gunId = iGun.getGunId(gun);
        var index = TimelessAPI.getCommonGunIndex(gunId).orElse(null);
        if (index == null) {
            magSize = 0;
            return;
        }
        magSize = AttachmentDataUtils.getAmmoCountWithAttachment(gun, index.getGunData());
        if (iGun.useDummyAmmo(gun)) {
            reserve = iGun.getDummyAmmoAmount(gun);
            return;
        }
        ResourceLocation ammoId = index.getGunData().getAmmoId();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            if (s.getItem() instanceof IAmmo ammo) {
                if (ammo.isAmmoOfGun(gun, s)) reserve += s.getCount();
            } else if (s.getItem() instanceof IAmmoBox box) {
                if (box.isAllTypeCreative(s)) endless = true;
                else if (ammoId != null && ammoId.equals(box.getAmmoId(s))) {
                    if (box.isCreative(s)) endless = true;
                    else reserve += box.getAmmoCount(s);
                }
            }
        }
    }
}
