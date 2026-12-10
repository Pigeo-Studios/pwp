package com.pigeostudios.pwp.warfare.client.gui.devtest;

import com.pigeostudios.pwp.warfare.client.ClientVehicleSeats;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pigeostudios.pwp.warfare.client.hud.ActionPromptHud;
import com.pigeostudios.pwp.warfare.client.hud.CapturePointTile;
import com.pigeostudios.pwp.warfare.client.hud.FobHud;
import com.pigeostudios.pwp.warfare.client.hud.RequestCardHud;
import com.pigeostudios.pwp.warfare.client.hud.SquadListHud;
import com.pigeostudios.pwp.warfare.client.hud.TopHud;
import com.pigeostudios.pwp.warfare.hud.CaptureBar;
import com.pigeostudios.pwp.warfare.hud.SquadListOrder;
import com.pwp.coreclient.gui.devtest.UiGallery;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.KeyNames;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.hud.Hud;
import com.pwp.coreclient.ui.hud.HudHotbar;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.hud.HudVitals;
import com.pwp.coreclient.ui.hud.HudZones;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Галерея этапа 1 HUD «как Squad» ({@code /pwpui}, флаг {@code HudV2} не нужен): каждый новый элемент на фикстуре и
 * всё вместе. Переключатели галереи: «длинные строки» (самые длинные ники, имя отряда и точки), «пусто» (отряд из одного
 * бойца, без запросов), «максимум строк» (полный отряд 9 бойцов в трёх звеньях, 8 мест в машине). Сеть не трогает.
 *
 * <ul>
 *   <li>{@code warfare.hud.v2.full} — всё сразу (как в бою: HP/БК, фишки ФОБа, запрос, точка, подсказка, список);
 *   <li>{@code warfare.hud.v2.squad_list}, {@code .point}, {@code .point.banner}, {@code .prompt}, {@code .vehicle}.
 * </ul>
 */
@OnlyIn(Dist.CLIENT)
public final class HudV2Fixtures {
    private HudV2Fixtures() {}

    public static void registerAll() {
        UiGallery.register("warfare.hud.v2.full", () -> new Preview(Kind.FULL));
        UiGallery.register("warfare.hud.v2.squad_list", () -> new Preview(Kind.SQUAD));
        UiGallery.register("warfare.hud.v2.point", () -> new Preview(Kind.POINT));
        UiGallery.register("warfare.hud.v2.point.banner", () -> new Preview(Kind.BANNER));
        UiGallery.register("warfare.hud.v2.prompt", () -> new Preview(Kind.PROMPT));
        UiGallery.register("warfare.hud.v2.vehicle", () -> new Preview(Kind.VEHICLE));
    }

    enum Kind {
        FULL,
        SQUAD,
        POINT,
        BANNER,
        PROMPT,
        VEHICLE
    }

    private static final String LONG_NICK = "VeryLongNickname";
    private static final String LONG_SQUAD = "Отряд зачистки высоты";
    private static final String LONG_POINT = "Высота 112 · Южный перевал";

    static final class Preview extends Screen {
        private final Kind kind;
        private final SquadListHud squad = new SquadListHud();
        private final CapturePointTile tile = new CapturePointTile();
        private final HudVitals vitals = new HudVitals();
        private final HudHotbar hotbar = new HudHotbar();
        private final SimpleContainer items = new SimpleContainer(9);
        private final TopHud top = new TopHud();
        private final TopHud.Model topModel = new TopHud.Model();

