package com.pigeostudios.pwp.warfare.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlock;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlock;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlock;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlockEntity;
import com.pigeostudios.pwp.warfare.block.WallBlock;
import com.pigeostudios.pwp.warfare.block.WallBlockEntity;
import com.pigeostudios.pwp.warfare.client.gui.SquadMapRenderer;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.client.hud.SideHud;
import com.pigeostudios.pwp.warfare.client.hud.TopHud;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.entity.AGS30Entity;
import com.pigeostudios.pwp.warfare.entity.M2BrowningEntity;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIDraw;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent.Post;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber;
import net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus;

@EventBusSubscriber(modid = "pwpwarfare", value = Dist.CLIENT, bus = Bus.FORGE)
// Основной оверлей мода (после CHAT_PANEL): верх — TopHud, боковые стеки — SideHud, плашки БК/припасов и
// стройка — кит WHud; на старых координатах остались только look-at подсказки (материалы хаба/ящика,
// техника), Build Mode, виньетка нока и боковая карта (client/gui/map). Центр (дрон) — CenterHud.
public class WarfareOverlay {
    private static final ResourceLocation FLAG_UKRAINE =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/ukraine.png");
    private static final ResourceLocation FLAG_RUSSIA =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/russia.png");
    private static final ResourceLocation FLAG_USA = new ResourceLocation("pwpwarfare", "textures/gui/flags/usa.png");
    private static final ResourceLocation FLAG_NATO = new ResourceLocation("pwpwarfare", "textures/gui/flags/nato.png");
    private static final ResourceLocation FLAG_BLUEFOR =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/bluefor.png");
    private static final ResourceLocation FLAG_REDFOR =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/redfor.png");
    private static final ResourceLocation FLAG_INSURGENCY =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/insurgency.png");
    private static final ResourceLocation FLAG_PMC = new ResourceLocation("pwpwarfare", "textures/gui/flags/pmc.png");
    private static final ResourceLocation FLAG_GERMANY =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/germany.png");
    private static final ResourceLocation FLAG_MILITIA =
            new ResourceLocation("pwpwarfare", "textures/gui/flags/militia.png");
    private static SquadMapRenderer HUD_SIDE_MAP;

    // ------------------------------------------------------------ строки HUD (lang, кэш компонентов)
    private static final String HUD = "gui.pwpwarfare.hud.";
    private static final TopHud TOP = new TopHud();
    private static final TopHud.Model TOP_MODEL = new TopHud.Model();
    private static final SideHud SIDE = new SideHud();
    private static final SideHud.Model SIDE_MODEL = new SideHud.Model();
    private static final Component BUILD_DESTROY = Component.translatable(HUD + "build.destroy");
    private static final Component BUILD_BUILD = Component.translatable(HUD + "build.build");
    private static final Component BUILD_DESTROYING = Component.translatable(HUD + "build.destroying");
    private static final Component BUILD_DISMANTLING = Component.translatable(HUD + "build.dismantling");
    private static final Component BUILD_ENEMY = Component.translatable(HUD + "build.enemy");
    private static final Component BUILD_FINISHED = Component.translatable(HUD + "build.finished");
    private static final Component AMMO_LABEL = Component.translatable(HUD + "ammo.label");
    private static final WHud.Fmt VALUE_OF_AMMO = new WHud.Fmt(HUD + "value_of");

