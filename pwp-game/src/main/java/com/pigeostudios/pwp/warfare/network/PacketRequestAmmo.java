package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.network.NetworkEvent.Context;
import net.minecraftforge.registries.ForgeRegistries;

// Пакет запроса боеприпасов из хаба (FOB)
// Поддерживает пополнение кита, боеприпасы для M2, АГС, миномёта и TOW
public class PacketRequestAmmo {
    private final BlockPos pos;
    private final int type;

    public PacketRequestAmmo(BlockPos pos, int type) {
        this.pos = pos;
        this.type = type;
    }

    /** Цена ящика к АГС-30 и M2, боеприпасы ФОБа. */
    public static final int AGS_COST = 20;

    public static final int M2_COST = 15;

    /** Цена пачки патронов к АГС-17 / ДШК из пака FCP (боеприпасы ФОБа). */
    public static final int FCP_AMMO_COST = 15;

    public static void encode(PacketRequestAmmo msg, FriendlyByteBuf buf) {
        buf.writeBlockPos(msg.pos);
        buf.writeInt(msg.type);
    }

    public static PacketRequestAmmo decode(FriendlyByteBuf buf) {
        return new PacketRequestAmmo(buf.readBlockPos(), buf.readInt());
    }

    // Обрабатывает запрос: проверяет дистанцию, стоимость, кулдаун и выдаёт предметы
    /** Живой, не раненый, не заморожен паузой — может брать патроны у рации или ящика. */
    static boolean canResupply(ServerPlayer player) {
        if (player.isDeadOrDying() || player.isSpectator()) return false;
        if (WarfareData.of(player).getBoolean(WarfareKeys.IS_DOWNED)) return false;
        if (com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isFrozen(player)) {
            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.pause.denied");
            return false;
        }
        return true;
    }

    /** Команда игрока совпадает с командой постройки (творческий — модератор, ему можно). */
    static boolean sameTeam(ServerPlayer player, String team) {
        if (player.isCreative() || "NEUTRAL".equalsIgnoreCase(team)) return true;
        return player.getTeam() != null
                && team != null
                && player.getTeam().getName().equalsIgnoreCase(team);
    }

