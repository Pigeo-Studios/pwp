package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.block.AGSConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.BarbedWireBlockEntity;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.M2ConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.MortarConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.RebConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.TOWConstructionBlockEntity;
import com.pigeostudios.pwp.warfare.block.VehicleStationBlockEntity;
import com.pigeostudios.pwp.warfare.block.WallBlockEntity;
import com.pigeostudios.pwp.warfare.client.ClientPlacementHandler;
import com.pigeostudios.pwp.warfare.client.ClientRevive;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
import com.pigeostudios.pwp.warfare.match.LookPrompt;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.hud.ActionPromptPlace;
import com.pwp.coreclient.ui.hud.HudDraw;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Подсказка действия у объекта «как в Squad» (UI-33, этап 1.2; кадр {@code K_0393_shovel_prompt_progress.jpg}): сверху
 * серым — что перед игроком («Недостроено: стена», «Стройка 800 · Патроны 300»), ниже жёлтая черта и строки «[клавиша]
 * глагол», внизу — полоса стройки или подъёма. Без плашки. Встаёт правее прицела, а на тесном экране — в контекстный ярус
 * или над прицелом ({@link ActionPromptPlace}, pwp-logic, тест). Рисует общий компонент {@link HudPrompt#action}.
 *
 * <p>Что показать — те же правила {@link LookPrompt}, что у старой плашки {@link LookPromptHud}; при включённом
 * {@code HudV2} заявка в контекстный ярус идёт на ступень выше ({@link #PRI_LOOK}/{@link #PRI_BUILD}), и старые плашки
 * подсказки и стройки уступают без правки их файлов (ярус показывает одного победителя). Канал дрона по-прежнему главнее.
 */
@OnlyIn(Dist.CLIENT)
public final class ActionPromptHud {
    private static final String K = "gui.pwpwarfare.hudv2.prompt.";
    /** На ступень выше старых плашек: подсказка при взгляде и стройка. */
    public static final int PRI_LOOK = HudZones.ContextTier.LOOK_AT + 1;

    public static final int PRI_BUILD = HudZones.ContextTier.CONSTRUCTION + 1;

    /** Содержимое на кадр. */
    public static final class Model {
        public Component title;
        public final List<HudPrompt.Row> rows = new ArrayList<>(3);
        public float progress = -1F;
        public int priority = HudZones.ContextTier.NONE;

        public void clear() {
            title = null;
            rows.clear();
            progress = -1F;
            priority = HudZones.ContextTier.NONE;
        }

        public boolean empty() {
            return title == null && rows.isEmpty() && progress < 0F;
        }
    }

    // ================================================================ кадр: что показать (RenderGuiEvent.Pre)

    /** Заполнить модель и подать заявку в контекстный ярус. */
    public static void pre(Model m, Minecraft mc) {
        m.clear();
        if (mc.player == null || mc.level == null || mc.screen != null || mc.player.isSpectator()) return;
        if (ClientPlacementHandler.isPlacing() || mc.player.getVehicle() != null) return;
        ClientRevive.Revive rev = ClientRevive.by(mc.player.getId());
        if (rev != null) {
            var target = mc.level.getEntity(rev.target());
            m.title = Component.translatable(K + "reviving", target == null ? "?" : target.getScoreboardName());
            m.progress = Math.max(0F, Math.min(1F, rev.percent() / 100F));
            m.priority = PRI_LOOK;
            WHud.contextOffer(m.priority);
            return;
        }
        if (com.pigeostudios.pwp.warfare.client.ClientDrag.dragging()) return;
        LookPrompt.Prompt pr = LookPrompt.of(LookPromptHud.target(mc), LookPromptHud.context(mc));
        if (pr != null) {
            if (pr.key() == null) m.title = p(pr.action());
            else m.rows.add(new HudPrompt.Row(LookPromptHud.altKey(mc, pr.key()), p(pr.action()), !pr.warn()));
            if (pr.altAction() != null) {
                if (pr.altKey() == null && m.title == null) m.title = p(pr.altAction());
                else if (pr.altKey() != null)
                    m.rows.add(HudPrompt.Row.of(LookPromptHud.altKey(mc, pr.altKey()), p(pr.altAction())));
            }
            if (pr.alt2Action() != null && pr.alt2Key() != null)
                m.rows.add(HudPrompt.Row.of(LookPromptHud.key(mc, pr.alt2Key()), p(pr.alt2Action())));
        }
        objectInfo(m, mc, pr != null && pr.key() != null);
        if (m.empty()) return;
        m.priority = m.progress >= 0F ? PRI_BUILD : PRI_LOOK;
        WHud.contextOffer(m.priority);
    }

    private static Component p(String suffix) {
        return Component.translatable("gui.pwpwarfare.prompt." + suffix);
    }

    /**
     * Строка «что перед игроком» над клавишами и полоса стройки: постройка под лопатой (имя блока, недостроено,
     * вражеская, %), ФОБ (стройка, патроны, прочность), ящик снабжения.
     */
    private static void objectInfo(Model m, Minecraft mc, boolean keepTitle) {
        HitResult hit = mc.hitResult;
        if (hit instanceof EntityHitResult eh && eh.getEntity() instanceof SupplyCrateEntity crate) {
            if (m.title == null || keepTitle)
                m.title = Component.translatable(
                        crate.isAmmoCrate() ? K + "crate_ammo" : K + "materials", crate.getMaterials());
            return;
        }
        if (!(hit instanceof BlockHitResult bh) || hit.getType() != HitResult.Type.BLOCK) return;
        BlockState state = mc.level.getBlockState(bh.getBlockPos());
        if (!EntrenchingToolItem.isWarfareConstruction(state)) return;
        BlockEntity be = mc.level.getBlockEntity(bh.getBlockPos());
        String team = EntrenchingToolItem.getStructureTeam(be);
        String my = com.pigeostudios.pwp.warfare.util.Teams.of(mc.player);
        boolean enemy = team != null
                && !team.isEmpty()
                && !"NEUTRAL".equals(team)
                && !team.equalsIgnoreCase(my)
                && !mc.player.isCreative();
        boolean built = EntrenchingToolItem.isConstructed(state);
        Component name = structureName(state);
        if (be instanceof HubBlockEntity hub && built && hub.isBurning()) {
            // рация на нуле горит (FobRadio): своим — сколько осталось и что чинить, врагу — просто «горит»
            if (m.title == null || keepTitle)
                m.title = Component.translatable(
                        enemy ? K + "fob_burning_enemy" : K + "fob_burning", hub.bleedSecondsLeft());
        } else if (be instanceof HubBlockEntity hub && built && !enemy) {
            // запасы — из синка ФОБов своей команды (в теге блока рации их нет — его получает и враг)
            var info = com.pigeostudios.pwp.warfare.client.ClientData.hubAt(bh.getBlockPos());
            Component t = Component.translatable(
                    K + "fob_points", info == null ? 0 : info.materials, info == null ? 0 : info.ammo);
            if (hub.getHealthPercent() < 100)
                t = t.copy().append("  ").append(Component.translatable(K + "fob_health", hub.getHealthPercent()));
            // как в Squad: рация сама спавна не даёт — у ФОБа без спавн-бункера подсказка его поставить (FobSpawn)
            if (info != null && info.habNeeded && info.habPos == null)
                t = t.copy().append("  ").append(Component.translatable(K + "fob_no_hab"));
            if (m.title == null || keepTitle) m.title = t;
        } else if (m.title == null || keepTitle) {
            m.title = enemy
                    ? Component.translatable(K + "enemy", name)
                    : built ? name : Component.translatable(K + "unbuilt", name);
        }
        // полоса — только с лопатой в руке (как у Squad: прогресс видно, когда строишь или разбираешь)
        boolean shovel = mc.player.getMainHandItem().getItem() instanceof EntrenchingToolItem
                || mc.player.getOffhandItem().getItem() instanceof EntrenchingToolItem;
        float pct = percent(be);
        if (shovel && pct >= 0F) m.progress = Math.max(0F, Math.min(1F, BuildProgressView.of(bh.getBlockPos(), pct)));
    }

    /** Имя постройки игроку (ключ lang блока; у РЭБ один блок на оба размера — мини по свойству). */
    static Component structureName(BlockState state) {
        if (com.pigeostudios.pwp.warfare.block.RebConstructionBlock.isRelay(state))
            return Component.translatable("block.pwpwarfare.drone_relay_construction");
        if (state.hasProperty(com.pigeostudios.pwp.warfare.block.RebConstructionBlock.MINI)
                && state.getValue(com.pigeostudios.pwp.warfare.block.RebConstructionBlock.MINI))
            return Component.translatable("block.pwpwarfare.reb_mini_construction");
        return state.getBlock().getName();
    }

    /** Ход стройки постройки 0..1 или −1 (не постройка с прогрессом). */
    static float percent(BlockEntity be) {
        if (be instanceof HubBlockEntity b) return b.getPercentage();
        if (be instanceof VehicleStationBlockEntity b) return b.getPercentage();
        if (be instanceof WallBlockEntity b) return b.getPercentage();
        if (be instanceof BarbedWireBlockEntity b) return b.getPercentage();
        if (be instanceof M2ConstructionBlockEntity b) return b.getPercentage();
        if (be instanceof AGSConstructionBlockEntity b) return b.getPercentage();
        if (be instanceof MortarConstructionBlockEntity b) return b.getPercentage();
        if (be instanceof TOWConstructionBlockEntity b) return b.getPercentage();
        if (be instanceof RebConstructionBlockEntity b) return b.getPercentage();
        return -1F;
    }

    // ================================================================ отрисовка (Post CHAT_PANEL)

    /** Нарисовать, если заявка победила в ярусе. Возвращает прямоугольник (нулевой — не нарисовано). */
    public static Rect render(GuiGraphics g, Font font, HudZones z, Model m) {
        if (m.priority == HudZones.ContextTier.NONE || !z.contextTier().shows(m.priority)) return Rect.of(0, 0, 0, 0);
        return draw(g, font, z, m, occupied(z.right()), occupied(z.top()));
    }

    /** То же без яруса (галерея): {@code rightOcc}/{@code topOcc} — как в {@link ActionPromptPlace#place}. */
    public static Rect draw(GuiGraphics g, Font font, HudZones z, Model m, int rightOcc, int topOcc) {
        int w = HudPrompt.actionWidth(font, m.title, m.rows);
        if (m.progress >= 0F) w = Math.max(w, 2 + 4 + com.pwp.coreclient.ui.hud.HudTheme.PROMPT_PROGRESS_W);
        int h = HudPrompt.actionHeight(font, m.title, m.rows.size(), m.progress);
        ActionPromptPlace.Result r = ActionPromptPlace.place(z, w, h, rightOcc, topOcc);
        if (r.spot() == ActionPromptPlace.Spot.NONE) return Rect.of(0, 0, 0, 0);
        Rect rect = r.rect();
        if (UIAudit.ON) UIAudit.box(g, LayoutAudit.Kind.CONTAINER, rect.x(), rect.y(), rect.w(), rect.h());
        HudDraw.begin(g, rect.x(), rect.y(), r.scale());
        HudPrompt.action(g, font, 0, 0, m.title, m.rows, m.progress, 1F);
        HudDraw.end(g);
        return rect;
    }

    private static int occupied(HudZones.Stack st) {
        return st.isEmpty() ? Integer.MIN_VALUE : st.edge();
    }
}
