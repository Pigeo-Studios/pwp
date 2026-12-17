package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.entity.SupplyCrateEntity;
import com.pwp.api.util.PlayerFeedback;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.network.NetworkEvent.Context;
import net.minecraftforge.registries.ForgeRegistries;

// Пакет запроса боеприпасов из ящика снабжения (SupplyCrate)
// Позволяет пополнить кит или взять тяжёлые боеприпасы
public class PacketRequestCrateAmmo {
    private final int entityId;
    private final int type;

    public PacketRequestCrateAmmo(int entityId, int type) {
        this.entityId = entityId;
        this.type = type;
    }

    public static void encode(PacketRequestCrateAmmo msg, FriendlyByteBuf buf) {
        buf.writeInt(msg.entityId);
        buf.writeInt(msg.type);
    }

    public static PacketRequestCrateAmmo decode(FriendlyByteBuf buf) {
        return new PacketRequestCrateAmmo(buf.readInt(), buf.readInt());
    }

    // Проверяет наличие ящика, дистанцию, стоимость и выдаёт предметы
    public static void handle(PacketRequestCrateAmmo msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player != null) {
                if (player.level().getEntity(msg.entityId) instanceof SupplyCrateEntity crate) {
                    if (!(player.distanceToSqr(crate) > 64.0)) {
                        if (!PacketRequestAmmo.canResupply(player)) return;
                        if (!PacketRequestAmmo.sameTeam(player, crate.getTeamOwner())) {
                            PlayerFeedback.deny(player, "pwpwarfare.msg.crate.enemy");
                            return;
                        }
                        if (!crate.isAmmoCrate()) {
                            // ящик стройматериалов — для ФОБа и стройки, не для патронов
                            com.pwp.api.util.PlayerFeedback.deny(player, "pwpwarfare.msg.crate.build_only");
                            return;
                        }
                        int cost = 0;
                        switch (msg.type) {
                            case 0:
                                cost = (Integer) WarfareConfig.HUB_RESUPPLY_COST.get();
                                break;
                            case 3:
                                cost = 20;
                                break;
                            case 4:
                                cost = 50;
                        }

                        if (msg.type == 0) {
                            // как в Squad: цена по роли, частично — если в ящике мало
                            var r = ResupplyHandler.refillKit(player, crate.getMaterials());
                            if (r.denyKey() == null && r.spend() > 0) {
                                crate.setMaterials(Math.max(0, crate.getMaterials() - r.spend()));
                            }
                            ResupplyHandler.tellRefill(player, r);
                        } else if (!player.isCreative() && crate.getMaterials() < cost) {
                            PlayerFeedback.deny(player, "pwpwarfare.msg.resupply.crate_not_enough", cost);
                        } else {
                            boolean success = false;
                            if (msg.type == 3) {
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
                                    crate.setMaterials(0);
                                }

                                player.displayClientMessage(
                                        Component.translatable("pwpwarfare.msg.resupply.heavy_done")
                                                .withStyle(ChatFormatting.GREEN),
                                        true);
                            }
                        }
                    } else {
                        // далеко от ящика (дальше 8 блоков) — причина, а не тишина
                        PlayerFeedback.deny(player, "pwpwarfare.msg.build.too_far");
                    }
                } else {
                    // ящик успели разобрать/уничтожить, пока было открыто меню
                    PlayerFeedback.deny(player, "pwpwarfare.msg.crate.gone");
                }
            }
        });
        ctx.get().setPacketHandled(true);
    }
}
