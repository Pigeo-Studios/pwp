package com.pigeostudios.pwp.warfare.client;

import com.pigeostudios.pwp.warfare.client.gui.deploy.TeamRoster;
import com.pigeostudios.pwp.warfare.client.gui.map.MapLayers;
import com.pigeostudios.pwp.warfare.match.DeployGuide;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.hub.HubBento;
import com.pwp.coreclient.hub.HubTile;
import com.pwp.coreclient.hub.PwpHub;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Оформление плиток warfare в «Меню PWP»: деплой — большая плитка «сейчас» с флагом своей фракции и строкой «что
 * делать» (убит/ранен/шаг {@link DeployGuide}), карта — снимок карты матча, дивизии — флаги сторон «против». Про врага
 * здесь только его фракция (её видят все при голосовании), ни тикетов, ни состава.
 */
@OnlyIn(Dist.CLIENT)
final class WarfareHubTiles {
    private static final Map<ResourceLocation, Boolean> EXISTS = new HashMap<>();

    private WarfareHubTiles() {}

    static void register() {
        PwpHub.tile("deploy")
                .size(HubBento.Size.WIDE)
                .hero(WarfareHubTiles::deployScore)
                .live(WarfareHubTiles::deployLine)
                .cover((g, r, h, a, px, py) -> flagCover(g, r, myFaction(), UIIcon.DIRECT_COMBAT, h, a, px, py));
        PwpHub.tile("map")
                .size(HubBento.Size.WIDE)
                .live(() -> MatchNames.mapAndMode(ClientData.currentMapImage, ClientData.gameMode))
                .cover(WarfareHubTiles::mapCover);
        PwpHub.tile("divisions").cover(WarfareHubTiles::versusCover);
        // стрельбище лобби: где ты сейчас (пехота / танкодром), иначе — описание карточки
        PwpHub.tile("lobby_range").size(HubBento.Size.WIDE).live(() -> {
            var p = net.minecraft.client.Minecraft.getInstance().player;
            if (p == null) return null;
            if (com.pigeostudios.pwp.warfare.training.LobbyRange.inTankZone(p.getX(), p.getZ()))
                return Component.translatable("gui.pwpwarfare.lobby_range.live.tanks");
            if (com.pigeostudios.pwp.warfare.training.LobbyRange.atRange(p.getX(), p.getZ()))
                return Component.translatable("gui.pwpwarfare.lobby_range.live.infantry");
            return null;
        });
        PwpHub.tile("duels").live(WarfareHubTiles::duelsLine);
    }

    /** Плитка «Дуэли»: живое приглашение, бой, иначе — описание. */
    private static Component duelsLine() {
        var inv = com.pigeostudios.pwp.warfare.client.ClientDuel.pending();
        if (inv != null) return Component.translatable("gui.pwpwarfare.duel.live.invite", inv.from());
        var p = Minecraft.getInstance().player;
        if (p != null && com.pigeostudios.pwp.warfare.training.LobbyRange.duelRoomAt(p.getX(), p.getZ()) >= 0)
            return Component.translatable("gui.pwpwarfare.duel.live.fight");
        return null;
    }

    /** Мёртвому и раненому деплой важнее всего; живому без снаряжения — важен; в бою — просто главный. */
    private static int deployScore() {
        var p = Minecraft.getInstance().player;
        if (p == null) return 0;
        if (p.isDeadOrDying() || ClientData.DOWNED_PLAYERS.contains(p.getId())) return 100;
        return ClientStaging.isEquipped() ? 30 : 70;
    }

    private static Component deployLine() {
        var p = Minecraft.getInstance().player;
        if (p == null) return null;
        if (p.isDeadOrDying()) return Component.translatable("gui.pwpwarfare.hub.deploy.dead");
        if (ClientData.DOWNED_PLAYERS.contains(p.getId()))
            return Component.translatable("gui.pwpwarfare.hub.deploy.downed");
        boolean staging = ClientStaging.isWaiting() || ClientStaging.isCountdown();
        DeployGuide.Step step = DeployGuide.next(
                ClientStaging.hasTeam(),
                ClientStaging.mySquad() != null,
                ClientStaging.hasKit(),
                ClientStaging.isEquipped(),
                ClientSafetyState.inMainZone,
                staging);
        String key = "gui.pwpwarfare.hub.deploy." + step.name().toLowerCase(java.util.Locale.ROOT);
        return step == DeployGuide.Step.WAIT_START
                ? Component.translatable(key, ClientStaging.mmss(ClientStaging.secondsLeft()))
                : Component.translatable(key);
    }

    private static String myFaction() {
        var p = Minecraft.getInstance().player;
        String t = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
        if (t.equalsIgnoreCase("Blue")) return ClientData.BLUE_FACTION;
        if (t.equalsIgnoreCase("Red")) return ClientData.RED_FACTION;
        return null;
    }

