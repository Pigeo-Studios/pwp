package com.pigeostudios.pwp.warfare.client.hud;

import com.mojang.blaze3d.platform.InputConstants;
import com.pigeostudios.pwp.warfare.block.AmmoBagBlock;
import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.block.MainSupplyBlock;
import com.pigeostudios.pwp.warfare.block.ModBlocks;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.ClientPlacementHandler;
import com.pigeostudios.pwp.warfare.client.ClientRevive;
import com.pigeostudios.pwp.warfare.client.ModKeyBindings;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
import com.pigeostudios.pwp.warfare.match.LookPrompt;
import com.pigeostudios.pwp.warfare.network.PacketVehicleStatus;
import com.pigeostudios.pwp.warfare.vehicles.CrewRules;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * ЕДИНАЯ подсказка у прицела (этапы 17i–17j, как в Squad): что сделать с объектом под взглядом и какой клавишей,
 * плюс статус своей техники, пока сидишь в ней. Одна плашка в контекстном ярусе низ-центра вместо трёх прежних
 * рисунков (текст «Материалы» с ромбом над ФОБом/ящиком, текстовая подсказка техники и склада). Что показать —
 * решает {@link LookPrompt} (pwp-logic); имена клавиш — из текущей раскладки. Уступает стройке, дрону и пациенту
 * (приоритет {@code LOOK_AT}).
 */
@OnlyIn(Dist.CLIENT)
public final class LookPromptHud {
    /** Статус техники приходит с сервера раз в секунду; старше — не показываем. */
    private static final long STATUS_FRESH_MS = ClientData.VEHICLE_STATUS_FRESH_MS;

    private static LookPrompt.Prompt prompt;
    private static int materials = -1;
    /** Боеприпасы ФОБа под прицелом (-1 — не ФОБ). */
    private static int ammo = -1;
    /** Под прицелом ящик боеприпасов (иначе — стройматериалов). */
    private static boolean ammoCrate;

    private static Component status;
    private static int statusColor;
    /** Идёт мой подъём раненого: вместо подсказки — «Поднимаете …» с полосой. */
    private static ClientRevive.Revive reviving;
    /** Прочность радио ФОБа под прицелом, %; 100 — не показываем. */
    private static int fobHealth = 100;