    @SubscribeEvent
    public static void onRenderOverlay(Post event) {
        if (event.getOverlay() == VanillaGuiOverlay.CHAT_PANEL.type()) {
            GuiGraphics gui = event.getGuiGraphics();
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.level != null) {
                int width = mc.getWindow().getGuiScaledWidth();
                int height = mc.getWindow().getGuiScaledHeight();
                // общий гейт HUD (F1 скрывает); виньетка нока и боковая карта — вне гейта
                boolean hud = WHud.hudVisible();
                if (hud) renderHud(gui, mc, width, height, event.getPartialTick());
                if (WarfareData.of(mc.player).getBoolean(WarfareKeys.IS_DOWNED)) {
                    // нок: мягкая радиальная красная виньетка (растянутая текстура давала ступени по краям)
                    RenderSystem.disableDepthTest();
                    com.pwp.coreclient.ui.UIDraw.radialVignette(gui, width, height, 0xE6800000, 0.3F);
                    RenderSystem.enableDepthTest();
                }

                if (ClientData.isMapOpen || ClientData.mapTransition > 0.0F) {
                    renderSideMap(gui, mc, width, height, event.getPartialTick());
                }
            }
        }
    }

    /** HUD-элементы под общим гейтом {@link WHud#hudVisible()}. */
    private static void renderHud(GuiGraphics gui, Minecraft mc, int width, int height, float partialTick) {
        // верх (этап 3): компас, тикеты + таймер, таймер Invasion, точка захвата, баннер захвата
        // в мире лобби верха матча нет: тикеты и таймер без данных показывали мусор («1111110272 | 00:00»), компас
        // уходил под плашку голосования (LobbyHud)
        // под табло (Tab) верх и бока не рисуются: плашки «РАНЕНЫЕ СОЮЗНИКИ» и «Централ… УДЕРЖАНА» ложились поверх его
        // шапки (бой на стенде 30.11, GUI 4); тикеты и время табло показывает само
        boolean scoreboard = com.pigeostudios.pwp.warfare.client.hud.ScoreboardOverlay.isOpen();
        if (!com.pwp.coreclient.lobby.LobbyHud.isOnLobby() && !scoreboard) {
            TopHud.fromClient(TOP_MODEL, mc, partialTick);
            TOP.render(gui, PWPTheme.Fonts.display(), WHud.zones(), TOP_MODEL);
        }
        // «Стрельбище» и танкодром лобби: трасса и итог заезда (стек верх-центра); данных нет — не рисует ничего
        if (!scoreboard) ClientRange.render(gui);
        // боковые стеки (этап 4): голосования, арта, раненые у медика, голос; кровотечение
        // (pwp-medicine) заняло верх левого стека ещё в RenderGuiEvent.Pre. Под экраном выбора команды не рисуются:
        // плашка «СТАРТ МАТЧА» просвечивала из-под карточек команд (стенд 30.11, GUI 4) — у экрана свой таймер
        if (!scoreboard && !(mc.screen instanceof com.pigeostudios.pwp.warfare.client.gui.TeamSelectionScreen)) {
            SideHud.fromClient(SIDE_MODEL, mc);
            SIDE.render(gui, PWPTheme.Fonts.display(), WHud.zones(), SIDE_MODEL);
            VehicleGuideHud.render(gui); // гайд по технике при посадке (левый стек)
        }
        // этап 4 (gameplay-setup): «ПОДГОТОВКА · М:СС» + плашка канала рации
        ClientStaging.renderHud(gui, width);

        ClientLogistics.render(gui); // груз грузовика и подсказка, что делать
        com.pigeostudios.pwp.warfare.client.hud.AmmoBagHud.render(gui); // остаток мешка с патронами в руке
        com.pigeostudios.pwp.warfare.client.hud.MagazineHud.render(gui); // магазины под блоком оружия TaCZ
        ClientVehicleSeats.render(gui); // место в технике и как пересесть (как в Squad)
        renderVehicleAmmo(gui, mc, width, height);
        renderPlacementHints(gui, mc, width, height);
        // подсказки при наведении — LookPromptHud (единая плашка); Build Mode резервирует низ-центр, стройка — над ним
        renderBuildProgress(gui);
    }

    /**
     * Режим стройки (голограмма постройки): та же плашка HUD, что у подсказки при взгляде — заголовок, «[ПКМ] Поставить
     * · [ЛКМ] Повернуть» (клавиши перед действием) и как выйти. Раньше — своя рамка с иконками мыши справа от текста и
     * «ПКМ/ЛКМ» только картинками.
     */
    private static void renderPlacementHints(GuiGraphics gui, Minecraft mc, int width, int height) {
        if (!ClientPlacementHandler.isPlacing()) return;
        var font = PWPTheme.Fonts.display();
        int accent = PWPTheme.Colors.ACCENT;
        Component title = Component.translatable("gui.pwpwarfare.hud.build_mode");
        Component keys = com.pigeostudios.pwp.warfare.client.hud.LookPromptHud.keyed(
                        com.pwp.coreclient.ui.KeyNames.of(mc.options.keyUse),
                        Component.translatable("gui.pwpwarfare.hud.build_confirm"),
                        accent)
                .append(Component.translatable("gui.pwpwarfare.prompt.sep"))
                .append(com.pigeostudios.pwp.warfare.client.hud.LookPromptHud.keyed(
                        com.pwp.coreclient.ui.KeyNames.of(mc.options.keyAttack),
                        Component.translatable("gui.pwpwarfare.hud.build_rotate"),
                        accent));
        Component cancel = Component.translatable(
                "gui.pwpwarfare.hud.build_cancel", com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.TACTICAL_KEY));
        var z = WHud.zones();
        float s = z.scale();
        int lh = font.lineHeight + 2;
        int pad = com.pwp.coreclient.ui.hud.HudTheme.PLATE_STRIPE + com.pwp.coreclient.ui.hud.HudTheme.PAD_X;
        int w = Math.max(font.width(title), Math.max(font.width(keys), font.width(cancel)))
                + pad
                + com.pwp.coreclient.ui.hud.HudTheme.PAD_X;
        int h = 3 * lh + 2 * com.pwp.coreclient.ui.hud.HudTheme.PAD_Y;
        int y = Math.round(height - (h + 60) * s);
        WHud.contextReserve(y); // ярус занят — контекстная плашка встанет выше
        com.pwp.coreclient.ui.hud.HudDraw.begin(gui, width / 2F - w * s / 2F, y, s);
        com.pwp.coreclient.ui.hud.HudDraw.plate(gui, 0, 0, w, h, accent, 1F);
        int ty = com.pwp.coreclient.ui.hud.HudTheme.PAD_Y + 1;
        UIDraw.text(gui, font, title, pad, ty, accent, true);
        UIDraw.text(gui, font, keys, pad, ty + lh, com.pwp.coreclient.ui.hud.HudTheme.VALUE, true);
        UIDraw.text(gui, font, cancel, pad, ty + 2 * lh, com.pwp.coreclient.ui.hud.HudTheme.LABEL, true);
        com.pwp.coreclient.ui.hud.HudDraw.end(gui);
    }

    // ------------------------------------------------------------ прогресс стройки (контекстный ярус)
    private static boolean buildActive;
    private static float buildProgress;
    private static boolean buildDestroy;
    private static boolean buildEnemy;
    /** Статус под прогрессом (демонтаж/готово/чужая) или null. */
    private static Component buildStatus;

    private static Component buildStatusSrc;
    private static String buildStatusText;
    private static final WHud.Fmt BUILD_PERCENT = new WHud.Fmt(HUD + "percent");

    /**
     * Кадр: собирает состояние стройки (лопата + взгляд на постройку) и подаёт заявку в
     * контекстный ярус. RenderGuiEvent.Pre — до отрисовки остальных заявителей (сброс яруса — в
     * Hud core-client на HIGHEST).
     */
    @SubscribeEvent
    public static void onRenderGuiPre(RenderGuiEvent.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        buildActive = false;
        if (mc.player == null || mc.level == null || !WHud.hudVisible()) return;
        computeBuild(mc);
        if (buildActive) WHud.contextOffer(WHud.CTX_CONSTRUCTION);
    }

    private static void computeBuild(Minecraft mc) {
        ItemStack mainHand = mc.player.getMainHandItem();
        ItemStack offHand = mc.player.getOffhandItem();
        boolean holdingTool = mainHand.getItem() == ModItems.ENTRENCHING_TOOL.get()
                || offHand.getItem() == ModItems.ENTRENCHING_TOOL.get();
        if (holdingTool) {
            if (mc.hitResult != null && mc.hitResult.getType() == Type.BLOCK) {
                BlockHitResult blockHit = (BlockHitResult) mc.hitResult;
                BlockEntity be = mc.level.getBlockEntity(blockHit.getBlockPos());
                BlockState state = mc.level.getBlockState(blockHit.getBlockPos());
                if (be != null) {
                    float progress = -1.0F;
                    String structureTeam = "NEUTRAL";
                    boolean finished = false;
                    if (be instanceof HubBlockEntity hub) {
                        progress = hub.getPercentage();
                        structureTeam = hub.getTeam();
                        finished = (Boolean) state.getValue(HubBlock.CONSTRUCTED);
                    } else if (be instanceof VehicleStationBlockEntity supply) {
                        progress = supply.getPercentage();
                        structureTeam = supply.getTeam();
                        finished = (Boolean) state.getValue(VehicleStationBlock.CONSTRUCTED);
                    } else if (be instanceof WallBlockEntity wall) {
                        progress = wall.getPercentage();
                        structureTeam = wall.getTeam();
                        // camo_net — трансформ стены без property CONSTRUCTED: построен.
                        finished = !state.hasProperty(WallBlock.CONSTRUCTED)
                                || (Boolean) state.getValue(WallBlock.CONSTRUCTED);
                    } else if (be instanceof BarbedWireBlockEntity wire) {
                        progress = wire.getPercentage();
                        structureTeam = wire.getTeam();
                        finished = (Boolean) state.getValue(BarbedWireBlock.CONSTRUCTED);
                    } else if (be instanceof M2ConstructionBlockEntity m2) {
                        progress = m2.getPercentage();
                        structureTeam = m2.getTeam();
                    } else if (be instanceof AGSConstructionBlockEntity ags) {
                        progress = ags.getPercentage();
                        structureTeam = ags.getTeam();
                    } else if (be instanceof MortarConstructionBlockEntity mortar) {
                        progress = mortar.getPercentage();
                        structureTeam = mortar.getTeam();
                    } else if (be instanceof TOWConstructionBlockEntity tow) {
                        progress = tow.getPercentage();
                        structureTeam = tow.getTeam();
                    } else if (be instanceof RebConstructionBlockEntity reb) {
                        progress = reb.getPercentage();
                        structureTeam = reb.getTeam();
                    }

                    if (!(progress < 0.0F)) {
                        String playerTeam = mc.player.getTeam() != null
                                ? mc.player.getTeam().getName()
                                : "NEUTRAL";
                        boolean isEnemy = !structureTeam.equals("NEUTRAL")
                                && !structureTeam.equalsIgnoreCase(playerTeam)
                                && !mc.player.isCreative();
                        boolean dismantling = false;
                        if (be instanceof WallBlockEntity w) {
                            dismantling = w.isDismantling();
                        } else if (be instanceof BarbedWireBlockEntity w) {
                            dismantling = w.isDismantling();
                        } else if (be instanceof HubBlockEntity h) {
                            dismantling = h.isDismantling();
                        } else if (be instanceof VehicleStationBlockEntity s) {
                            dismantling = s.isDismantling();
                        }

                        buildActive = true;
                        buildProgress = com.pigeostudios.pwp.warfare.client.hud.BuildProgressView.of(
                                blockHit.getBlockPos(), progress);
                        buildDestroy = finished || dismantling;
                        buildEnemy = isEnemy;
                        if (dismantling) {
                            buildStatus = isEnemy ? BUILD_DESTROYING : BUILD_DISMANTLING;
                        } else if (finished) {
                            buildStatus = isEnemy ? BUILD_ENEMY : BUILD_FINISHED;
                        } else {
                            buildStatus = isEnemy ? BUILD_ENEMY : null;
                        }
                    }
                }
            }
        }
    }

    /** Плашка стройки в контекстном ярусе: иконка, «Строить/Разрушить», статус или %, полоса. */
    private static void renderBuildProgress(GuiGraphics gui) {
        if (!buildActive) return;
        String value;
        if (buildStatus != null) {
            if (buildStatus != buildStatusSrc) {
                buildStatusSrc = buildStatus;
                buildStatusText = buildStatus.getString();
            }
            value = buildStatusText;
        } else {
            BUILD_PERCENT.of(Math.round(Mth.clamp(buildProgress, 0.0F, 1.0F) * 100.0F));
            value = BUILD_PERCENT.string();
        }
        int accent = buildEnemy ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT;
        WHud.contextPlate(
                gui,
                PWPTheme.Fonts.display(),
                WHud.CTX_CONSTRUCTION,
                buildDestroy ? WarfareIcon.TRASH : WarfareIcon.WALL,
                buildDestroy ? BUILD_DESTROY : BUILD_BUILD,
                value,
                buildEnemy ? WTheme.HUD_DANGER : WTheme.HUD_VALUE,
                buildProgress,
                accent,
                1.0F);
    }

    private static void renderVehicleAmmo(GuiGraphics gui, Minecraft mc, int width, int height) {
        Entity vehicle = mc.player.getVehicle();
        int currentAmmo = -1;
        int maxAmmo = -1;
        if (vehicle instanceof M2BrowningEntity m2) {
            currentAmmo = m2.getAmmoCount();
            maxAmmo = 200;
        } else if (vehicle instanceof AGS30Entity ags) {
            currentAmmo = ags.getAmmoCount();
            maxAmmo = 30;
        }

        if (currentAmmo != -1) {
            VALUE_OF_AMMO.of(currentAmmo, maxAmmo);
            boolean empty = currentAmmo == 0;
            // над полосой HP (pwp-limits занимает низ стека раньше — priority HIGH); HUD v2 — низ-право
            WHud.stackPlate(
                    gui,
                    PWPTheme.Fonts.display(),
                    com.pwp.coreclient.ui.hud.HudV2.vitalsStack(WHud.zones()),
                    WarfareIcon.GUN,
                    AMMO_LABEL,
                    VALUE_OF_AMMO.string(),
                    empty ? WTheme.HUD_DANGER : WTheme.HUD_VALUE,
                    maxAmmo > 0 ? (float) currentAmmo / maxAmmo : -1.0F,
                    empty ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT,
                    1.0F);
        }
    }

    // ------------------------------------------------------------ геометрия боковой карты
    // Прежние значения renderSideMap; публичны для HUD (SideHud ужимает правый стек над картой).
    private static final int SIDE_MAP_TOP_BAR = 35;
    private static final int SIDE_MAP_SIDE_PAD = 15;
    private static final int SIDE_MAP_BOTTOM_PAD = 5;
    private static final int SIDE_MAP_EDGE = 10;

    /** Сторона карты (настройка «Размер боковой карты»). */
    public static int sideMapSize(int screenHeight) {
        return (int) ((screenHeight - 60) / 1.3F * WarfareUiSettings.SIDE_MAP_SIZE.get());
    }

    /** Ширина контейнера боковой карты (GUI-пиксели). */
    public static int sideMapWidth(int screenHeight) {
        return sideMapSize(screenHeight) + SIDE_MAP_SIDE_PAD * 2;
    }

    public static int sideMapHeight(int screenHeight) {
        return sideMapSize(screenHeight) + SIDE_MAP_TOP_BAR + SIDE_MAP_BOTTOM_PAD;
    }

    /** X контейнера в конечном (открытом) положении. */
    public static int sideMapX(int screenWidth, int screenHeight) {
        return screenWidth - sideMapWidth(screenHeight) - SIDE_MAP_EDGE;
    }

    public static int sideMapY(int screenHeight) {
        return (screenHeight - sideMapHeight(screenHeight)) / 2;
    }

    private static void renderSideMap(
            GuiGraphics gui, Minecraft mc, int screenWidth, int screenHeight, float partialTick) {
        if (HUD_SIDE_MAP == null) {
            HUD_SIDE_MAP = new SquadMapRenderer();
        }

        float speed = 0.12F;
        float target = ClientData.isMapOpen ? 1.0F : 0.0F;
        ClientData.mapTransition = Mth.lerp(speed, ClientData.mapTransition, target);
        if (!ClientData.isMapOpen && ClientData.mapTransition < 0.001F) {
            ClientData.mapTransition = 0.0F;
        } else if (com.pigeostudios.pwp.warfare.client.gui.map.MapChrome.V2) {
            // новый вид быстрой карты (Squad UI-25): строка «позиция · тикеты · время», карта на всю панель
            com.pigeostudios.pwp.warfare.client.gui.map.QuickMapHud.render(
                    gui, mc, screenWidth, screenHeight, partialTick, ClientData.mapTransition);
        } else {
            int mapSize = sideMapSize(screenHeight);
            int topBarHeight = SIDE_MAP_TOP_BAR;
            int sidePadding = SIDE_MAP_SIDE_PAD;
            int containerWidth = sideMapWidth(screenHeight);
            float hiddenX = screenWidth + 20.0F;
            float visibleX = sideMapX(screenWidth, screenHeight);
            int xPos = (int) Mth.lerp(ClientData.mapTransition, hiddenX, visibleX);
            int yPos = sideMapY(screenHeight);
            int containerHeight = sideMapHeight(screenHeight);
            // настройка «Фон боковой карты» — множитель альфы подложки 0xAA000000
            gui.fill(
                    xPos,
                    yPos,
                    xPos + containerWidth,
                    yPos + containerHeight,
                    com.pwp.coreclient.ui.UIDraw.fade(-1442840576, WarfareUiSettings.SIDE_MAP_BG.get()));
            renderMinimapStatus(gui, mc, xPos, yPos, containerWidth, topBarHeight);
            HUD_SIDE_MAP.init(xPos + sidePadding, yPos + topBarHeight, mapSize, mapSize);
            HUD_SIDE_MAP.render(gui, -1, -1, partialTick);
        }
    }

    private static void renderMinimapStatus(
            GuiGraphics gui, Minecraft mc, int x, int y, int containerWidth, int topBarHeight) {
        String team = "NEUTRAL";
        if (mc.player.getTeam() != null) {
            team = mc.player.getTeam().getName().toUpperCase();
        }

        int tickets = team.equals("BLUE") ? ClientData.BLUE_TICKETS : (team.equals("RED") ? ClientData.RED_TICKETS : 0);
        String faction =
                team.equals("BLUE") ? ClientData.BLUE_FACTION : (team.equals("RED") ? ClientData.RED_FACTION : "none");
        String tText = com.pigeostudios.pwp.warfare.match.TeamVisibility.ticketsText(tickets);
        int flagW = 22;
        int flagH = 13;
        int iconSize = 12;
        int textW = PWPTheme.Fonts.display().width(tText);
        int gap = 6;
        int totalContentWidth = flagW + gap + iconSize + gap + textW;
        int startX = x + containerWidth / 2 - totalContentWidth / 2;
        int contentY = y + topBarHeight / 2 - flagH / 2;
        ResourceLocation flagTex = getFlagTexture(faction);
        if (flagTex != null) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            gui.blit(flagTex, startX, contentY, flagW, flagH, 0.0F, 0.0F, 64, 36, 64, 36);
        }

        ResourceLocation ticketIcon = com.pigeostudios.pwp.warfare.client.Tex.of("textures/gui/minimap_tickets.png");
        int iconX = startX + flagW + gap;
        RenderSystem.enableBlend();
        gui.blit(ticketIcon, iconX, contentY, iconSize, iconSize, 0.0F, 0.0F, 16, 16, 16, 16);
        int textX = iconX + iconSize + gap;
        gui.drawString(PWPTheme.Fonts.display(), tText, textX, contentY + 2, -1, true);
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** Флаг фракции (64x36) или null; общий для боковой карты и верха HUD. */
    public static ResourceLocation getFlagTexture(String faction) {
        if (faction == null) {
            return null;
        }

        switch (faction.toLowerCase()) {
            case "ukraine":
                return FLAG_UKRAINE;
            case "russia":
                return FLAG_RUSSIA;
            case "usa":
                return FLAG_USA;
            case "nato":
                return FLAG_NATO;
            case "bluefor":
                return FLAG_BLUEFOR;
            case "redfor":
                return FLAG_REDFOR;
            case "insurgency":
                return FLAG_INSURGENCY;
            case "pmc":
                return FLAG_PMC;
            case "germany":
                return FLAG_GERMANY;
            case "militia":
                return FLAG_MILITIA;
            default:
                return null;
        }
    }
}
