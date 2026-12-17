package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.hud.HudDraw;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.hud.HudTheme;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Карточка запроса «как в Squad» (UI-32/UI-39, этап 1.2; кадр {@code C_0056_request_popup.jpg}): «✓ клавиша  ✗ клавиша»,
 * что просят, кто просит — одна карточка слева в середине (левый стек от якоря {@link HudZones#midLeftAnchor()}), остальные
 * запросы ждут. Сейчас в неё идут запрос артиллерии командиру и голосование за командира лидерам — те же данные, что у
 * плашек {@link SideHud} ({@link SideHud.Model}); рисует общий компонент {@link HudPrompt#request}. Своих систем
 * уведомлений нет.
 *
 * <p>Очередь ({@link com.pigeostudios.pwp.warfare.hud.RequestQueue}): арта → приглашение в отряд → голосование за
 * командира → «готовы». Клавиши — общие PageUp/PageDown ({@code ART_CONFIRM/DENY}, решение владельца №5), отвечают
 * верхней карточке ({@link com.pigeostudios.pwp.warfare.client.ClientRequests}).
 */
@OnlyIn(Dist.CLIENT)
public final class RequestCardHud {
    private static final String K = "gui.pwpwarfare.hudv2.request.";

    private RequestCardHud() {}

    /**
     * Нарисовать карточку по данным боковых стеков {@code m} (наполняет {@link SideHud#fromClient}).
     *
     * @return прямоугольник карточки (нулевой — запросов нет или места нет)
     */
    public static Rect render(GuiGraphics g, Font font, HudZones z, SideHud.Model m) {
        Component title;
        Component sub;
        // все запросы — общими PageUp/PageDown, карточка — верх очереди ClientRequests (тот же порядок, что у клавиш)
        Component yes = KeyNames.of(ModKeyBindings.ART_CONFIRM_KEY);
        Component no = KeyNames.of(ModKeyBindings.ART_DENY_KEY);
        var mc = net.minecraft.client.Minecraft.getInstance();
        var top = com.pigeostudios.pwp.warfare.client.ClientRequests.top(mc);
        var invite = com.pigeostudios.pwp.warfare.client.ClientSquadInvite.pending();
        if (top == null) {
            // своё выдвижение в командиры — справка без клавиш ответа (раньше показывалась так же)
            if (!m.cmd || !m.cmdSelf) return Rect.of(0, 0, 0, 0);
            top = com.pigeostudios.pwp.warfare.hud.RequestQueue.Kind.CMD_VOTE;
        }
        switch (top) {
            case ART -> {
                title = m.artKind == com.pigeostudios.pwp.warfare.match.SupportRequests.Kind.ARTILLERY
                        ? Component.translatable(K + "art")
                        : Component.translatable(K + "support", Component.translatable(m.artKind.langKey()));
                sub = Component.translatable(K + "art_sub", m.artFrom, m.artX, m.artZ);
            }
            case INVITE -> {
                if (invite == null) return Rect.of(0, 0, 0, 0);
                title = Component.translatable("pwp_ui_game.request.invite", invite.squadName());
                sub = Component.translatable("pwp_ui_game.request.invite_sub", invite.inviter(), invite.secondsLeft());
            }
            case DUEL -> {
                var duel = com.pigeostudios.pwp.warfare.client.ClientDuel.pending();
                if (duel == null) return Rect.of(0, 0, 0, 0);
                title = duelTitle(duel);
                sub = duelSub(duel);
            }
            case CMD_VOTE -> {
                title = Component.translatable(K + "cmd", m.cmdCandidate);
                sub = m.cmdSelf
                        ? Component.translatable(K + "cmd_self")
                        : Component.translatable(K + "cmd_sub", m.cmdRows.yes(), m.cmdRows.size());
            }
            default -> {
                title = Component.translatable("pwp_ui_game.request.ready");
                sub = Component.translatable("pwp_ui_game.request.ready_sub", m.voteSeconds);
            }
        }
        return draw(g, font, z, z.left(), title, sub, yes, no);
    }

    /** Заголовок карточки приглашения на дуэль: «Ник зовёт на дуэль · Комната». */
    public static Component duelTitle(com.pigeostudios.pwp.warfare.client.ClientDuel.Pending d) {
        return Component.translatable("gui.pwpwarfare.duel.request", d.from(), d.roomName());
    }

    /** Под заголовком: твоя роль против роли хозяина, до скольких побед, секунды на ответ. */
    public static Component duelSub(com.pigeostudios.pwp.warfare.client.ClientDuel.Pending d) {
        return Component.translatable(
                "gui.pwpwarfare.duel.request_sub",
                com.pigeostudios.pwp.warfare.network.KitAccess.displayName(d.kitB()),
                com.pigeostudios.pwp.warfare.network.KitAccess.displayName(d.kitA()),
                d.wins(),
                d.secondsLeft());
    }

    /** Карточка в стеке {@code st} (слева в середине: от якоря средней группы). */
    public static Rect draw(
            GuiGraphics g,
            Font font,
            HudZones z,
            HudZones.Stack st,
            Component title,
            Component sub,
            Component yes,
            Component no) {
        float s = z.scale();
        int maxW = (int) Math.floor(st.area().w() / s);
        int w = Math.min(HudTheme.REQUEST_W, maxW);
        // ниже ширины двух клавиш с отметками карточка не читается — не рисуем
        int keysW =
                9 + 2 + HudPrompt.keyWidth(font, yes) + 2 * HudTheme.PROMPT_GAP + 7 + 2 + HudPrompt.keyWidth(font, no);
        if (w < keysW + 2 * HudTheme.REQUEST_PAD) return Rect.of(0, 0, 0, 0);
        st.advanceTo(z.midLeftAnchor());
        int h = HudPrompt.requestHeight(font, sub);
        int y = st.next(z.u(h));
        if (y == HudZones.Stack.NONE) return Rect.of(0, 0, 0, 0);
        Rect r = Rect.of(st.area().x(), y, Math.round(w * s), z.u(h));
        if (UIAudit.ON) UIAudit.box(g, LayoutAudit.Kind.CONTAINER, r.x(), r.y(), r.w(), r.h());
        HudDraw.begin(g, r.x(), r.y(), s);
        HudPrompt.request(g, font, 0, 0, w, title, sub, yes, no, 1F);
        HudDraw.end(g);
        return r;
    }
}