    private LookPromptHud() {}

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(LookPromptHud::onPre);
        MinecraftForge.EVENT_BUS.addListener(LookPromptHud::onHud);
    }

    private static void onPre(RenderGuiEvent.Pre e) {
        prompt = null;
        status = null;
        reviving = null;
        materials = -1;
        ammo = -1;
        ammoCrate = false;
        fobHealth = 100;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || !WHud.hudVisible()) return;
        if (mc.player.isSpectator() || ClientPlacementHandler.isPlacing()) return;
        reviving = ClientRevive.by(mc.player.getId());
        if (reviving != null) {
            WHud.contextOffer(WHud.CTX_LOOK_AT);
        } else if (mc.player.getVehicle() != null) {
            vehicleStatus(mc);
        } else if (!com.pigeostudios.pwp.warfare.client.ClientDrag.dragging()) {
            // пока тащишь, «нужен бинт / оттащить» уже ни к чему
            prompt = LookPrompt.of(target(mc), context(mc));
        }
        if (prompt != null || status != null) WHud.contextOffer(WHud.CTX_LOOK_AT);
    }

    /** В технике: пополнение/погрузка/кулдаун — с сервера (PacketVehicleStatus). */
    private static void vehicleStatus(Minecraft mc) {
        ClientData.VehicleStatus st =
                ClientData.vehicleStatuses.get(mc.player.getVehicle().getId());
        if (st == null || System.currentTimeMillis() - st.receivedAt >= STATUS_FRESH_MS) return;
        int left = Math.max(0, st.secondsLeft - (int) ((System.currentTimeMillis() - st.receivedAt) / 1000L));
        String key =
                switch (st.kind) {
                    case PacketVehicleStatus.KIND_REARMING -> "gui.pwpwarfare.hud.veh.rearming";
                    case PacketVehicleStatus.KIND_REARM_COOLDOWN -> "gui.pwpwarfare.hud.veh.rearm_cooldown";
                    default -> null;
                };
        if (key == null) return;
        status = Component.translatable(key, left);
        statusColor = st.kind == PacketVehicleStatus.KIND_REARM_COOLDOWN ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT;
    }

    private static String myTeam(Minecraft mc) {
        return com.pigeostudios.pwp.warfare.util.Teams.of(mc.player);
    }

    private static boolean mine(String team, String my) {
        return team == null || team.isEmpty() || team.equals("NEUTRAL") || team.equalsIgnoreCase(my);
    }

    private static WarfareWorldData.VehicleRecord vehicleRecord(Entity en) {
        for (WarfareWorldData.VehicleRecord r : ClientData.clientVehicles) {
            if (r.uuid.equals(en.getRootVehicle().getUUID())) return r;
        }
        return null;
    }

    /** Своя мина: есть в списке техники своей команды (TM-62) или её ставил сам или сокомандник. */
    private static boolean ownMine(Minecraft mc, Entity en, String my) {
        WarfareWorldData.VehicleRecord r = vehicleRecord(en);
        if (r != null) return r.team.equalsIgnoreCase(my);
        if (!(en instanceof net.minecraft.world.entity.OwnableEntity o) || o.getOwnerUUID() == null) return false;
        if (o.getOwnerUUID().equals(mc.player.getUUID())) return true;
        var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(o.getOwnerUUID());
        if (info == null) return false;
        var team = mc.level.getScoreboard().getPlayersTeam(info.getProfile().getName());
        return team != null && team.getName().equalsIgnoreCase(my);
    }

    static LookPrompt.Target target(Minecraft mc) {
        HitResult hit = mc.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS) return LookPrompt.Target.NONE;
        String my = myTeam(mc);
        if (hit instanceof EntityHitResult eh) {
            Entity en = eh.getEntity();
            if (en instanceof SupplyCrateEntity crate) {
                materials = crate.getMaterials();
                ammoCrate = crate.isAmmoCrate();
                return LookPrompt.Target.SUPPLY_CRATE;
            }
            if (en instanceof Player p) {
                boolean ally = p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(my);
                return ally && ClientData.DOWNED_PLAYERS.contains(p.getId())
                        ? LookPrompt.Target.DOWNED_ALLY
                        : LookPrompt.Target.NONE;
            }
            // мины: подсказка только своей команде, про вражескую молчим
            if (com.pigeostudios.pwp.warfare.server.MineBurialService.kindOf(en) != null) {
                if (!ownMine(mc, en, my)) return LookPrompt.Target.NONE;
                return com.pigeostudios.pwp.warfare.client.ClientMineBurial.isBuried(en)
                        ? LookPrompt.Target.OWN_MINE_BURIED
                        : LookPrompt.Target.OWN_MINE;
            }
            WarfareWorldData.VehicleRecord r = vehicleRecord(en);
            if (r == null) return LookPrompt.Target.NONE;
            return mine(r.team, my) ? LookPrompt.Target.OWN_VEHICLE : LookPrompt.Target.ENEMY_VEHICLE;
        }
        BlockPos pos = ((BlockHitResult) hit).getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        if (state.getBlock() instanceof AmmoBagBlock) return LookPrompt.Target.AMMO_BAG;
        if (state.getBlock() instanceof MainSupplyBlock) return LookPrompt.Target.MAIN_SUPPLY;
        if (!EntrenchingToolItem.isWarfareConstruction(state)) return LookPrompt.Target.NONE;
        var be = mc.level.getBlockEntity(pos);
        boolean own = mine(EntrenchingToolItem.getStructureTeam(be), my);
        boolean built = EntrenchingToolItem.isConstructed(state);
        if (state.is(ModBlocks.HUB_BLOCK.get())) {
            if (be instanceof HubBlockEntity hub) fobHealth = hub.getHealthPercent();
            if (!built) return own ? LookPrompt.Target.OWN_BLUEPRINT : LookPrompt.Target.ENEMY_STRUCTURE;
            // запасы — из синка ФОБов своей команды (в теге блока их нет)
            var info = own ? com.pigeostudios.pwp.warfare.client.ClientData.hubAt(pos) : null;
            if (info != null) {
                materials = info.materials;
                ammo = info.ammo;
            }
            return own ? LookPrompt.Target.OWN_FOB : LookPrompt.Target.ENEMY_FOB;
        }
        if (!own) return LookPrompt.Target.ENEMY_STRUCTURE;
        return built ? LookPrompt.Target.OWN_STRUCTURE : LookPrompt.Target.OWN_BLUEPRINT;
    }

    static LookPrompt.Context context(Minecraft mc) {
        var held = mc.player.getMainHandItem();
        var id = ForgeRegistries.ITEMS.getKey(held.getItem());
        boolean revive = id != null && id.toString().equals(WarfareConfig.REVIVE_ITEM.get());
        boolean noKit = false;
        if (mc.hitResult instanceof EntityHitResult eh) {
            WarfareWorldData.VehicleRecord r = vehicleRecord(eh.getEntity());
            noKit = r != null
                    && CrewRules.isSpecialist(r.type)
                    && !CrewRules.hasCorrectKit(r.type, ClientData.myCurrentKit);
        }
        return new LookPrompt.Context(
                held.getItem() instanceof EntrenchingToolItem,
                held.isEmpty(),
                "Medic".equalsIgnoreCase(ClientData.myCurrentKit),
                revive,
                noKit,
                held.getItem() instanceof com.pigeostudios.pwp.medicine.item.BandageItem);
    }

    static Component key(Minecraft mc, LookPrompt.Key k) {
        Component use = com.pwp.coreclient.ui.KeyNames.of(mc.options.keyUse);
        return switch (k) {
            case USE -> use;
            case HOLD_USE -> Component.translatable("gui.pwpwarfare.prompt.key.hold", use);
            case HOLD_ATTACK -> Component.translatable(
                    "gui.pwpwarfare.prompt.key.hold", com.pwp.coreclient.ui.KeyNames.of(mc.options.keyAttack));
            case VEHICLE_MENU -> com.pwp.coreclient.ui.KeyNames.of(ModKeyBindings.VEHICLE_MENU_KEY);
            case DRAG -> shift(mc).copy().append("+").append(use);
        };
    }

    /** Присесть: обычный левый Shift подписываем коротко — «Shift слева+ПКМ» в плашке не читалось. */
    private static Component shift(Minecraft mc) {
        if (mc.options.keyShift.getKey().getValue() == InputConstants.KEY_LSHIFT) return Component.literal("Shift");
        return com.pwp.coreclient.ui.KeyNames.of(mc.options.keyShift);
    }

    /** Клавиша доп. действия: у кнопок мыши — коротко («ЛКМ»), без «держать» (плашка не влезала). */
    static Component altKey(Minecraft mc, LookPrompt.Key k) {
        if (k == LookPrompt.Key.HOLD_ATTACK) return com.pwp.coreclient.ui.KeyNames.of(mc.options.keyAttack);
        if (k == LookPrompt.Key.HOLD_USE) return com.pwp.coreclient.ui.KeyNames.of(mc.options.keyUse);
        return key(mc, k);
    }

    /** Иконка мыши для удержания ПКМ/ЛКМ, если действие назначено на кнопку мыши (иначе null). */
    static WarfareIcon mouseIcon(Minecraft mc, LookPrompt.Key k) {
        if (k == LookPrompt.Key.HOLD_USE
                && mc.options.keyUse.getKey().getType() == InputConstants.Type.MOUSE
                && mc.options.keyUse.getKey().getValue() == 1) {
            return WarfareIcon.MOUSE_RIGHT;
        }
        if (k == LookPrompt.Key.HOLD_ATTACK
                && mc.options.keyAttack.getKey().getType() == InputConstants.Type.MOUSE
                && mc.options.keyAttack.getKey().getValue() == 0) {
            return WarfareIcon.MOUSE_LEFT;
        }
        return null;
    }

    private static Component p(String suffix) {
        return Component.translatable("gui.pwpwarfare.prompt." + suffix);
    }

    /** «[клавиша] действие» — клавиша цветом акцента ПЕРЕД действием (раньше главная клавиша стояла справа в конце). */
    public static net.minecraft.network.chat.MutableComponent keyed(Component key, Component action, int accent) {
        return Component.translatable(
                "gui.pwpwarfare.prompt.keyed",
                Component.literal("[").append(key).append("]").withStyle(s -> s.withColor(accent)),
                action);
    }

    /** «[ПКМ] Сесть · [J] Меню техники · …» и, если нужно, «· Материалы: N». */
    static Component title(Minecraft mc, LookPrompt.Prompt pr, int mats) {
        int accent = pr.warn() ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT;
        net.minecraft.network.chat.MutableComponent t =
                pr.key() == null ? p(pr.action()).copy() : keyed(key(mc, pr.key()), p(pr.action()), accent);
        if (pr.altAction() != null) {
            t.append(Component.translatable("gui.pwpwarfare.prompt.sep"))
                    .append(
                            pr.altKey() == null
                                    ? p(pr.altAction())
                                    : keyed(altKey(mc, pr.altKey()), p(pr.altAction()), accent));
        }
        if (pr.alt2Action() != null) {
            t.append(Component.translatable("gui.pwpwarfare.prompt.sep"))
                    .append(keyed(key(mc, pr.alt2Key()), p(pr.alt2Action()), accent));
        }
        if (pr.materials() && mats >= 0) {
            // ФОБ — оба пула; ящик — его вид (стройка или боеприпасы)
            if (ammo >= 0) t.append(Component.translatable("gui.pwpwarfare.prompt.fob_points", mats, ammo));
            else if (ammoCrate) t.append(Component.translatable("gui.pwpwarfare.prompt.crate_ammo", mats));
            else t.append(Component.translatable("gui.pwpwarfare.prompt.materials", mats));
        }
        if (fobHealth < 100) t.append(Component.translatable("gui.pwpwarfare.prompt.fob_health", fobHealth));
        return t;
    }

    private static void revivePlate(net.minecraft.client.gui.GuiGraphics g, Minecraft mc, ClientRevive.Revive r) {
        var target = mc.level == null ? null : mc.level.getEntity(r.target());
        WHud.contextPlate(
                g,
                PWPTheme.Fonts.display(),
                WHud.CTX_LOOK_AT,
                WarfareIcon.PLUS,
                Component.translatable(
                        "gui.pwpwarfare.prompt.reviving",
                        target == null ? "?" : target.getScoreboardName(),
                        r.percent()),
                "",
                WTheme.HUD_MEDIC,
                r.percent() / 100F,
                WTheme.HUD_MEDIC,
                1F);
    }

    private static void onHud(RenderGuiOverlayEvent.Post e) {
        if (!e.getOverlay().id().equals(VanillaGuiOverlay.CHAT_PANEL.id())) return;
        Minecraft mc = Minecraft.getInstance();
        if (reviving != null) {
            revivePlate(e.getGuiGraphics(), mc, reviving);
            return;
        }
        if (prompt == null && status == null) return;
        if (status != null) {
            WHud.contextPlate(
                    e.getGuiGraphics(),
                    PWPTheme.Fonts.display(),
                    WHud.CTX_LOOK_AT,
                    WarfareIcon.VEHICLE,
                    status,
                    "",
                    statusColor,
                    -1F,
                    statusColor,
                    1F);
            return;
        }
        int accent = prompt.warn() ? WTheme.HUD_DANGER : PWPTheme.Colors.ACCENT;
        // клавиши — в тексте перед каждым действием; иконка — мышь (ПКМ/ЛКМ) или метка
        WarfareIcon icon = prompt.key() == null ? null : mouseIcon(mc, prompt.key());
        if (icon == null) icon = prompt.warn() ? WarfareIcon.TARGET : WarfareIcon.MARKER;
        WHud.contextPlate(
                e.getGuiGraphics(),
                PWPTheme.Fonts.display(),
                WHud.CTX_LOOK_AT,
                icon,
                title(mc, prompt, materials),
                "",
                accent,
                -1F,
                accent,
                1F);
    }
}
