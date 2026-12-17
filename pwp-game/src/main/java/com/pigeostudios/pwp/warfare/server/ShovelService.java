package com.pigeostudios.pwp.warfare.server;

import com.pigeostudios.pwp.warfare.build.ShovelRules;
import com.pigeostudios.pwp.warfare.events.MatchPauseGuard;
import com.pigeostudios.pwp.warfare.item.EntrenchingToolItem;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * ЛКМ лопатой (как в Squad): клиент, пока зажата атака и прицел на постройке, шлёт {@link Dig} раз в тик; сервер сам
 * проверяет лопату в руке, дистанцию, постройку и чья она ({@link ShovelRules#onAttack}) и делает шаг разборки
 * своей / подкопа вражеской. Не чаще шага в тик на игрока (повторы в том же тике игнорируются).
 */
public final class ShovelService {
    private ShovelService() {}

    /** Дальность как у ПКМ лопатой (pick 4.5) с запасом на пинг. */
    private static final double REACH_SQ = 5.5 * 5.5;

    private static final Map<UUID, Long> LAST_TICK = new HashMap<>();

    public record Dig(BlockPos pos) implements Net.C2S {
        public static void encode(Dig m, FriendlyByteBuf b) {
            b.writeBlockPos(m.pos);
        }

        public static Dig decode(FriendlyByteBuf b) {
            return new Dig(b.readBlockPos());
        }

        @Override
        public void handle(ServerPlayer sender) {
            dig(sender, pos);
        }
    }

    static void dig(ServerPlayer p, BlockPos pos) {
        if (!(p.getMainHandItem().getItem() instanceof EntrenchingToolItem)) return; // битый ввод — молча
        // мёртвый, раненый, наблюдатель не копает — молча, как PacketBuildRequest (меню у них закрыто)
        if (p.isSpectator() || p.isDeadOrDying() || com.pigeostudios.pwp.warfare.util.Downed.is(p)) return;
        if (MatchPauseGuard.isFrozen(p)) {
            PlayerFeedback.deny(p, "pwpwarfare.pause.denied");
            return;
        }
        ServerLevel level = p.serverLevel();
        if (!level.isLoaded(pos) || p.getEyePosition().distanceToSqr(pos.getCenter()) > REACH_SQ) return;
        long now = GameClock.serverTicks(p.server);
        // метка нужна только в том же тике: прошлые — как их отсутствие, карта не растёт до рестарта
        LAST_TICK.values().removeIf(t -> t != now);
        Long last = LAST_TICK.put(p.getUUID(), now);
        if (last != null && last == now) return;
        BlockState state = level.getBlockState(pos);
        if (!EntrenchingToolItem.isWarfareConstruction(state)) return;
        BlockEntity be = level.getBlockEntity(pos);
        String team = p.getTeam() != null ? p.getTeam().getName() : "NEUTRAL";
        String st = EntrenchingToolItem.getStructureTeam(be);
        boolean enemy = !st.equals("NEUTRAL") && !st.equalsIgnoreCase(team) && !p.isCreative();
        switch (ShovelRules.onAttack(EntrenchingToolItem.isConstructed(state), enemy)) {
            case DISMANTLE, DIG -> {
                // горящую рацию враг не копает (FobRadio, как в Squad): ждёт, пока догорит
                if (enemy
                        && be instanceof com.pigeostudios.pwp.warfare.block.HubBlockEntity radio
                        && !com.pigeostudios.pwp.warfare.build.FobRadio.enemyMayDig(radio.isBurning())) {
                    PlayerFeedback.info(p, "pwpwarfare.msg.fob.burning_no_dig");
                    return;
                }
                if (p.isCreative()) EntrenchingToolItem.addCreativeDismantleProgressToBE(be);
                else EntrenchingToolItem.addDismantleProgressToBE(be, enemy);
                // подкоп вражеского радио — для очков «ФОБ разрушен»
                if (enemy && be instanceof com.pigeostudios.pwp.warfare.block.HubBlockEntity) {
                    com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get().recordStructureHit(level, pos, p);
                }
                if (now % 20 == 10) effects(level, p, pos, state);
            }
            default -> PlayerFeedback.info(p, "gui.pwpwarfare.prompt.blueprint_lmb");
        }
    }

    private static void effects(ServerLevel level, ServerPlayer p, BlockPos pos, BlockState state) {
        level.playSound(
                null,
                p.getX(),
                p.getY(),
                p.getZ(),
                (net.minecraft.sounds.SoundEvent) com.pigeostudios.pwp.warfare.sound.ModSounds.SHOVEL_DIG.get(),
                SoundSource.PLAYERS,
                1.0F,
                1.0F);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, state),
                pos.getX() + 0.5,
                pos.getY() + 1.1,
                pos.getZ() + 0.5,
                12,
                0.2,
                0.2,
                0.2,
                0.1);
    }

    /** Протокол 12 — в самый конец канала. */
    public static int register(net.minecraftforge.network.simple.SimpleChannel ch, int id) {
        return new Net.Registrar(ch, id)
                .c2s(Dig.class, Dig::encode, Dig::decode)
                .nextId();
    }
}
