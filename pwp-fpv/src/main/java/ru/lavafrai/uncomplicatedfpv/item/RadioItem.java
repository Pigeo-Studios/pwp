package ru.lavafrai.uncomplicatedfpv.item;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Item.Properties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.entity.Shahed136Entity;
import ru.lavafrai.uncomplicatedfpv.network.ModNetworking;
import ru.lavafrai.uncomplicatedfpv.network.OpenRadioScreenPacket;

public final class RadioItem extends Item {
    @NotNull
    public static final RadioItem.Companion Companion = new RadioItem.Companion();

    @NotNull
    public static final String TAG_LINKED = "Linked";

    @NotNull
    public static final String TAG_LINKED_SHAHED_UUID = "LinkedShahedUUID";

    @NotNull
    public static final String TAG_TARGET_X = "TargetX";

    @NotNull
    public static final String TAG_TARGET_Y = "TargetY";

    @NotNull
    public static final String TAG_TARGET_Z = "TargetZ";

    @NotNull
    public static final String TAG_DRONE_X = "DroneX";

    @NotNull
    public static final String TAG_DRONE_Y = "DroneY";

    @NotNull
    public static final String TAG_DRONE_Z = "DroneZ";

    @NotNull
    public static final String TAG_DRONE_LAUNCHED = "DroneLaunched";

    public RadioItem(@NotNull Properties properties) {
        super(properties);
    }

    @NotNull
    @Override
    public InteractionResultHolder<ItemStack> use(
            @NotNull Level level, @NotNull Player player, @NotNull InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer) {
            CompoundTag tag = stack.getOrCreateTag();
            if (tag.getBoolean("Linked")) {
                String shahedUuid = tag.getString("LinkedShahedUUID");
                if (shahedUuid.length() > 0) {
                    Shahed136Entity shahed = this.findShahed(level, shahedUuid);
                    if (shahed != null && !shahed.isLaunched()) {
                        ModNetworking.sendToPlayer(
                                (ServerPlayer) player,
                                new OpenRadioScreenPacket(
                                        shahed.getId(),
                                        (int) tag.getFloat("TargetX"),
                                        (int) tag.getFloat("TargetY"),
                                        (int) tag.getFloat("TargetZ"),
                                        (int) shahed.getX(),
                                        (int) shahed.getY(),
                                        (int) shahed.getZ()));
                        InteractionResultHolder var10000 = InteractionResultHolder.success(stack);
                        return var10000;
                    }

                    if (shahed == null && !shahedSurelyGone(level, tag)) {
                        // PWP: Шахед просто не прогружен (далеко, перезаход) — привязку не стираем
                        ((ServerPlayer) player)
                                .displayClientMessage(
                                        Component.translatable("item.uncomplicatedfpv.radio.too_far")
                                                .withStyle(ChatFormatting.RED),
                                        true);
                    } else if (shahed == null) {
                        tag.putBoolean("Linked", false);
                        tag.putString("LinkedShahedUUID", "");
                        ((ServerPlayer) player)
                                .displayClientMessage(
                                        Component.translatable("item.uncomplicatedfpv.radio.shahed_not_found")
                                                .withStyle(ChatFormatting.RED),
                                        true);
                    } else {
                        ((ServerPlayer) player)
                                .displayClientMessage(
                                        Component.translatable("item.uncomplicatedfpv.radio.already_launched")
                                                .withStyle(ChatFormatting.YELLOW),
                                        true);
                    }
                }
            } else {
                ((ServerPlayer) player)
                        .displayClientMessage(
                                Component.translatable("item.uncomplicatedfpv.radio.not_linked")
                                        .withStyle(ChatFormatting.GRAY),
                                true);
            }
        }

