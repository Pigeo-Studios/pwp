package com.pigeostudios.pwp.warfare.client.hud;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.MarkerClientCache;
import com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.hud.WorldMarks;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.hud.ScreenProjection;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3f;

/**
 * Метки в мире (как в Squad): приказы своего отряда (движение / атака / оборона / стройка, звенья), метки карты
 * команды и отряда, замеченные враги — значок над точкой и расстояние. Раньше это было видно только на карте и ленте
 * компаса. Что и насколько ярко — {@link WorldMarks}. Рисуется под HUD (после виньетки), гейт — {@link WHud#hudVisible}.
 */
@OnlyIn(Dist.CLIENT)
@Mod.EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT)
public final class WorldMarkersHud {
    private WorldMarkersHud() {}

    private static final ScreenProjection PROJ = new ScreenProjection();
    private static final int ICON = 12;
    /** Подъём значка над блоком метки. */
    private static final double LIFT = 1.5;

    private static final ResourceLocation[] ORDER = {
        tex("marker_move"), tex("marker_attack"), tex("marker_defend"), tex("marker_build")
    };

    private static ResourceLocation tex(String name) {
        return new ResourceLocation("pwpwarfare", "textures/gui/map_icons/" + name + ".png");
    }

    @SubscribeEvent
    public static void onOverlay(RenderGuiOverlayEvent.Post e) {
        if (e.getOverlay() != VanillaGuiOverlay.VIGNETTE.type()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.options.hideGui || !WHud.hudVisible()) return;
        GuiGraphics g = e.getGuiGraphics();
        Font font = PWPTheme.Fonts.display();
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 cp = cam.getPosition();
        Vector3f look = cam.getLookVector();
        Vector3f up = cam.getUpVector();
        int w = mc.getWindow().getGuiScaledWidth();
        int h = mc.getWindow().getGuiScaledHeight();
        double fov = mc.options.fov().get();

        // приказы своего отряда (лидер и звенья — как на карте)
        WarfareWorldData.Squad squad = mySquad(mc);
        if (squad != null) {
            order(g, font, squad.marker, ORDER, cp, look, up, fov, w, h);
            order(g, font, squad.bravoMarker, suffixed("_bravo"), cp, look, up, fov, w, h);
            order(g, font, squad.charlieMarker, suffixed("_charlie"), cp, look, up, fov, w, h);
        }
        // метки карты: команда/отряд и замеченные враги
        long now = mc.level.getGameTime();
        for (var m : MarkerClientCache.getAll()) {
            WorldMarks.Kind kind = "enemy".equals(m.team) ? WorldMarks.Kind.ENEMY : WorldMarks.Kind.FRIENDLY;
            draw(
                    g,
                    font,
                    SquadMapRenderer.markerIcon(m.iconType, m.team),
                    kind,
                    m.getAlpha(now),
                    m.pos.getX() + 0.5,
                    m.pos.getY() + LIFT,
                    m.pos.getZ() + 0.5,
                    cp,
                    look,
                    up,
                    fov,
                    w,
                    h);
        }
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
    }

    private static ResourceLocation[] suffixed(String s) {
        return new ResourceLocation[] {
            tex("marker_move" + s), tex("marker_attack" + s), tex("marker_defend" + s), tex("marker_build" + s)
        };
    }

    private static WarfareWorldData.Squad mySquad(Minecraft mc) {
        String me = mc.player.getScoreboardName();
        for (var s : ClientData.clientSquads) {
            if (s.members.contains(me)) return s;
        }
        return null;
    }

    private static void order(
            GuiGraphics g,
            Font font,
            WarfareWorldData.SquadMarker m,
            ResourceLocation[] icons,
            Vec3 cp,
            Vector3f look,
            Vector3f up,
            double fov,
            int w,
            int h) {
        // тип 6 — «снять метку» (как на карте)
        if (m == null || m.type == 6) return;
        ResourceLocation icon = icons[Math.max(0, Math.min(icons.length - 1, m.type))];
        draw(g, font, icon, WorldMarks.Kind.ORDER, 1F, m.x + 0.5, m.y + LIFT, m.z + 0.5, cp, look, up, fov, w, h);
    }

    private static void draw(
            GuiGraphics g,
            Font font,
            ResourceLocation icon,
            WorldMarks.Kind kind,
            float age,
            double x,
            double y,
            double z,
            Vec3 cp,
            Vector3f look,
            Vector3f up,
            double fov,
            int w,
            int h) {
        double dx = x - cp.x, dy = y - cp.y, dz = z - cp.z;
        double dist = Math.sqrt(dx * dx + dz * dz);
        float a = WorldMarks.alpha(kind, dist, age);
        if (a <= 0.02F) return;
        if (!PROJ.project(dx, dy, dz, look.x(), look.y(), look.z(), up.x(), up.y(), up.z(), fov, w, h)) return;
        int sx = PROJ.x, sy = PROJ.y;
        RenderSystem.enableBlend();
        RenderSystem.setShaderColor(1F, 1F, 1F, a);
        g.blit(icon, sx - ICON / 2, sy - ICON / 2, 0, 0, ICON, ICON, ICON, ICON);
        RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
        String d = (int) Math.round(dist) + "m";
        int tw = font.width(d);
        int color = ((int) (a * 255) << 24) | (kind == WorldMarks.Kind.ENEMY ? 0xFF6060 : 0xFFFFFF);
        g.drawString(font, d, sx - tw / 2, sy + ICON / 2 + 1, color, true);
    }
}