        Preview(Kind kind) {
            super(Component.literal("hud_v2"));
            this.kind = kind;
            items.setItem(0, new ItemStack(Items.IRON_SWORD));
            items.setItem(1, new ItemStack(Items.IRON_SHOVEL));
            items.setItem(2, new ItemStack(Items.SNOWBALL, 4));
            items.setItem(3, new ItemStack(Items.BREAD, 3));
            // компас — как в бою при HUD v2 (у нас сверху, решение №3), без тикетов и точки
            topModel.compass = true;
            topModel.yaw = 80F; // ≈ азимут 260, как кадр Squad A_0450_hud
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            // это HUD, а не экран: проверка с полем HUD (8 GUI-px), как живой HUD в UIAuditEvents.onHudPre
            com.pwp.coreclient.ui.UIAudit.hudFrame();
            g.fillGradient(0, 0, width, height, PWPTheme.Colors.SURFACE_LIGHT, PWPTheme.Colors.BACKGROUND);
            // раскладка HUD v2 без флага: низ-право над блоком оружия TaCZ
            HudZones z = HudZones.layout(width, height, Hud.zones(width, height).requestedScale(), true);
            z.beginFrame();
            var font = PWPTheme.Fonts.display();
            boolean all = kind == Kind.FULL;
            if (all) {
                // пара с A_0450_hud: компас сверху, хотбар снизу по центру, блок оружия TaCZ справа внизу
                top.render(g, font, z, topModel);
                hotbar.render(g, font, z, items, 1, 1F, 1F);
            }
            if (all || kind == Kind.SQUAD) gunHudStub(g, z);
            // как в бою при HUD v2: HP — низ-право (у Squad низ-лево целиком отдан списку отряда)
            if (all || kind == Kind.SQUAD) vitals.render(g, font, z, z.bottomRightStack(), 0.62F, 0.4F, -1F, 1F);
            if (all || kind == Kind.POINT || kind == Kind.BANNER) {
                CapturePointTile.Model pm = pointModel(kind == Kind.BANNER);
                tile.claim(font, z, z.right(), pm);
                tile.render(g, font, z, pm);
            }
            if (all) FobHud.chips(g, font, z, 1250, false, 40, true);
            if ((all || kind == Kind.PROMPT) && !UiGallery.emptyData()) {
                RequestCardHud.draw(
                        g,
                        font,
                        z,
                        z.left(),
                        Component.translatable("gui.pwpwarfare.hudv2.request.art"),
                        Component.translatable(
                                "gui.pwpwarfare.hudv2.request.art_sub", longs() ? LONG_NICK : "alasady381", -412, 1288),
                        KeyNames.of(ModKeyBindings.ART_CONFIRM_KEY),
                        KeyNames.of(ModKeyBindings.ART_DENY_KEY));
            }
            if (all || kind == Kind.PROMPT)
                ActionPromptHud.draw(g, font, z, promptModel(), Integer.MIN_VALUE, Integer.MIN_VALUE);
            if (kind == Kind.VEHICLE) vehicle(g, z);
            if (all || kind == Kind.SQUAD) {
                Component hint = KeyNames.of(Minecraft.getInstance().options.keyHotbarSlots[8]);
                squad.render(g, font, z, squadModel(), hint);
            }
        }

        /**
         * Заглушка блока оружия TaCZ ({@code GunHudOverlay} 1.2.0) той же геометрии ({@link HudZones#gunHud()}): силуэт
         * ствола 39×13 с {@code (w−117, h−44)}, черта, патроны ×1,5 с {@code (w−70, h−43)}, запас ×0,8. Текст — прямым
         * {@code drawString}, как у TaCZ (это чужой HUD, проверка размеров PWP его не меряет); место — контейнер для
         * проверки наложений.
         */
        private void gunHudStub(GuiGraphics g, HudZones z) {
            // чужой HUD: место и размеры задаёт TaCZ (вплотную к краю, запас ×0,8), проверка PWP его не меряет —
            // иначе OUT_OF_BOUNDS/TINY_TEXT на заглушке (аудит slot7); наложения с плашками PWP держит тест HudZones
            UIAudit.suspend(true);
            try {
                drawGunStub(g);
                // ряд магазинов PWP под блоком TaCZ: 22 из 30 в стволе, 5 полных и неполный в запасе
                com.pigeostudios.pwp.warfare.client.hud.MagazineHud.draw(
                        g, z, width, com.pigeostudios.pwp.warfare.hud.MagazineRow.of(22, 30, 165, 8), false);
            } finally {
                UIAudit.suspend(false);
            }
        }

