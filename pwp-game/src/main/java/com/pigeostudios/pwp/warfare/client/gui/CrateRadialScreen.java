package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRequestCrateAmmo;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Снабжение из ящика: те же пункты, что у ФОБа ({@link SupplyRadialScreen}). Ящик исчез — меню закрывается. */
public class CrateRadialScreen extends SupplyRadialScreen {
    private final int entityId;
    private int materials;
    private boolean ammoCrate;

    public CrateRadialScreen(int entityId) {
        super(Component.translatable("gui.pwpwarfare.radial.crate_supply"));
        this.entityId = entityId;
    }

    @Override
    protected boolean refresh() {
        var level = Minecraft.getInstance().level;
        if (level == null) return true;
        if (!(level.getEntity(entityId) instanceof SupplyCrateEntity crate)) return false;
        materials = crate.getMaterials();
        ammoCrate = crate.isAmmoCrate();
        return true;
    }

    @Override
    protected int materials() {
        return materials;
    }

    @Override
    protected com.pigeostudios.pwp.warfare.build.RoleSource.Kind roleSource() {
        // как в Squad: роль меняют у ящика боеприпасов (у ящика стройки — нет)
        return ammoCrate ? com.pigeostudios.pwp.warfare.build.RoleSource.Kind.AMMO_CRATE : null;
    }

    @Override
    protected void send(int sector) {
        PacketHandler.INSTANCE.sendToServer(new PacketRequestCrateAmmo(entityId, sector));
    }

    @Override
    protected com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon costIcon() {
        // ящик боеприпасов — патроны, ящик стройки — молоток
        return ammoCrate
                ? com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.AMMO
                : com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.HAMMER;
    }

    /** Остаток ящика над диском (Squad D_1153), полоса — от полного ящика. */
    @Override
    protected java.util.List<Chip> supplyChips() {
        return java.util.List.of(new Chip(
                costIcon(),
                materials,
                WarfareConfig.SUPPLY_CRATE_MATERIALS.get(),
                ammoCrate
                        ? com.pigeostudios.pwp.warfare.client.gui.ui.WTheme.HUD_DANGER
                        : com.pwp.coreclient.gui.theme.PWPTheme.Colors.ACCENT));
    }

    @Override
    protected Component centerInfo() {
        // ящик патронов — «Боеприпасы», ящик стройки — «Стройматериалы» (было «Материалы» у обоих, проба 03.12)
        return Component.translatable(
                ammoCrate ? "pwp_ui_game.radial.crate_ammo_of" : "pwp_ui_game.radial.crate_build_of",
                materials,
                WarfareConfig.SUPPLY_CRATE_MATERIALS.get());
    }
}
