package com.pwp.coreclient.social;

import com.pwp.coreclient.gui.screens.tabs.HomeTabRenderer;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Правая колонка «Главной» лобби ({@code docs/SOCIAL_PLAN.md} §1.8): блок «Пати» (состав коротко, код или призыв
 * позвать друзей, входящее приглашение) над прежней карточкой ({@code LobbyProgressPanel}). Клик по блоку — экран
 * «Пати». Слот у {@link HomeTabRenderer} один, поэтому это составной слот: сверху пати, ниже — вложенный.
 */
@OnlyIn(Dist.CLIENT)
public final class PartyHomeSlot implements HomeTabRenderer.SideSlot {
    private final HomeTabRenderer.SideSlot below;
    private final InfoBlock block;
    private Rect partyR = Rect.of(0, 0, 0, 0);
    private Rect belowR = Rect.of(0, 0, 0, 0);
    private boolean asked;

    public PartyHomeSlot(HomeTabRenderer.SideSlot below) {
        this.below = below;
        this.block = new InfoBlock(PartyHomeSlot::title, PartyHomeSlot::rows);
    }

    private static Component title() {
        ClientParty.State s = ClientParty.state();
        return s.inParty()
                ? Component.translatable("pwp_core.party.mine", s.members().size(), s.max())
                : Component.translatable("pwp_core.party.title");
    }

    private static List<InfoBlock.Row> rows() {
        ClientParty.State s = ClientParty.state();
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (s.hasInvite()) {
            rows.add(InfoBlock.Row.accent(
                    Component.translatable("pwp_core.party.home.invite"), Component.literal(s.inviteFrom())));
        }
        if (s.inParty()) {
            rows.add(InfoBlock.Row.accent(
                    Component.translatable("pwp_core.party.code_label"), Component.literal(s.code())));
            StringBuilder names = new StringBuilder();
            for (ClientParty.Member m : s.members()) {
                if (names.length() > 0) names.append(", ");
                names.append(m.name());
            }
            rows.add(InfoBlock.Row.text(Component.literal(names.toString())));
            if (s.queue() > 0) rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.party.queue", s.queue())));
        } else {
            rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.party.home.cta")));
        }
        return rows;
    }

    private static boolean shown() {
        return ClientParty.state().lobby();
    }

    private int partyHeight(int w) {
        return shown() ? block.measure(w) : 0;
    }

    @Override
    public int height(int w) {
        int p = partyHeight(w);
        int b = below == null ? 0 : below.height(w);
        return p + (p > 0 && b > 0 ? Spacing.SM : 0) + b;
    }

    @Override
    public int minHeight(int w) {
        int p = partyHeight(w);
        int b = below == null ? 0 : below.minHeight(w);
        return p > 0 ? p : b;
    }

    @Override
    public void render(GuiGraphics g, Rect r, int mx, int my, float fade) {
        if (!asked) {
            asked = true;
            ClientParty.request();
        }
        int p = Math.min(partyHeight(r.w()), r.h());
        partyR = Rect.of(r.x(), r.y(), r.w(), p);
        int gap = p > 0 ? Spacing.SM : 0;
        belowR = Rect.of(r.x(), r.y() + p + gap, r.w(), Math.max(0, r.h() - p - gap));
        if (p > 0) {
            block.setBounds(partyR);
            block.setAppearance(fade, 0, 0);
            g.enableScissor(partyR.x(), partyR.y(), partyR.right(), partyR.bottom());
            block.render(g, mx, my, 0F);
            if (partyR.contains(mx, my)) {
                g.fill(partyR.x(), partyR.y(), partyR.right(), partyR.bottom(), PWPTheme.Colors.ACCENT_GLOW);
            }
            g.disableScissor();
        }
        if (below != null && belowR.h() >= below.minHeight(r.w())) below.render(g, belowR, mx, my, fade);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && partyR.h() > 0 && partyR.contains(mx, my)) {
            PWPPartyScreen.open();
            return true;
        }
        if (below != null && belowR.h() > 0 && belowR.contains(mx, my)) return below.mouseClicked(mx, my, button);
        return false;
    }
}
