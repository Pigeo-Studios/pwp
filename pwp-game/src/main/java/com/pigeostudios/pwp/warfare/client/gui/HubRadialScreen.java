package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketRequestAmmo;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * Снабжение ФОБа: пункты — {@link SupplyRadialScreen}; запасы — из синка ФОБов своей команды ({@code
 * ClientData.hubAt}), кулдауны установок — из блока рации (сервер шлёт их открывшему меню, {@code HubBlock.use}).
 */
public class HubRadialScreen extends SupplyRadialScreen {
    private final BlockPos hubPos;
    private HubBlockEntity hub;

    public HubRadialScreen(BlockPos pos) {
        super(Component.translatable("gui.pwpwarfare.radial.hub_supply"));
        this.hubPos = pos;
    }

    @Override
    protected boolean refresh() {
        var level = Minecraft.getInstance().level;
        // превью (/pwpui) без мира: пункты рисуются с нулями, меню не закрывается
        if (level == null) return true;
        hub = level.getBlockEntity(hubPos) instanceof HubBlockEntity h ? h : null;
        return true;
    }

    @Override
    protected int materials() {
        // снабжение у ФОБа тратит боеприпасы (стройка — отдельный пул)
        var info = com.pigeostudios.pwp.warfare.client.ClientData.hubAt(hubPos);
        return info == null ? 0 : info.ammo;
    }

    /** Очки стройки ФОБа (синк своей команды). */
    private int buildPoints() {
        var info = com.pigeostudios.pwp.warfare.client.ClientData.hubAt(hubPos);
        return info == null ? 0 : info.materials;
    }

    @Override
    protected int mortarCooldownTicks() {
        return hub == null ? 0 : hub.cooldownMortar;
    }

    @Override
    protected boolean heavyGuns() {
        return true;
    }

    @Override
    protected int agsCooldownTicks() {
        return hub == null ? 0 : hub.cooldownAGS;
    }

    @Override
    protected int m2CooldownTicks() {
        return hub == null ? 0 : hub.cooldownM2;
    }

    @Override
    protected int towCooldownTicks() {
        return hub == null ? 0 : hub.cooldownTOW;
    }

    @Override
    protected com.pigeostudios.pwp.warfare.build.RoleSource.Kind roleSource() {
        return com.pigeostudios.pwp.warfare.build.RoleSource.Kind.FOB;
    }

    @Override
    protected void send(int sector) {
        PacketHandler.INSTANCE.sendToServer(new PacketRequestAmmo(hubPos, sector));
    }

    @Override
    protected Component centerInfo() {
        return Component.translatable("gui.pwpwarfare.radial.fob_points", buildPoints(), materials());
    }

    /** Запас ФОБа над диском (Squad A_1850: красная фишка патронов, жёлтая стройки, полоса от вместимости). */
    @Override
    protected java.util.List<Chip> supplyChips() {
        int cap = com.pigeostudios.pwp.warfare.build.FobSupply.CAP;
        return java.util.List.of(
                new Chip(
                        com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.AMMO,
                        materials(),
                        cap,
                        com.pigeostudios.pwp.warfare.client.gui.ui.WTheme.HUD_DANGER),
                new Chip(
                        com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon.HAMMER,
                        buildPoints(),
                        cap,
                        com.pwp.coreclient.gui.theme.PWPTheme.Colors.ACCENT));
    }
}
