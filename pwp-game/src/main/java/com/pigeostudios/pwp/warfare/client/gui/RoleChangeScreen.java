package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.build.FobSupply;
import com.pigeostudios.pwp.warfare.build.RoleSource;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.client.gui.ui.CardGridScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.network.KitReasonText;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketOpenPlayerKitMenu;
import com.pigeostudios.pwp.warfare.network.PacketRequestKitMenu;
import com.pigeostudios.pwp.warfare.server.RoleChangeService;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Смена роли живым (как в Squad) — у ФОБа, ящика боеприпасов или техники: карточки ролей команды, у каждой — цена
 * полной роли в боеприпасах (сервер возьмёт разницу с остатком снаряжения, дешевле — вернёт). Недоступные — с причиной;
 * у прочей техники — только экипаж. Список — ответ {@code PacketRequestKitMenu}, решение — {@link RoleChangeService}.
 */
@OnlyIn(Dist.CLIENT)
public class RoleChangeScreen extends CardGridScreen {
    private final RoleSource.Kind source;
    private final boolean paid;

    /** @param paid источник платит боеприпасами (ФОБ, ящик, машина с запасом) — на карточках цена роли */
    public RoleChangeScreen(RoleSource.Kind source, boolean paid) {
        super(Component.translatable("gui.pwpwarfare.role_change.title"));
        this.source = source;
        this.paid = paid;
    }

    @Override
    protected void init() {
        super.init();
        PacketHandler.INSTANCE.sendToServer(new PacketRequestKitMenu());
    }

    @Override
    protected WarfareIcon titleIcon() {
        return WarfareIcon.PERSON;
    }

    @Override
    protected boolean loading() {
        return ClientData.availableKits.isEmpty();
    }

    @Override
    protected List<Card> cards() {
        List<Card> out = new ArrayList<>();
        for (PacketOpenPlayerKitMenu.KitDTO k : ClientData.availableKits) {
            if ("Unassigned".equals(k.name)) continue;
            Component sub = paid
                    ? Component.translatable("gui.pwpwarfare.role_change.cost", FobSupply.roleCost(k.name))
                    : Component.translatable("gui.pwpwarfare.role_change.free");
            Card c = Card.of(k.name, Component.literal(DeployData.getDisplayName(k.name)), () -> pick(k.name))
                    .subtitle(sub)
                    .icon(WarfareIcon.PERSON)
                    .selected(k.name.equals(ClientData.myCurrentKit));
            if (!RoleSource.allows(source, k.name)) {
                c = c.disabled(Component.translatable("pwpwarfare.msg.role.crew_only"));
            } else if (!k.available) {
                c = c.disabled(KitReasonText.of(k.reason));
            }
            out.add(c);
        }
        return out;
    }

    private void pick(String kit) {
        PacketHandler.INSTANCE.sendToServer(new RoleChangeService.Change(kit));
        onClose();
    }
}