        private void drawGunStub(GuiGraphics g) {
            int w = width, h = height;
            int gun = 0xFFB0B0B0;
            g.fill(w - 117, h - 40, w - 80, h - 36, gun); // ствол и ствольная коробка
            g.fill(w - 104, h - 36, w - 99, h - 31, gun); // магазин
            g.fill(w - 92, h - 36, w - 86, h - 33, gun); // рукоять
            g.fill(w - 75, h - 43, w - 74, h - 25, 0xFFFFFFFF); // черта TaCZ
            var font = Minecraft.getInstance().font;
            g.pose().pushPose();
            g.pose().scale(1.5F, 1.5F, 1F);
            g.drawString(font, "30", (int) ((w - 70) / 1.5F), (int) ((h - 43) / 1.5F), 0xFFFFFFFF, false);
            g.pose().popPose();
            g.pose().pushPose();
            g.pose().scale(0.8F, 0.8F, 1F);
            int ax = w - 68 + (int) (font.width("30") * 1.5F);
            g.drawString(font, "0180", (int) (ax / 0.8F), (int) ((h - 43) / 0.8F), 0xFFAAAAAA, false);
            g.pose().popPose();
        }

        private static boolean longs() {
            return UiGallery.longStrings();
        }

        private static SquadListHud.Model squadModel() {
            SquadListHud.Model m = new SquadListHud.Model();
            m.shown = true;
            m.number = 9;
            m.squadName = longs() ? LONG_SQUAD : "Backcap Defense";
            Object[][] rows = {
                {"Squad Leader", "DogePineapple", SquadListOrder.Group.LEAD, true, SquadListHud.STATE_NONE},
                {"Medic", "SargentSyco1", SquadListOrder.Group.SQUAD, false, SquadListHud.STATE_NONE},
                {"Rifleman", "zinobi", SquadListOrder.Group.SQUAD, false, SquadListHud.STATE_TALKING},
                {"Automatic Rifleman", "[DVS] ONSLAUGHT", SquadListOrder.Group.BRAVO, true, SquadListHud.STATE_NONE},
                {"Rifleman", "Sgt. Boris", SquadListOrder.Group.BRAVO, false, SquadListHud.STATE_DOWNED},
                {"Light Anti-Tank", "WarPig Jeff", SquadListOrder.Group.BRAVO, false, SquadListHud.STATE_NONE},
                {"Grenadier", "ooogah", SquadListOrder.Group.CHARLIE, true, SquadListHud.STATE_RADIO},
                {"Rifleman", "EŞREF TEK", SquadListOrder.Group.CHARLIE, false, SquadListHud.STATE_NONE},
                {"Marksman", "ChildLaborForce", SquadListOrder.Group.CHARLIE, false, SquadListHud.STATE_NONE}
            };
            int n = UiGallery.emptyData() ? 1 : UiGallery.maxRows() ? 9 : 6;
            for (int i = 0; i < n; i++) {
                SquadListHud.Row r = m.add();
                r.kit = (String) rows[i][0];
                r.name = longs() ? LONG_NICK + (i + 1) : (String) rows[i][1];
                r.group = (SquadListOrder.Group) rows[i][2];
                r.lead = (Boolean) rows[i][3];
                r.state = (Integer) rows[i][4];
                r.self = i == 1;
            }
            return m;
        }

