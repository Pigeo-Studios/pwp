package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareRadialScreen;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Снабжение (ФОБ и ящик — один набор пунктов, раньше скопированный в двух экранах): пополнить БК (кулдаун 60 с),
 * снаряды миномёта и ПТРК. Красным — кулдаун/нехватка материалов; клик уходит на сервер всегда (решает сервер).
 * Наследник даёт материалы, кулдауны установок и отправку запроса сектора (0 — БК, 3 — миномёт, 4 — ПТРК).
 */
@OnlyIn(Dist.CLIENT)
abstract class SupplyRadialScreen extends WarfareRadialScreen {
    static final int SECTOR_AMMO = 0;
    static final int SECTOR_MORTAR = 3;
    static final int SECTOR_TOW = 4;
    static final int MORTAR_COST = 20;
    static final int TOW_COST = 50;

    protected SupplyRadialScreen(Component title) {
        super(title);
    }

    /** Обновить данные источника перед кадром; false — источника больше нет (меню закрыть). */
    protected abstract boolean refresh();

    protected abstract int materials();

    protected int mortarCooldownTicks() {
        return 0;
    }

    protected int towCooldownTicks() {
        return 0;
    }

    protected abstract void send(int sector);

    /** Где меняем роль (ФОБ / ящик боеприпасов); null — смена роли здесь недоступна. */
    protected com.pigeostudios.pwp.warfare.build.RoleSource.Kind roleSource() {
        return null;
    }

    private void request(int sector) {
        send(sector);
        onClose();
    }

    static Component cost(int c) {
        return Component.translatable("gui.pwpwarfare.radial.cost", c);
    }

    static Component cooldown(int ticks) {
        return Component.translatable("gui.pwpwarfare.radial.cooldown", ticks / 20);
    }

    private Entry gun(String item, int sector, int cost, int cd) {
        int m = materials();
        return Entry.of(
                        Component.translatable("gui.pwpwarfare.radial.item." + item),
                        WarfareIcon.TARGET,
                        () -> request(sector))
                .detail(cd > 0 ? cooldown(cd) : cost(cost))
                .warn(cd > 0 || m < cost);
    }

    @Override
    protected List<Entry> entries() {
        // источник исчез — закрыть (как раньше), пункты этого кадра всё равно отдать: пустой список радиалка не рисует
        if (!refresh()) onClose();
        int m = materials();
        // цена по роли (как на сервере, FobSupply.roleCost); меньше — пополнение частичное
        int cost = com.pigeostudios.pwp.warfare.build.FobSupply.roleCost(ClientData.myCurrentKit);
        Component resupplyLabel = Component.translatable("gui.pwpwarfare.radial.item.resupply");
        // без кулдауна (как в Squad): цену задаёт роль, при нехватке — частичное пополнение
        Entry resupply = Entry.of(resupplyLabel, WarfareIcon.CRATE, () -> request(SECTOR_AMMO))
                .detail(cost(cost))
                .warn(m < cost);
        java.util.List<Entry> out = new java.util.ArrayList<>();
        out.add(resupply);
        var src = roleSource();
        if (src != null) {
            // смена роли как в Squad: новая роль полной, платишь разницу с остатком снаряжения
            out.add(Entry.of(
                    Component.translatable("gui.pwpwarfare.radial.item.change_role"),
                    WarfareIcon.PERSON,
                    () -> net.minecraft.client.Minecraft.getInstance().setScreen(new RoleChangeScreen(src, true))));
        }
        out.add(gun("mortar", SECTOR_MORTAR, MORTAR_COST, mortarCooldownTicks()));
        out.add(gun("tow", SECTOR_TOW, TOW_COST, towCooldownTicks()));
        return out;
    }
}