        InteractionResultHolder var8 = InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        return var8;
    }

    @NotNull
    @Override
    public InteractionResult interactLivingEntity(
            @NotNull ItemStack stack,
            @NotNull Player player,
            @NotNull LivingEntity target,
            @NotNull InteractionHand hand) {
        return InteractionResult.PASS;
    }

    private final Shahed136Entity findShahed(Level level, String uuid) {
        Shahed136Entity var3;
        try {
            Entity var6 = (level instanceof ServerLevel ? (ServerLevel) level : null) != null
                    ? (level instanceof ServerLevel ? (ServerLevel) level : null).getEntity(UUID.fromString(uuid))
                    : null;
            var3 = var6 instanceof Shahed136Entity ? (Shahed136Entity) var6 : null;
        } catch (IllegalArgumentException var5) {
            var3 = null;
        }

        return var3;
    }

    @Override
    public void inventoryTick(
            @NotNull ItemStack stack, @NotNull Level level, @NotNull Entity entity, int slotId, boolean isSelected) {
        super.inventoryTick(stack, level, entity, slotId, isSelected);
        CompoundTag tag = stack.getTag();
        if (!level.isClientSide && level.getGameTime() % 10L == 0L && tag != null && tag.getBoolean("Linked")) {
            String var10002 = tag.getString("LinkedShahedUUID");
            Shahed136Entity shahed = this.findShahed(level, var10002);
            if (shahed != null) {
                // PWP (античит): NBT предмета в руке уходит всем, кто видит игрока, при каждом изменении. Раньше сюда
                // раз в 10 тиков писались цель и позиция летящего Шахеда — враг видел точку удара. Теперь — только
                // позиция стоящего Шахеда (и только при изменении) и флаг запуска; цель после запуска не пишется.
                if (!shahed.isLaunched()) {
                    putIfChanged(tag, "DroneX", (float) shahed.getX());
                    putIfChanged(tag, "DroneY", (float) shahed.getY());
                    putIfChanged(tag, "DroneZ", (float) shahed.getZ());
                }
                if (tag.getBoolean("DroneLaunched") != shahed.isLaunched()) {
                    tag.putBoolean("DroneLaunched", shahed.isLaunched());
                }
            } else if (shahedSurelyGone(level, tag)) {
                tag.putBoolean("Linked", false);
                tag.putString("LinkedShahedUUID", "");
                Player var10000 = entity instanceof Player ? (Player) entity : null;
                if ((entity instanceof Player ? (Player) entity : null) != null) {
                    var10000.displayClientMessage(
                            Component.translatable("item.uncomplicatedfpv.radio.unlinked")
                                    .withStyle(ChatFormatting.YELLOW),
                            true);
                }
            }
        }
    }

    private static void putIfChanged(CompoundTag tag, String key, float value) {
        if (!tag.contains(key) || tag.getFloat(key) != value) tag.putFloat(key, value);
    }

    /**
     * Шахеда точно нет (взорвался, подобран), а не просто выгружен: запущенный держит свои чанки сам, стоящий —
     * нет, тогда смотрим, прогружен ли чанк, где он стоял.
     */
    private static boolean shahedSurelyGone(Level level, CompoundTag tag) {
        if (tag.getBoolean("DroneLaunched")) return true;
        if (!tag.contains("DroneX")) return true;
        BlockPos pos = BlockPos.containing(tag.getFloat("DroneX"), tag.getFloat("DroneY"), tag.getFloat("DroneZ"));
        return level.isLoaded(pos);
    }

    /** NBT меняется на сервере (флаг запуска) — рука не должна «передёргиваться» от этого. */
    @Override
    public boolean shouldCauseReequipAnimation(
            @NotNull ItemStack oldStack, @NotNull ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(oldStack, newStack);
    }

    @Override
    public void appendHoverText(
            @NotNull ItemStack stack,
            @Nullable Level level,
            @NotNull List<Component> tooltip,
            @NotNull TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        CompoundTag tag = stack.getTag();
        if (tag != null && tag.getBoolean("Linked")) {
            boolean launched = tag.getBoolean("DroneLaunched");
            tooltip.add(
                    launched
                            ? Component.translatable("item.uncomplicatedfpv.radio.tooltip.status.launched")
                                    .withStyle(ChatFormatting.GREEN)
                            : Component.translatable("item.uncomplicatedfpv.radio.tooltip.status.waiting")
                                    .withStyle(ChatFormatting.YELLOW));
            // PWP: после запуска цель и позиция в пульт не пишутся (см. inventoryTick) — показываем только до запуска
            if (!launched) {
                float droneX = tag.getFloat("DroneX");
                float droneY = tag.getFloat("DroneY");
                float droneZ = tag.getFloat("DroneZ");
                Collection targetX = tooltip;
                Object[] targetY = new Object[1];
                Object[] targetZ = new Object[] {(int) droneX, (int) droneY, (int) droneZ};
                targetY[0] = Component.translatable("text.uncomplicatedfpv.coordinates", targetZ)
                        .withStyle(ChatFormatting.WHITE);
                MutableComponent var20 = Component.translatable("item.uncomplicatedfpv.radio.tooltip.drone", targetY)
                        .withStyle(ChatFormatting.GRAY);
                targetX.add(var20);
                float targetXx = tag.getFloat("TargetX");
                float targetYx = tag.getFloat("TargetY");
                float targetZx = tag.getFloat("TargetZ");
                Collection dx = tooltip;
                Object[] dy = new Object[1];
                Object[] dz = new Object[] {(int) targetXx, (int) targetYx, (int) targetZx};
                dy[0] = Component.translatable("text.uncomplicatedfpv.coordinates", dz)
                        .withStyle(ChatFormatting.RED);
                MutableComponent var24 = Component.translatable(
                                "item.uncomplicatedfpv.radio.tooltip.target_position", dy)
                        .withStyle(ChatFormatting.GRAY);
                dx.add(var24);
            }
        } else {
            tooltip.add(Component.translatable("item.uncomplicatedfpv.radio.tooltip.not_linked")
                    .withStyle(ChatFormatting.DARK_GRAY));
        }

        tooltip.add(Component.empty());
        tooltip.add(Component.translatable("item.uncomplicatedfpv.radio.tooltip.link_instruction")
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("item.uncomplicatedfpv.radio.tooltip.unlink_instruction")
                .withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("item.uncomplicatedfpv.radio.tooltip.open_instruction")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public boolean isFoil(@NotNull ItemStack stack) {
        CompoundTag var10000 = stack.getTag();
        return var10000 != null ? var10000.getBoolean("Linked") : false;
    }

    @NotNull
    public static final InteractionResult onInteractWithShahed(
            @NotNull Player player, @NotNull Shahed136Entity shahed, @NotNull ItemStack radioStack) {
        return Companion.onInteractWithShahed(player, shahed, radioStack);
    }

    public static final class Companion {
        private Companion() {}

        @NotNull
        public final InteractionResult onInteractWithShahed(
                @NotNull Player player, @NotNull Shahed136Entity shahed, @NotNull ItemStack radioStack) {
            if (player.level().isClientSide) {
                return InteractionResult.SUCCESS;
            } else {
                CompoundTag tag = radioStack.getOrCreateTag();
                if (player.isShiftKeyDown()) {
                    tag.putBoolean("Linked", false);
                    tag.putString("LinkedShahedUUID", "");
                    shahed.setLinkedRadioUUID("");
                    player.displayClientMessage(
                            Component.translatable("item.uncomplicatedfpv.radio.unlinked")
                                    .withStyle(ChatFormatting.YELLOW),
                            true);
                } else if (shahed.getOwnerUUID() != null
                        && !shahed.getOwnerUUID().equals(player.getUUID())) {
                    // PWP: к чужому Шахеду пульт не привязать (иначе чужой пульт видел его позицию)
                    player.displayClientMessage(
                            Component.translatable("item.uncomplicatedfpv.radio.not_owner")
                                    .withStyle(ChatFormatting.RED),
                            true);
                } else {
                    tag.putBoolean("Linked", true);
                    tag.putString("LinkedShahedUUID", shahed.getStringUUID());
                    tag.putFloat("TargetX", (float) player.getX());
                    tag.putFloat("TargetY", (float) player.getY());
                    tag.putFloat("TargetZ", (float) player.getZ());
                    String var6 = tag.hasUUID("RadioUUID")
                            ? tag.getUUID("RadioUUID").toString()
                            : UUID.randomUUID().toString();
                    shahed.setLinkedRadioUUID(var6);
                    player.displayClientMessage(
                            Component.translatable("item.uncomplicatedfpv.radio.linked")
                                    .withStyle(ChatFormatting.GREEN),
                            true);
                }

                return InteractionResult.SUCCESS;
            }
        }
    }
}