        private static CapturePointTile.Model pointModel(boolean banner) {
            CapturePointTile.Model m = new CapturePointTile.Model();
            m.myTeam = CaptureBar.BLUE;
            m.blueFaction = "usa";
            m.redFaction = "russia";
            m.point = true;
            m.pointName = longs() ? LONG_POINT : "Деревня";
            // шевроны (|rate| — перевес): обычный — BLUE сбивает точку RED перевесом 4 (синяя убывает, ‹‹), пустой —
            // сбивает прогресс RED на нейтральной перевесом 1 (‹), длинный — BLUE укрепляет свою перевесом 7 (›››)
            m.owner = UiGallery.emptyData() ? CaptureBar.NEUTRAL : longs() ? CaptureBar.BLUE : CaptureBar.RED;
            m.capturingTeam = CaptureBar.BLUE;
            m.progress = 0.55F;
            m.rate = longs() ? 7 : UiGallery.emptyData() ? -1 : -4;
            if (banner) {
                m.note = true;
                m.noteTeam = CaptureBar.BLUE;
                m.notePoint = m.pointName;
                m.noteNeutralized = longs();
                m.noteAlpha = 1F;
            }
            return m;
        }

        private static ActionPromptHud.Model promptModel() {
            ActionPromptHud.Model m = new ActionPromptHud.Model();
            Minecraft mc = Minecraft.getInstance();
            m.title = Component.translatable(
                    "gui.pwpwarfare.hudv2.prompt.unbuilt",
                    Component.literal(longs() ? "Крупнокалиберный пулемёт М2" : "M2 Browning"));
            m.rows.add(HudPrompt.Row.of(
                    KeyNames.of(mc.options.keyUse), Component.translatable("gui.pwpwarfare.prompt.build")));
            m.rows.add(HudPrompt.Row.of(
                    KeyNames.of(mc.options.keyAttack), Component.translatable("gui.pwpwarfare.prompt.dismantle")));
            m.progress = UiGallery.emptyData() ? 0F : 0.62F;
            m.priority = ActionPromptHud.PRI_BUILD;
            return m;
        }

        private void vehicle(GuiGraphics g, HudZones z) {
            Minecraft mc = Minecraft.getInstance();
            var font = PWPTheme.Fonts.display();
            List<HudPrompt.Row> keys = new ArrayList<>();
            keys.add(
                    HudPrompt.Row.of(Component.literal("X"), Component.translatable("gui.pwpwarfare.hudv2.vkey.seat")));
            keys.add(HudPrompt.Row.of(
                    KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY),
                    Component.translatable("gui.pwpwarfare.hudv2.vkey.menu")));
            keys.add(HudPrompt.Row.of(
                    Component.literal("Z"), Component.translatable("gui.pwpwarfare.hudv2.vkey.engine")));
            ClientVehicleSeats.promptBlock(g, font, z, z.right(), keys, 1F);
            int max = UiGallery.maxRows() ? 10 : 5;
            String[] who = new String[max];
            who[0] = longs() ? LONG_NICK + "Driver" : "Maksym";
            if (!UiGallery.emptyData()) {
                who[1] = "HanzoStyle";
                who[max - 1] = "Sgt. Boris";
            }
            int shown = Math.min(max, 8);
            List<HudPrompt.Row> seats = new ArrayList<>();
            for (int i = 0; i < shown; i++) {
                Component seat = i == 0
                        ? Component.translatable("gui.pwpwarfare.hudv2.seat.driver")
                        : Component.translatable("gui.pwpwarfare.hudv2.seat.n", i + 1);
                Component name = who[i] == null
                        ? Component.translatable("gui.pwpwarfare.hudv2.seat.empty")
                        : Component.literal(who[i]);
                seats.add(new HudPrompt.Row(
                        Component.literal(Integer.toString(i + 1)),
                        Component.translatable("gui.pwpwarfare.hudv2.seat.row", seat, name),
                        who[i] == null || i == 0));
            }
            if (max > shown)
                seats.add(new HudPrompt.Row(
                        Component.literal("…"),
                        Component.translatable("gui.pwpwarfare.hudv2.seat.more", max - shown),
                        false));
            ClientVehicleSeats.promptBlock(g, font, z, z.right(), seats, 1F);
        }
    }
}
