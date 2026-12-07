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
 * Наследник даёт материалы, кулдауны установок и отправку запроса сектора (0 — БК, 1 — АГС, 2 — M2, 3 — миномёт,
 * 4 — ПТРК). Ящики к M2 и АГС — только у ФОБа ({@link #heavyGuns()}).
 */
@OnlyIn(Dist.CLIENT)
abstract class SupplyRadialScreen extends WarfareRadialScreen {
    static final int SECTOR_AMMO = 0;
    static final int SECTOR_AGS = 1;
    static final int SECTOR_M2 = 2;
    static final int SECTOR_MORTAR = 3;
    static final int AGS_COST = com.pigeostudios.pwp.warfare.network.PacketRequestAmmo.AGS_COST;
    static final int M2_COST = com.pigeostudios.pwp.warfare.network.PacketRequestAmmo.M2_COST;
    static final int SECTOR_TOW = 4;
    /** Патроны к установкам Frontline Combat Pack: гранаты 40 мм (АГС-17) и тяжёлые (ДШК). */
    static final int SECTOR_FCP_AGS_AMMO = 5;

    static final int SECTOR_FCP_MG_AMMO = 6;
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

    /** Даёт ли источник боеприпасы к станковым M2 и АГС. */
    protected boolean heavyGuns() {
        return false;
    }

    protected int agsCooldownTicks() {
        return 0;
    }

    protected int m2CooldownTicks() {
        return 0;
    }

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

    /** Значок ресурса, которым платят здесь (Squad: патроны — красная фишка, стройка — молоток). */
    protected WarfareIcon costIcon() {
        return WarfareIcon.AMMO;
    }

    /** Почему нельзя (красным в центре): кулдаун; нехватка — красная цена и строка сбоку. */
    private Entry priced(Entry e, int cost, int cd) {
        int m = materials();
        Entry out = e.cost(Component.literal(Integer.toString(cost)), costIcon());
        if (cd > 0) return out.reason(Component.translatable("pwp_ui_game.radial.cooldown", (cd + 19) / 20));
        if (m < cost)
            return out.warn(true)
                    .description(Component.translatable(
                            costIcon() == WarfareIcon.HAMMER
                                    ? "pwp_ui_game.radial.need_build"
                                    : "pwp_ui_game.radial.need_ammo",
                            cost - m));
        return out;
    }

    private Entry gun(String item, WarfareIcon icon, int sector, int cost, int cd) {
        return priced(
                Entry.of(Component.translatable("gui.pwpwarfare.radial.item." + item), icon, () -> request(sector)),
                cost,
                cd);
    }

    @Override
    protected List<Entry> entries() {
        // источник исчез — закрыть (как раньше), пункты этого кадра всё равно отдать: пустой список радиалка не рисует
        if (!refresh()) onClose();
        // цена по роли (как на сервере, FobSupply.roleCost); меньше — пополнение частичное
        int cost = com.pigeostudios.pwp.warfare.build.FobSupply.roleCost(ClientData.myCurrentKit);
        Component resupplyLabel = Component.translatable("gui.pwpwarfare.radial.item.resupply");
        // без кулдауна (как в Squad): цену задаёт роль, при нехватке — частичное пополнение
        Entry resupply = priced(Entry.of(resupplyLabel, WarfareIcon.CRATE, () -> request(SECTOR_AMMO)), cost, 0);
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
        out.add(gun("mortar", WarfareIcon.MORTAR, SECTOR_MORTAR, MORTAR_COST, mortarCooldownTicks()));
        out.add(gun("tow", WarfareIcon.ATGM, SECTOR_TOW, TOW_COST, towCooldownTicks()));
        if (heavyGuns()) {
            if (!com.pigeostudios.pwp.warfare.server.FcpEmplacements.available()) {
                out.add(gun("m2", WarfareIcon.M2, SECTOR_M2, M2_COST, m2CooldownTicks()));
                out.add(gun("ags", WarfareIcon.AGS, SECTOR_AGS, AGS_COST, agsCooldownTicks()));
            } else {
                int fcpCost = com.pigeostudios.pwp.warfare.network.PacketRequestAmmo.FCP_AMMO_COST;
                out.add(gun("fcp_ags_ammo", WarfareIcon.AGS, SECTOR_FCP_AGS_AMMO, fcpCost, 0));
                out.add(gun("fcp_mg_ammo", WarfareIcon.M2, SECTOR_FCP_MG_AMMO, fcpCost, 0));
            }
        }
        return out;
    }
}
