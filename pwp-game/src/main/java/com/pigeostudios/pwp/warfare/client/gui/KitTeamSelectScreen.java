package com.pigeostudios.pwp.warfare.client.gui;

import com.pigeostudios.pwp.warfare.client.gui.ui.CardGridScreen;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Админ: выбор команды для редактирования китов (BLUE / RED → KitListScreen). */
public class KitTeamSelectScreen extends CardGridScreen {
    public KitTeamSelectScreen() {
        this(null);
    }

    /** {@code parent} — куда вернуть Esc («Меню PWP»); {@code null} — в игру. */
    public KitTeamSelectScreen(Screen parent) {
        super(Component.translatable("gui.pwpwarfare.kit_team_select.title"), parent);
    }

    @Override
    protected WarfareIcon titleIcon() {
        return WarfareIcon.TEAM;
    }

    @Override
    protected int maxCols() {
        return 2;
    }

    @Override
    protected List<Card> cards() {
        return List.of(
                Card.of(
                                "BLUE",
                                Component.translatable("gui.pwpwarfare.kit_team_select.blue"),
                                () -> Minecraft.getInstance().setScreen(new KitListScreen("BLUE", this)))
                        .icon(WarfareIcon.SHIELD)
                        .accent(WTheme.TEAM_BLUE),
                Card.of(
                                "RED",
                                Component.translatable("gui.pwpwarfare.kit_team_select.red"),
                                () -> Minecraft.getInstance().setScreen(new KitListScreen("RED", this)))
                        .icon(WarfareIcon.TARGET)
                        .accent(WTheme.TEAM_RED));
    }
}