    public static void handle(PacketRequestAmmo msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                if (!(player.distanceToSqr(msg.pos.getX(), msg.pos.getY(), msg.pos.getZ()) > 64.0)) {
                    if (player.level().getBlockEntity(msg.pos) instanceof HubBlockEntity hub) {
                        // клиенту не доверяем: живой, не раненый, не на паузе и только у своей рации
                        if (!canResupply(player)) return;
                        if (!sameTeam(player, hub.getTeam())) {
                            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.hub.enemy_access");
                            return;
                        }
                        // ящики к старым M2 и АГС-30 заменены патронами к установкам FCP (ракеты ПТРК — прежние)
                        if ((msg.type == 1 || msg.type == 2)
                                && com.pigeostudios.pwp.warfare.server.FcpEmplacements.available()) {
                            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.build.replaced");
                            return;
                        }
                        // горящая рация (Squad: на нуле, ждёт ремонта) не пополняет
                        if (hub.isBurning()) {
                            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.fob.not_operational");
                            return;
                        }
                        int cost = 0;
                        int cooldownTime = 0;
                        boolean isOnCooldown = false;
                        switch (msg.type) {
                            case 0:
                                String pendingKit = WarfareData.of(player).getString(WarfareKeys.PENDING_KIT);
                                String currentKitName = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
                                boolean hasPending = !pendingKit.isEmpty();
                                String targetKit = hasPending ? pendingKit : currentKitName;
                                if (!targetKit.isEmpty() && !targetKit.equals("Unassigned")) {
                                    WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
                                    if (hasPending) {
                                        // смена роли на ФОБе — как пополнение по цене новой роли
                                        int pc = com.pigeostudios.pwp.warfare.build.FobSupply.roleCost(pendingKit);
                                        if (!player.isCreative() && hub.getAmmo() < pc) {
                                            com.pwp.api.util.PlayerFeedback.deny(
                                                    player, "pwpwarfare.msg.resupply.not_enough", pc);
                                            return;
                                        }
                                        ResupplyHandler.tryApplyPendingKit(player, data);
                                        if (!player.isCreative()) hub.consumeAmmo(pc);
                                        player.displayClientMessage(
                                                Component.translatable("pwpwarfare.msg.resupply.kit_new", pc)
                                                        .withStyle(ChatFormatting.GREEN),
                                                true);
                                        return;
                                    }
                                    // как в Squad: без кулдауна, цена по роли, частично — если боеприпасов мало
                                    var r = ResupplyHandler.refillKit(player, hub.getAmmo());
                                    if (r.denyKey() == null && r.spend() > 0) hub.consumeAmmo(r.spend());
                                    ResupplyHandler.tellRefill(player, r);
                                    return;
                                }

                                PlayerFeedback.deny(player, "pwpwarfare.msg.kit.not_equipped");
                                return;
                            case 1:
                                cost = AGS_COST;
                                cooldownTime = 1200;
                                isOnCooldown = hub.cooldownAGS > 0;
                                break;
                            case 2:
                                cost = M2_COST;
                                cooldownTime = 1200;
                                isOnCooldown = hub.cooldownM2 > 0;
                                break;
                            case 3:
                                cost = 20;
                                cooldownTime = 1200;
                                if (hub.cooldownMortar > 0) {
                                    isOnCooldown = true;
                                }
                                break;
                            case 5:
                            case 6:
                                // патроны к установкам Frontline Combat Pack: 5 — гранаты 40 мм (АГС-17), 6 — тяжёлые
                                // (ДШК)
                                cost = FCP_AMMO_COST;
                                break;
                            case 4:
                                cost = 50;
                                cooldownTime = 2400;
                                if (hub.cooldownTOW > 0) {
                                    isOnCooldown = true;
                                }
                        }

                        if (!player.isCreative() && isOnCooldown) {
                            PlayerFeedback.deny(player, "pwpwarfare.msg.resupply.supply_cooldown");
                            return;
                        }

                        if (!player.isCreative() && hub.getAmmo() < cost) {
                            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.resupply.not_enough", cost);
                            return;
                        }

                        boolean success = false;
                        if (msg.type == 1 || msg.type == 2) {
                            giveGunAmmo(player, msg.type == 2);
                            success = true;
                        } else if (msg.type == 3) {
                            Item mortarItem = (Item) ForgeRegistries.ITEMS.getValue(
                                    new ResourceLocation("superbwarfare", "mortar_shell"));
                            if (mortarItem == null || mortarItem == Items.AIR) {
                                mortarItem = Items.ARROW;
                            }

                            ItemStack stack = new ItemStack(mortarItem, 8);
                            if (player.getInventory().add(stack)) {
                                success = true;
                            } else {
                                player.drop(stack, false);
                            }

                            success = true;
                        } else if (msg.type == 5 || msg.type == 6) {
                            success = giveFcpAmmo(player, msg.type == 5);
                        } else if (msg.type == 4) {
                            Item towItem = (Item) ForgeRegistries.ITEMS.getValue(
                                    new ResourceLocation("superbwarfare", "medium_anti_ground_missile"));
                            if (towItem == null || towItem == Items.AIR) {
                                towItem = Items.SPECTRAL_ARROW;
                            }

                            ItemStack stack = new ItemStack(towItem, 2);
                            if (player.getInventory().add(stack)) {
                                success = true;
                            } else {
                                player.drop(stack, false);
                            }

                            success = true;
                        }

                        if (success) {
                            if (!player.isCreative()) {
                                hub.consumeAmmo(cost);
                                hub.setCooldown(msg.type, cooldownTime);
                            }

                            player.displayClientMessage(
                                    Component.translatable("pwpwarfare.msg.resupply.done", cost)
                                            .withStyle(ChatFormatting.GREEN),
                                    true);
                            player.level().sendBlockUpdated(msg.pos, hub.getBlockState(), hub.getBlockState(), 3);
                        }
                    }
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }

    /** Патроны SBW, которыми заряжаются установки FCP: гранаты 40 мм (АГС-17) или тяжёлые (ДШК). */
    private static boolean giveFcpAmmo(ServerPlayer player, boolean grenades) {
        Item item = ForgeRegistries.ITEMS.getValue(
                new ResourceLocation("superbwarfare", grenades ? "grenade_40mm" : "heavy_ammo"));
        if (item == null || item == Items.AIR) return false;
        ItemStack stack = new ItemStack(item, grenades ? 32 : 64);
        if (!player.getInventory().add(stack)) player.drop(stack, false);
        return true;
    }

    /** Полный ящик к станковому оружию (тяжёлый предмет: несут медленно, ставят на землю ПКМ). */
    private static void giveGunAmmo(ServerPlayer player, boolean m2) {
        net.minecraft.world.item.ItemStack stack = new net.minecraft.world.item.ItemStack(
                m2
                        ? com.pigeostudios.pwp.warfare.item.ModItems.M2_AMMO.get()
                        : com.pigeostudios.pwp.warfare.item.ModItems.AGS_AMMO.get());
        if (m2) {
            com.pigeostudios.pwp.warfare.item.M2AmmoItem.setAmmo(stack, 200);
        } else {
            com.pigeostudios.pwp.warfare.item.AGSAmmoItem.setAmmo(
                    stack, com.pigeostudios.pwp.warfare.item.AGSAmmoItem.MAX_AMMO);
        }
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }
}