    private static String enemyFaction() {
        var p = Minecraft.getInstance().player;
        String t = p != null && p.getTeam() != null ? p.getTeam().getName() : "";
        if (t.equalsIgnoreCase("Blue")) return ClientData.RED_FACTION;
        if (t.equalsIgnoreCase("Red")) return ClientData.BLUE_FACTION;
        return null;
    }

    private static boolean exists(ResourceLocation id) {
        if (id == null) return false;
        return EXISTS.computeIfAbsent(
                id,
                k -> Minecraft.getInstance().getResourceManager().getResource(k).isPresent());
    }

    /** Флаг фракции во всю правую часть плитки, гаснущий к тексту; без флага — силуэт значка. */
    private static void flagCover(
            GuiGraphics g, Rect r, String faction, UIIcon fallback, float h, float a, float px, float py) {
        ResourceLocation flag = TeamRoster.flag(faction);
        if (!exists(flag)) {
            HubTile.iconCover(g, r, fallback, h, a, px, py);
            return;
        }
        int fh = Math.round(r.h() * (1.1F + 0.05F * h));
        int fw = fh * 64 / 36;
        int fx = r.right() - fw + fw / 6 + Math.round(px * 6F);
        int fy = r.y() + (r.h() - fh) / 2 + Math.round(py * 4F);
        UIDraw.image(g, flag, Rect.of(fx, fy, fw, fh), UIDraw.fade(0xFFFFFFFF, a * (0.55F + 0.2F * h)));
        // флаг уходит в подложку слева — текст читается
        UIDraw.gradientH(g, Rect.of(fx, r.y(), fw / 2, r.h()), UIDraw.fade(PWPTheme.Colors.SURFACE, a), 0x00000000);
        UIDraw.rect(g, Rect.of(r.x(), r.y(), Math.max(0, fx - r.x()), r.h()), UIDraw.fade(PWPTheme.Colors.SURFACE, a));
    }

    /** Карта матча (PNG карты) с лёгким приближением при наведении; без PNG — сетка квадратов. */
    private static void mapCover(GuiGraphics g, Rect r, float h, float a, float px, float py) {
        ResourceLocation tex = MapLayers.mapTexture();
        if (exists(tex)) {
            int side = Math.round(Math.max(r.w(), r.h()) * (1.15F + 0.1F * h));
            int x = r.x() + (r.w() - side) / 2 + Math.round(px * 8F);
            int y = r.y() + (r.h() - side) / 2 + Math.round(py * 6F);
            UIDraw.image(g, tex, Rect.of(x, y, side, side), UIDraw.fade(0xFFFFFFFF, a * (0.5F + 0.25F * h)));
        } else {
            int step = 16;
            int ox = Math.round(px * 6F);
            int oy = Math.round(py * 4F);
            int line = UIDraw.fade(0x1AEBCB35, a * (0.7F + 0.3F * h));
            for (int x = r.x() + Math.floorMod(ox, step); x < r.right(); x += step)
                UIDraw.vline(g, x, r.y(), r.bottom(), line);
            for (int y = r.y() + Math.floorMod(oy, step); y < r.bottom(); y += step)
                UIDraw.hline(g, r.x(), r.right(), y, line);
            HubTile.iconCover(g, r, UIIcon.MAP, h, a, px, py);
        }
    }

    /** Флаги сторон по краям и «VS» между ними; без фракций — щит. */
    private static void versusCover(GuiGraphics g, Rect r, float h, float a, float px, float py) {
        ResourceLocation mine = TeamRoster.flag(myFaction());
        ResourceLocation them = TeamRoster.flag(enemyFaction());
        if (!exists(mine) || !exists(them)) {
            HubTile.iconCover(g, r, UIIcon.SHIELD, h, a, px, py);
            return;
        }
        int fh = Math.max(10, r.h() / 3);
        int fw = fh * 64 / 36;
        int cy = r.y() + PWPTheme.Spacing.SM + Math.round(py * 2F);
        int spread = Math.round(2F * h);
        int right = r.right() - PWPTheme.Spacing.SM;
        var font = PWPTheme.Fonts.display();
        Component vs = Component.literal("VS");
        int vw = font.width(vs);
        int xThem = right - fw + spread;
        int xVs = xThem - PWPTheme.Spacing.XS - vw;
        int xMine = xVs - PWPTheme.Spacing.XS - fw - spread;
        UIDraw.image(g, mine, Rect.of(xMine, cy, fw, fh), UIDraw.fade(0xFFFFFFFF, a * 0.9F));
        UIDraw.image(g, them, Rect.of(xThem, cy, fw, fh), UIDraw.fade(0xFFFFFFFF, a * 0.9F));
        UIDraw.text(
                g, font, vs, xVs, cy + (fh - font.lineHeight) / 2 + 1, UIDraw.fade(PWPTheme.Colors.ACCENT, a), true);
    }
}
