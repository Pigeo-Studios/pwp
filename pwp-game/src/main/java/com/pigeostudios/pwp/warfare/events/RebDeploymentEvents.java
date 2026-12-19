package com.pigeostudios.pwp.warfare.events;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import java.util.Set;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

// Гейтинг РЭБ (uncomplicated-fpv reb / reb_mini):
// - Прямое использование предмета (мгновенный спавн) ЗАБЛОКИРОВАНО —
//   РЭБ строится только через рацию (блюпринт + лопата).
// - Снифт+ПКМ: демонтаж своей командой БЕЗ возврата предмета (штатный
//   UFPV-возврат блокируется). Чужой команде — запрещено.
// - Обычный ПКМ (вкл/выкл глушилки): только своей команде.
// Подписка на шину Forge: раньше аннотации не было — правила РЭБ НЕ работали (найдено аудитом 18.11.2026)
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(
        modid = "pwpwarfare",
        bus = net.minecraftforge.fml.common.Mod.EventBusSubscriber.Bus.FORGE)
public class RebDeploymentEvents {
    // ретранслятор связи дронов — та же установка: только стройкой, разбор и вкл/выкл — своей командой
    private static final Set<String> REB_ITEMS =
            Set.of("uncomplicatedfpv:reb", "uncomplicatedfpv:reb_mini", "uncomplicatedfpv:drone_relay");
    private static final Set<String> REB_ENTITIES =
            Set.of("uncomplicatedfpv:reb", "uncomplicatedfpv:reb_mini", "uncomplicatedfpv:drone_relay");

    private RebDeploymentEvents() {}

    /** Ключ сообщения: у ретранслятора свои слова («ретранслятор», не «РЭБ»). */
    private static String msg(ResourceLocation id, String what) {
        return (id.getPath().equals("drone_relay") ? "pwpwarfare.msg.relay." : "pwpwarfare.msg.reb.") + what;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (player == null) return;
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty()) return;
        ResourceLocation itemId = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (itemId == null || !REB_ITEMS.contains(itemId.toString())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!event.getLevel().isClientSide && player instanceof ServerPlayer sp) {
            sp.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(msg(itemId, "build_only"))
                            .withStyle(net.minecraft.ChatFormatting.RED),
                    true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        Player player = event.getEntity();
        if (player == null) return;
        Entity target = event.getTarget();
        if (target == null) return;
        ResourceLocation eid = ForgeRegistries.ENTITY_TYPES.getKey(target.getType());
        if (eid == null || !REB_ENTITIES.contains(eid.toString())) return;

        String rebTeam = WarfareData.of(target).getString(WarfareKeys.VEHICLE_TEAM);
        String playerTeam = player.getTeam() != null ? player.getTeam().getName() : "NEUTRAL";
        boolean ownTeam = player.isCreative()
                || rebTeam.isEmpty()
                || rebTeam.equals("NEUTRAL")
                || rebTeam.equalsIgnoreCase(playerTeam);

        // Снифт+ПКМ: демонтаж (своя команда) / запрет (чужая). Штатный возврат предмета не сработает.
        if (player.isShiftKeyDown()) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (!event.getLevel().isClientSide) {
                ServerLevel level = (ServerLevel) event.getLevel();
                if (ownTeam) {
                    level.sendParticles(
                            ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            target.getX(),
                            target.getY() + 0.5,
                            target.getZ(),
                            15,
                            0.4,
                            0.3,
                            0.4,
                            0.02);
                    level.playSound(
                            null,
                            target.getX(),
                            target.getY(),
                            target.getZ(),
                            SoundEvents.ANVIL_BREAK,
                            SoundSource.BLOCKS,
                            1.0F,
                            1.0F);
                    target.remove(Entity.RemovalReason.DISCARDED);
                    if (player instanceof ServerPlayer sp) {
                        sp.displayClientMessage(
                                net.minecraft.network.chat.Component.translatable(msg(eid, "dismantled"))
                                        .withStyle(net.minecraft.ChatFormatting.GREEN),
                                true);
                    }
                } else if (player instanceof ServerPlayer sp) {
                    sp.displayClientMessage(
                            net.minecraft.network.chat.Component.translatable(msg(eid, "enemy"))
                                    .withStyle(net.minecraft.ChatFormatting.RED),
                            true);
                }
            }
            return;
        }

        // Обычный ПКМ (вкл/выкл): только своя команда; свой — пропускаем в UFPV (toggle).
        if (!ownTeam) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            if (!event.getLevel().isClientSide && player instanceof ServerPlayer sp) {
                sp.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable(msg(eid, "enemy"))
                                .withStyle(net.minecraft.ChatFormatting.RED),
                        true);
            }
        }
    }
}
