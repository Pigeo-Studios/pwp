package com.pigeostudios.pwp.warfare.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.ammo.MagazineAmmo;
import com.pigeostudios.pwp.warfare.ammo.MagazinePouch;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.hud.MagazineRow;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.Rect;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.util.AttachmentDataUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Блок оружия справа внизу вместо HUD TaCZ ({@code tacz:tac_gun_hud_overlay} гасит {@link #TACZ_GUN_HUD}), как в
 * Squad: силуэт ствола, режим огня и ряд магазинов — без счёта патронов. Заряженный магазин крупный и опустошается по
 * остатку, запасные — мелкие, каждый со своей заливкой (подсумок со ствола, {@link MagazinePouch}). Место — та же
 * зона {@link HudZones#gunHud()}, что занимал TaCZ; ряд магазинов — полоса под ней. Подсумок пересчитывается раз в
 * {@link #RECOUNT_TICKS}: обход инвентаря не покадровый.
 */
@OnlyIn(Dist.CLIENT)
public final class MagazineHud {
    private MagazineHud() {}

    /** Блок оружия TaCZ 1.2.0 (патроны цифрами, запас, строка версии) — не рисуется, его место у этого HUD. */
    public static final ResourceLocation TACZ_GUN_HUD = new ResourceLocation("tacz", "tac_gun_hud_overlay");

    private static final int MAX_ICONS = 8;
    private static final int RECOUNT_TICKS = 5;
    /** Заряженный магазин и запасной (GUI-пиксели). */
    private static final int BIG_W = 6, BIG_H = 12, SMALL_W = 4, SMALL_H = 9, STEP = 2;
    /** Силуэт ствола TaCZ ({@code GunDisplayInstance.getHUDTexture()}), как рисовал TaCZ. */
    private static final int GUN_W = 39, GUN_H = 13;

    private static long countedAt = Long.MIN_VALUE;
    private static ItemStack countedFor = ItemStack.EMPTY;
    private static int[] pouch = new int[0];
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
            recount(mc, gun, iGun);
        }
        if (magSize <= 0) return;
        int current = iGun.getCurrentAmmoCount(gun) + (iGun.hasBulletInBarrel(gun) ? 1 : 0);
        HudZones z = WHud.zones();
        int guiW = mc.getWindow().getGuiScaledWidth();
        GunDisplayInstance display = TimelessAPI.getGunDisplay(gun).orElse(null);
        ResourceLocation tex = display == null
                ? null
                : current > 0 || display.getHudEmptyTexture() == null
                        ? display.getHUDTexture()
                        : display.getHudEmptyTexture();
        drawGun(g, z, tex, fireMode(IGun.getMainHandFireMode(mc.player)));
        draw(g, z, guiW, MagazineRow.of(current, magSize, endless ? null : pouch, MAX_ICONS), endless);
    }

    private static Component fireMode(FireMode mode) {
        if (mode == null) return null;
        return switch (mode) {
            case AUTO -> Component.translatable("gui.pwpwarfare.hud.fire.auto");
            case SEMI -> Component.translatable("gui.pwpwarfare.hud.fire.semi");
            case BURST -> Component.translatable("gui.pwpwarfare.hud.fire.burst");
            default -> null;
        };
    }

    /**
     * Силуэт ствола и режим огня в зоне {@link HudZones#gunHud()} (у правого края). {@code tex == null} — силуэт не
     * рисуется (галерея HUD рисует свою заглушку).
     */
    public static void drawGun(GuiGraphics g, HudZones z, ResourceLocation tex, Component fireMode) {
        Rect hud = z.gunHud();
        int right = hud.right() - HudZones.EDGE;
        int y = hud.y() + 1;
        if (tex != null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            g.blit(tex, right - GUN_W, y, 0, 0, GUN_W, GUN_H, GUN_W, GUN_H);
            RenderSystem.disableBlend();
        }
        if (fireMode != null) {
            Font font = Minecraft.getInstance().font;
            g.drawString(font, fireMode, right - font.width(fireMode), y + GUN_H + 2, WTheme.HUD_LABEL, true);
        }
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
        // запасные — справа налево: самый пустой крайний справа, заряженный — крайний слева, крупный
        float[] spares = v.spares();
        for (int i = spares.length - 1; i >= 0; i--) {
            x -= SMALL_W;
            mag(g, x, bottom - SMALL_H, SMALL_W, SMALL_H, spares[i], false);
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

    private static void recount(Minecraft mc, ItemStack gun, IGun iGun) {
        pouch = new int[0];
        endless = false;
        var index = TimelessAPI.getCommonGunIndex(iGun.getGunId(gun)).orElse(null);
        if (index == null) {
            magSize = 0;
            return;
        }
        magSize = AttachmentDataUtils.getAmmoCountWithAttachment(gun, index.getGunData());
        int reserve = iGun.useDummyAmmo(gun)
                ? iGun.getDummyAmmoAmount(gun)
                : MagazineAmmo.reserve(
                        mc.player.getInventory(), gun, index.getGunData().getAmmoId());
        if (reserve == MagazineAmmo.ENDLESS) {
            endless = true;
            return;
        }
        // тот же разбор, что на сервере при перезарядке: подсумок со ствола, сверенный с россыпью
        pouch = MagazinePouch.reconcile(MagazineAmmo.read(gun), reserve, magSize);
    }
}
