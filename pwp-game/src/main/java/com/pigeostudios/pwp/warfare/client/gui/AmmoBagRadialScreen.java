package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.block.AmmoBagBlockEntity;
import com.pigeostudios.pwp.warfare.build.FobSupply;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.AmmoBagService;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Мешок с патронами (как в Squad): «Пополнить» (цена роли, из запаса мешка) и «Забрать» (хозяин или стрелок своей
 * команды). В центре — запас мешка. Решает сервер ({@link AmmoBagService}); красным — то, что он откажет.
 */
@OnlyIn(Dist.CLIENT)
public class AmmoBagRadialScreen extends WarfareRadialScreen {
    private final BlockPos pos;
    private AmmoBagBlockEntity bag;

    public AmmoBagRadialScreen(BlockPos pos) {
        super(Component.translatable("gui.pwpwarfare.radial.ammo_bag"));
        this.pos = pos;
    }

    private void send(int action) {
        PacketHandler.INSTANCE.sendToServer(new AmmoBagService.Action(pos, action));
        onClose();
    }

    @Override
    protected List<Entry> entries() {
        var mc = Minecraft.getInstance();
        bag = mc.level != null && mc.level.getBlockEntity(pos) instanceof AmmoBagBlockEntity b ? b : null;
        if (mc.level != null && bag == null) onClose(); // мешка больше нет
        int points = bag == null ? 0 : bag.points();
        int cost = FobSupply.roleCost(ClientData.myCurrentKit);
        var p = mc.player;
        String team = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
        boolean enemy = bag != null && !bag.team().isEmpty() && !bag.team().equalsIgnoreCase(team);
        boolean canTake = p != null
                && bag != null
                && !enemy
                && AmmoBagService.canPickUp(p.getUUID(), team, ClientData.myCurrentKit, bag.owner(), bag.team());
        Entry rearm = Entry.of(
                        Component.translatable("gui.pwpwarfare.radial.item.resupply"),
                        WarfareIcon.AMMO,
                        () -> send(AmmoBagService.REARM))
                .detail(SupplyRadialScreen.cost(cost))
                .warn(enemy || points <= 0);
        Entry take = Entry.of(
                        Component.translatable("gui.pwpwarfare.radial.item.pick_up_bag"),
                        WarfareIcon.BACKPACK,
                        () -> send(AmmoBagService.PICK_UP))
                // этап 3: можно — пояснение в подсказке сбоку; нельзя — причина в центре и красная дуга сектора
                .description(canTake ? Component.translatable("gui.pwpwarfare.radial.bag.take_ok") : null)
                .reason(canTake ? null : Component.translatable("gui.pwpwarfare.radial.bag.take_owner_only"));
        return List.of(rearm, take);
    }

    @Override
    protected Component centerInfo() {
        return Component.translatable(
                "gui.pwpwarfare.radial.bag_points", bag == null ? 0 : bag.points(), FobSupply.BAG_POINTS);
    }
}
