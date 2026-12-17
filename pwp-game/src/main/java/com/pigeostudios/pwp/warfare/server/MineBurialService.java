package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.build.MineBurial;
import com.pigeostudios.pwp.warfare.client.ClientMineBurial;
import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pwp.api.net.Net;
import com.pwp.api.time.GameClock;
import com.pwp.api.util.PlayerFeedback;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Сервер прикапывания мин (правила — {@link MineBurial}): клиент, пока зажат ПКМ лопатой по мине, шлёт {@link Dig}
 * раз в тик; сервер сам проверяет лопату, дистанцию, чья мина и грунт. Метка лежит в данных мины (переживает
 * перезагрузку чанка), клиентам уходит {@link Buried} — они уже видят саму мину, нового он им не раскрывает.
 */
@Mod.EventBusSubscriber(modid = "pwpwarfare")
public final class MineBurialService {
    private MineBurialService() {}

    private static final double REACH_SQ = 5.5 * 5.5;
    /** Пауза дольше — удержание начато заново. */
    private static final int GAP_TICKS = 10;

    private record Progress(long lastTick, int ticks) {}

    private static final Map<UUID, Progress> PROGRESS = new HashMap<>();
    private static final Map<UUID, Long> LAST_PLAYER_TICK = new HashMap<>();

    public record Dig(int entityId) implements Net.C2S {
        public static void encode(Dig m, FriendlyByteBuf b) {
            b.writeVarInt(m.entityId);
        }

        public static Dig decode(FriendlyByteBuf b) {
            return new Dig(b.readVarInt());
        }

        @Override
        public void handle(ServerPlayer sender) {
            dig(sender, entityId);
        }
    }

    public record Buried(int entityId) implements Net.S2C {
        public static void encode(Buried m, FriendlyByteBuf b) {
            b.writeVarInt(m.entityId);
        }

        public static Buried decode(FriendlyByteBuf b) {
            return new Buried(b.readVarInt());
        }

        @Override
        public void handleClient() {
            ClientMineBurial.add(entityId);
        }
    }

    public static MineBurial.Kind kindOf(Entity e) {
        var id = ForgeRegistries.ENTITY_TYPES.getKey(e.getType());
        return id == null ? null : MineBurial.Kind.of(id.toString());
    }

    static void dig(ServerPlayer p, int entityId) {
        if (!(p.getMainHandItem().getItem() instanceof EntrenchingToolItem)) return; // битый ввод — молча
        // мёртвый, раненый, наблюдатель не копает — молча, как PacketBuildRequest (меню у них закрыто)
        if (p.isSpectator() || p.isDeadOrDying() || com.pigeostudios.pwp.warfare.util.Downed.is(p)) return;
        ServerLevel level = p.serverLevel();
        Entity mine = level.getEntity(entityId);
        if (mine == null || !mine.isAlive() || kindOf(mine) == null) return;
        if (p.getEyePosition().distanceToSqr(mine.position()) > REACH_SQ) return;
        long now = GameClock.serverTicks(p.server);
        // устаревшие записи (мина исчезла, игрок ушёл) — как их отсутствие: прогресс после паузы > GAP_TICKS и так
        // с нуля, а «fresh» для last == null то же, что для now - last > GAP_TICKS
        PROGRESS.values().removeIf(pr -> now - pr.lastTick() > GAP_TICKS);
        LAST_PLAYER_TICK.values().removeIf(t -> now - t > GAP_TICKS);
        Long last = LAST_PLAYER_TICK.put(p.getUUID(), now);
        if (last != null && last == now) return;
        // причину отказа — один раз на удержание, а не каждый тик
        boolean fresh = last == null || now - last > GAP_TICKS;
        if (MatchPauseGuard.isFrozen(p)) {
            if (fresh) PlayerFeedback.deny(p, "pwpwarfare.pause.denied");
            return;
        }
        BlockPos below = BlockPos.containing(mine.getX(), mine.getY() - 0.1, mine.getZ());
        BlockState ground = level.getBlockState(below);
        MineBurial.Deny deny = MineBurial.check(
                isOwn(p, mine), WarfareData.of(mine).getBoolean(WarfareKeys.MINE_BURIED), settled(mine), soft(ground));
        if (deny != null) {
            if (fresh) PlayerFeedback.deny(p, "pwpwarfare.mine." + deny.key);
            return;
        }
        Progress pr = PROGRESS.get(mine.getUUID());
        int ticks = pr == null || now - pr.lastTick() > GAP_TICKS ? 0 : pr.ticks();
        ticks += p.isCreative() ? MineBurial.TICKS : 1;
        PROGRESS.put(mine.getUUID(), new Progress(now, ticks));
        if (now % 10 == 5) effects(level, mine, ground);
        if (ticks < MineBurial.TICKS) {
            p.displayClientMessage(
                    Component.translatable("pwpwarfare.mine.burying", ticks * 100 / MineBurial.TICKS), true);
            return;
        }
        PROGRESS.remove(mine.getUUID());
        WarfareData.of(mine).putBoolean(WarfareKeys.MINE_BURIED, true);
        PacketHandler.INSTANCE.send(PacketDistributor.TRACKING_ENTITY.with(() -> mine), new Buried(mine.getId()));
        PlayerFeedback.info(p, "pwpwarfare.mine.buried");
    }

