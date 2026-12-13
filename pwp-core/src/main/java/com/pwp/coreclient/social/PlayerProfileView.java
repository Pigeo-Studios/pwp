package com.pwp.coreclient.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.progress.RoleRank;
import com.pwp.api.social.Avatar;
import com.pwp.api.social.TagStyle;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIStatus;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.cosmetics.client.CosmeticBadges;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/**
 * Профиль игрока в «Сообществе» (волна 3): аватарка ({@link Avatar} — нашивка или нейтральный значок: вне боя роли
 * нет), ник, тег и имя клана, «✓ проверен», титул, уровень, «где сейчас» (если знаем по друзьям/клану), главные
 * цифры и ранги ролей. Данные — публичный вид core ({@code playerProfile}); ничего сверх него.
 */
final class PlayerProfileView {
    private PlayerProfileView() {}

    static final int AVATAR = 32;
    static final int MAX_RANKS = 5;

    static void render(GuiGraphics g, Font font, Rect in, JsonObject o, UIStatus.Kind status, Component where) {
        JsonObject p = o.getAsJsonObject("profile");
        JsonObject player =
                p.has("player") && p.get("player").isJsonObject() ? p.getAsJsonObject("player") : new JsonObject();
        JsonObject clan = o.has("clan") && o.get("clan").isJsonObject() ? o.getAsJsonObject("clan") : null;
        g.enableScissor(in.x(), in.y(), in.right(), in.bottom());
        int x = in.x(), y = in.y();
        // аватарка
        Avatar avatar = Avatar.choose(str(p, "patch"), "", false, false);
        if (avatar.kind() == Avatar.Kind.PATCH) CosmeticBadges.patch(g, avatar.id(), x, y, AVATAR);
        else UIDraw.icon(g, UIIcon.PROFILE, x, y, AVATAR, PWPTheme.Text.MUTED);
        int tx = x + AVATAR + PWPTheme.Spacing.SM;
        int tw = in.right() - tx;
        // ник крупно, если влезает
        String nick = str(player, "nickname");
        if (font.width(nick) * 2 <= tw) {
            g.pose().pushPose();
            g.pose().translate(tx, y, 0);
            g.pose().scale(2F, 2F, 1F);
            g.drawString(font, nick, 0, 0, PWPTheme.Text.HEADING, true);
            g.pose().popPose();
        } else
            UIDraw.text(
                    g, font, UIDraw.ellipsize(font, Component.literal(nick), tw), tx, y, PWPTheme.Text.HEADING, true);
        int ly = y + 20;
        // тег (живой, как на экранах клана) и имя клана
        int cx = tx;
        if (clan != null && !str(clan, "tag").isEmpty()) {
            TagStyle style = TagStyle.parse(str(clan, "style"), num(clan, "color"));
            cx += CosmeticBadges.drawTag(g, font, style, str(clan, "tag"), cx, ly, 1, false) + 4;
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.literal(str(clan, "name")), Math.max(10, in.right() - cx)),
                    cx,
                    ly,
                    PWPTheme.Text.CAPTION,
                    false);
            ly += font.lineHeight + 2;
        }
        // уровень · проверен · титул
        Component line = Component.translatable("pwp_core.profile.level", Math.max(1, num(p, "level")));
        if (p.has("verified") && p.get("verified").getAsBoolean())
            line = line.copy()
                    .append(Component.translatable("pwp_core.profile.verified")
                            .withStyle(s -> s.withColor(Colors.SUCCESS_LIGHT & 0xFFFFFF)));
        if (!str(p, "title").isEmpty())
            line = line.copy().append("  ").append(CosmeticBadges.title(str(p, "title"), str(p, "titleName")));
        UIDraw.text(g, font, UIDraw.ellipsize(font, line, tw), tx, ly, PWPTheme.Text.BODY, false);
        ly += font.lineHeight + 2;
        // где сейчас — только если знаем (друг, соклановец, пати)
        if (status != null && where != null) {
            UIStatus.dot(g, status, tx, ly + 1);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, where, tw - UIStatus.DOT - 4),
                    tx + UIStatus.DOT + 4,
                    ly,
                    PWPTheme.Text.MUTED,
                    false);
            ly += font.lineHeight + 2;
        }
        y = Math.max(y + AVATAR, ly) + PWPTheme.Spacing.SM;
        // приватность профиля (core Privacy.PROFILE): цифры и ранги открыты не всем — вместо них одна строка
        if (p.has("hidden")
                && p.get("hidden").isJsonPrimitive()
                && p.get("hidden").getAsBoolean()) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable("pwp_core.profile.hidden"), in.w()),
                    in.x(),
                    y,
                    PWPTheme.Text.MUTED,
                    false);
            g.disableScissor();
            return;
        }
        // главные цифры: две колонки
        JsonObject st = p.has("stats") && p.get("stats").isJsonObject() ? p.getAsJsonObject("stats") : new JsonObject();
        int kills = num(st, "kills"), deaths = num(st, "deaths");
        String[][] cells = {
            {"kd", String.format("%.2f", deaths > 0 ? kills / (double) deaths : (double) kills)},
            {"kills", String.valueOf(kills)},
            {"played", String.valueOf(num(st, "matchesPlayed"))},
            {"wins", String.valueOf(num(st, "wins"))},
            {"revives", String.valueOf(num(st, "revives"))},
            {"playtime", String.valueOf(num(st, "playtimeSeconds") / 3600)}
        };
        int colW = in.w() / 2;
        for (int i = 0; i < cells.length; i++) {
            int cxx = in.x() + (i % 2) * colW;
            int cy = y + (i / 2) * (font.lineHeight + 3);
            Component label = Component.translatable("pwp_core.profile.stat." + cells[i][0]);
            String value = cells[i][0].equals("playtime")
                    ? Component.translatable("pwp_core.profile.hours", cells[i][1])
                            .getString()
                    : cells[i][1];
            UIDraw.text(g, font, label, cxx, cy, PWPTheme.Text.CAPTION, false);
            int vw = font.width(value);
            g.drawString(font, value, cxx + colW - PWPTheme.Spacing.SM - vw, cy, PWPTheme.Text.ACCENT, false);
        }
        y += (cells.length + 1) / 2 * (font.lineHeight + 3) + PWPTheme.Spacing.SM;
        // ранги ролей: лучшие по времени, со значком «ранг» от RoleRank.BADGE_FROM
        List<Map.Entry<String, Long>> ranks = ranks(p);
        if (!ranks.isEmpty()) {
            UIDraw.text(
                    g, font, Component.translatable("pwp_core.profile.ranks"), in.x(), y, PWPTheme.Text.MUTED, false);
            y += font.lineHeight + 2;
            for (Map.Entry<String, Long> e : ranks) {
                long secs = e.getValue();
                Component role = Component.translatableWithFallback("gui.pwpwarfare.kit." + e.getKey(), e.getKey());
                Component row = role.copy()
                        .append(" · ")
                        .append(Component.translatable("pwp_cosmetics.ranks.value", RoleRank.level(secs), secs / 3600));
                UIDraw.text(g, font, UIDraw.ellipsize(font, row, in.w()), in.x(), y, PWPTheme.Text.BODY, false);
                y += font.lineHeight + 1;
            }
        }
        g.disableScissor();
    }

    static List<Map.Entry<String, Long>> ranks(JsonObject p) {
        List<Map.Entry<String, Long>> out = new ArrayList<>();
        if (!p.has("roleTime") || !p.get("roleTime").isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> e : p.getAsJsonObject("roleTime").entrySet()) {
            if (!e.getValue().isJsonPrimitive()) continue;
            long secs = e.getValue().getAsLong();
            if (RoleRank.level(secs) >= RoleRank.BADGE_FROM) out.add(Map.entry(e.getKey(), secs));
        }
        out.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        return out.size() > MAX_RANKS ? out.subList(0, MAX_RANKS) : out;
    }

    static String str(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    static int num(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        if (e == null || !e.isJsonPrimitive()) return 0;
        try {
            return (int) Math.min(Integer.MAX_VALUE, e.getAsLong());
        } catch (NumberFormatException ex) {
            return 0; // заведомо битое значение: ноль
        }
    }
}