    /** Своя: метка команды на мине, иначе команда установившего; установивший и креатив — всегда. */
    private static boolean isOwn(ServerPlayer p, Entity mine) {
        if (p.isCreative()) return true;
        UUID owner = mine instanceof OwnableEntity o ? o.getOwnerUUID() : null;
        if (p.getUUID().equals(owner)) return true;
        String team = WarfareData.of(mine).getString(WarfareKeys.VEHICLE_TEAM);
        if (team.isEmpty() && owner != null) {
            ServerPlayer placer = p.server.getPlayerList().getPlayer(owner);
            if (placer != null && placer.getTeam() != null)
                team = placer.getTeam().getName();
        }
        return p.getTeam() != null && p.getTeam().getName().equalsIgnoreCase(team);
    }

    /** Лежит на опоре и не летит (onGround у мин SBW мигает: они чуть подпрыгивают каждый тик). */
    private static boolean settled(Entity mine) {
        return mine.getDeltaMovement().horizontalDistanceSqr() < 0.001
                && !mine.level().noCollision(mine, mine.getBoundingBox().move(0, -0.1, 0));
    }

    private static boolean soft(BlockState ground) {
        return ground.is(BlockTags.MINEABLE_WITH_SHOVEL) || ground.is(BlockTags.DIRT) || ground.is(BlockTags.SAND);
    }

    private static void effects(ServerLevel level, Entity mine, BlockState ground) {
        level.playSound(
                null,
                mine.getX(),
                mine.getY(),
                mine.getZ(),
                (net.minecraft.sounds.SoundEvent) com.pigeostudios.pwp.warfare.sound.ModSounds.SHOVEL_DIG.get(),
                SoundSource.PLAYERS,
                0.6F,
                1.0F);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, ground),
                mine.getX(),
                mine.getY() + 0.1,
                mine.getZ(),
                8,
                0.15,
                0.05,
                0.15,
                0.05);
    }

    /** Подошедшему позже — досылаем состояние. */
    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        Entity target = event.getTarget();
        if (event.getEntity() instanceof ServerPlayer tracker
                && kindOf(target) != null
                && WarfareData.of(target).getBoolean(WarfareKeys.MINE_BURIED)) {
            PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> tracker), new Buried(target.getId()));
        }
    }

    /** В самый конец канала warfare. */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Dig.class, Dig::encode, Dig::decode)
                .s2c(Buried.class, Buried::encode, Buried::decode)
                .nextId();
    }
}
