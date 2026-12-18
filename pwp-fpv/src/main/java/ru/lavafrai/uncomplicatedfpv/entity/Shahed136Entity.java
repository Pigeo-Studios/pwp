package ru.lavafrai.uncomplicatedfpv.entity;

import com.atsuishio.superbwarfare.init.ModDamageTypes;
import com.atsuishio.superbwarfare.tools.CustomExplosion.Builder;
import com.atsuishio.superbwarfare.tools.ParticleTool;
import com.atsuishio.superbwarfare.tools.ParticleTool.ParticleType;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;
import net.minecraftforge.items.ItemHandlerHelper;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import ru.lavafrai.uncomplicatedfpv.config.ServerConfig;
import ru.lavafrai.uncomplicatedfpv.item.RadioItem;
import ru.lavafrai.uncomplicatedfpv.network.ModNetworking;
import ru.lavafrai.uncomplicatedfpv.network.StartShahedSoundPacket;
import ru.lavafrai.uncomplicatedfpv.network.StopShahedSoundPacket;
import ru.lavafrai.uncomplicatedfpv.registry.ModItems;
import ru.lavafrai.uncomplicatedfpv.util.ChunkLoadManager;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.core.animation.AnimatableManager.ControllerRegistrar;
import software.bernie.geckolib.core.animation.AnimationController;
import software.bernie.geckolib.core.animation.AnimationState;
import software.bernie.geckolib.core.animation.RawAnimation;
import software.bernie.geckolib.core.object.PlayState;
import software.bernie.geckolib.util.GeckoLibUtil;

public final class Shahed136Entity extends Entity implements GeoEntity {
    @NotNull
    public static final Shahed136Entity.Companion Companion = new Shahed136Entity.Companion();

    @NotNull
    private final AnimatableInstanceCache cache;

    private float oRoll;
    private int launchTicks;

    @Nullable
    private UUID ownerUUID;

    @NotNull
    private final Set<ChunkPos> loadedChunks;

    private double closestApproachDistanceXZ;
    private int missedTargetTicks;
    private static final float MAX_HEALTH = 20.0F;
    private static final float TURN_SPEED = 1.5F;
    private static final float MAX_BANK_ANGLE = 30.0F;
    private static final float ACCELERATION = 0.05F;
    private static final float ROLL_SMOOTHING = 2.0F;
    private static final double RAD_TO_DEG = 180.0 / Math.PI;
    private static final double MISS_DETECTION_RADIUS = 100.0;
    private static final double MISS_DETECTION_MARGIN = 1.0;
    private static final double MISSED_TARGET_DESCENT_PER_TICK = 0.025;

    @NotNull
    private static final EntityDataAccessor<Boolean> LAUNCHED;

    // PWP, античит: цель, связанная рация и настройки полёта — не в метаданных сущности (их ванильный трекинг шлёт
    // всем, кто видит Шахед или UAV командира, и враг заранее знал точку удара). Нужны только серверу: полёт
    // (updateFlight) и рация (RadioItem.inventoryTick) — там же; сохраняются в NBT как раньше.
    private float targetX = 0.0F;

    private float targetY = 64.0F;

    private float targetZ = 0.0F;

    @NotNull
    private static final EntityDataAccessor<Float> HEALTH;

    private String linkedRadioUuid = "";

    private float setSpeed = 0.5F;

    private float setAltitude = 100.0F;

    private boolean evasiveMode = false;

    @NotNull
    private static final EntityDataAccessor<Float> ROLL;

    public Shahed136Entity(@NotNull EntityType<? extends Shahed136Entity> type, @NotNull Level level) {
        super(type, level);
        AnimatableInstanceCache var10001 = GeckoLibUtil.createInstanceCache(this);
        this.cache = var10001;
        this.loadedChunks = new LinkedHashSet<>();
        this.closestApproachDistanceXZ = Double.MAX_VALUE;
        this.setNoGravity(true);
        this.noCulling = true;
        this.setMaxUpStep(0.0F);
        this.refreshDimensions();
    }

    public final float getORoll() {
        return this.oRoll;
    }

    public final void setORoll(float value) {
        this.oRoll = value;
    }

    @NotNull
    @Override
    public EntityDimensions getDimensions(@NotNull Pose pose) {
        EntityDimensions var10000 = EntityDimensions.fixed(1.5F, 0.5F);
        return var10000;
    }

    @Override
    protected void defineSynchedData() {
        this.entityData.define(LAUNCHED, false);
        this.entityData.define(HEALTH, 20.0F);
        this.entityData.define(ROLL, 0.0F);
    }

    public final boolean isLaunched() {
        Object var10000 = this.entityData.get(LAUNCHED);
        return (Boolean) var10000;
    }

    public final void setLaunched(boolean launched) {
        this.entityData.set(LAUNCHED, launched);
    }

    @NotNull
    public final Vec3 getTargetPos() {
        return new Vec3(this.targetX, this.targetY, this.targetZ);
    }

    public final void setTargetPos(double x, double y, double z) {
        this.targetX = (float) x;
        this.targetY = (float) y;
        this.targetZ = (float) z;
    }

    public final void setSetSpeed(float speed) {
        this.setSpeed = speed;
    }

    public final float getSetSpeed() {
        return this.setSpeed;
    }

    public final void setSetAltitude(float altitude) {
        this.setAltitude = altitude;
    }

    public final float getSetAltitude() {
        return this.setAltitude;
    }

    public final void setEvasiveMode(boolean evasive) {
        this.evasiveMode = evasive;
    }

    public final boolean isEvasiveMode() {
        return this.evasiveMode;
    }

    public final float getRoll() {
        Object var10000 = this.entityData.get(ROLL);
        return ((Number) var10000).floatValue();
    }

    public final float getRoll(float partialTick) {
        return Mth.lerp(partialTick, this.oRoll, this.getRoll());
    }

    public final void setRoll(float roll) {
        this.entityData.set(ROLL, roll);
    }

    public final float getHealth() {
        Object var10000 = this.entityData.get(HEALTH);
        return ((Number) var10000).floatValue();
    }

    public final void setHealth(float health) {
        this.entityData.set(HEALTH, Mth.clamp(health, 0.0F, 20.0F));
    }

    @NotNull
    public final String getLinkedRadioUUID() {
        return this.linkedRadioUuid;
    }

    public final void setLinkedRadioUUID(@NotNull String uuid) {
        this.linkedRadioUuid = uuid;
    }

    public final void setOwnerUUID(@Nullable UUID uuid) {
        this.ownerUUID = uuid;
    }

    /** Кто поставил Шахед ({@code null} — неизвестно, например призван командой). */
    @Nullable
    public final UUID getOwnerUUID() {
        return this.ownerUUID;
    }

    @Override
    public boolean hurt(@NotNull DamageSource source, float amount) {
        if (this.isInvulnerableTo(source)) {
            return false;
        } else if (!this.level().isClientSide && this.getHealth() > 0.0F) {
            this.setHealth(this.getHealth() - amount);
            if (this.getHealth() <= 0.0F) {
                this.explode();
            }

            return true;
        } else {
            return false;
        }
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public boolean canBeCollidedWith() {
        return true;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return true;
    }

    @Override
    public boolean isControlledByLocalInstance() {
        return false;
    }

    @Override
    public void tick() {
        this.oRoll = this.getRoll();
        super.tick();
        if (this.isLaunched()) {
            int serverLevel = this.launchTicks++;
            this.spawnSmokeTrail();
            if (!this.level().isClientSide) {
                this.updateFlight();
            } else {
                Vec3 motion = this.getDeltaMovement();
                if (motion.lengthSqr() > 0.001) {
                    this.move(MoverType.SELF, motion);
                }
            }

            Level box = this.level();
            ServerLevel serverLevelx = box instanceof ServerLevel ? (ServerLevel) box : null;
            if (!this.level().isClientSide && serverLevelx != null) {
                this.spawnEngineParticles(serverLevelx);
                this.handleChunkLoading(serverLevelx);
            }

            if (!this.level().isClientSide && this.launchTicks > 20) {
                AABB boxx = this.getBoundingBox().inflate(0.1);

                for (BlockPos pos : BlockPos.betweenClosed(
                        Mth.floor(boxx.minX),
                        Mth.floor(boxx.minY),
                        Mth.floor(boxx.minZ),
                        Mth.floor(boxx.maxX),
                        Mth.floor(boxx.maxY),
                        Mth.floor(boxx.maxZ))) {
                    if (!this.level()
                            .getBlockState(pos)
                            .getCollisionShape(this.level(), pos)
                            .isEmpty()) {
                        this.explode();
                        break;
                    }
                }
            }

            if (!this.level().isClientSide
                    && this.launchTicks > 40
                    && this.getDeltaMovement().lengthSqr() < 0.05) {
                this.explode();
            }

            if (!this.level().isClientSide
                    && this.launchTicks > 40
                    && this.position().distanceToSqr(this.xo, this.yo, this.zo) < 0.01) {
                this.explode();
            }
        } else if (!this.onGround()) {
            this.setDeltaMovement(this.getDeltaMovement().add(0.0, -0.04, 0.0));
            this.move(MoverType.SELF, this.getDeltaMovement());
        } else {
            this.setDeltaMovement(Vec3.ZERO);
        }

        if ((this.horizontalCollision || this.verticalCollision || this.onGround() && this.isLaunched())
                && !this.level().isClientSide
                && this.isLaunched()
                && this.launchTicks > 20) {
            this.explode();
        }

        if (!this.level().isClientSide
                && this.isLaunched()
                && this.launchTicks > 20
                && this.getDeltaMovement().lengthSqr() < 0.1) {
            this.explode();
        }

        // PWP: только в полёте — раньше Шахед, поставленный в воду, взрывался через тик без пульта и запуска
        if (this.isLaunched() && this.isInWater() && !this.level().isClientSide) {
            this.explode();
        }

        this.checkMaxDistance();
    }

    @NotNull
    @Override
    public InteractionResult interact(@NotNull Player player, @NotNull InteractionHand hand) {
        if (this.isLaunched()) {
            return InteractionResult.PASS;
        } else {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.is(ModItems.RADIO.get())) {
                RadioItem.Companion var4 = RadioItem.Companion;
                return var4.onInteractWithShahed(player, this, stack);
            } else if (player.isShiftKeyDown() && stack.isEmpty()) {
                if (!this.level().isClientSide) {
                    ItemHandlerHelper.giveItemToPlayer(player, new ItemStack(ModItems.SHAHED136.get()));
                    this.discard();
                }

                InteractionResult var10000 = InteractionResult.sidedSuccess(this.level().isClientSide);
                return var10000;
            } else {
                return InteractionResult.PASS;
            }
        }
    }

    private final void updateFlight() {
        Vec3 currentPos = this.position();
        Vec3 targetPos = this.getTargetPos();
        double distXZ = Math.sqrt(currentPos.distanceToSqr(targetPos.x, currentPos.y, targetPos.z));
        double desiredY = targetPos.y;
        float currentTurnSpeed = 1.5F;
        float maxPitch = 0.0F;
        maxPitch = 45.0F;
        double dx = targetPos.x - currentPos.x;
        double dz = targetPos.z - currentPos.z;
        if (this.missedTargetTicks == 0) {
            if (distXZ < this.closestApproachDistanceXZ) {
                this.closestApproachDistanceXZ = distXZ;
            } else {
                double horizontalMotionTowardTarget = dx * this.getDeltaMovement().x + dz * this.getDeltaMovement().z;
                if (this.closestApproachDistanceXZ <= 100.0
                        && distXZ > this.closestApproachDistanceXZ + 1.0
                        && horizontalMotionTowardTarget < 0.0) {
                    this.missedTargetTicks = 1;
                }
            }
        }

        if (distXZ < 100.0) {
            currentTurnSpeed = 5.0F;
            maxPitch = 85.0F;
        }

        if (this.missedTargetTicks > 0) {
            int var30 = this.missedTargetTicks++;
            desiredY = targetPos.y - this.missedTargetTicks * 0.025;
        } else if (distXZ > 150.0) {
            desiredY = this.getSetAltitude();
        }

        double dy = desiredY - currentPos.y;
        float desiredYaw = (float) (Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        if (this.isEvasiveMode() && distXZ > 100.0) {
            long time = this.level().getGameTime();
            desiredYaw += (float) (Math.sin(time * 0.05) * 20.0);
            desiredY += Math.cos(time * 0.03) * 5.0;
            dy = desiredY - currentPos.y;
        }

        float yawDiff = Mth.wrapDegrees(desiredYaw - this.getYRot());
        float yawChange = Mth.clamp(yawDiff, -currentTurnSpeed, currentTurnSpeed);
        this.setYRot(this.getYRot() + yawChange);
        float targetRoll = Mth.clamp(-yawChange * 15.0F, -30.0F, 30.0F);
        float rollChange = Mth.clamp(targetRoll - this.getRoll(), -2.0F, 2.0F);
        this.setRoll(this.getRoll() + rollChange);
        float it = (float) (-(Mth.atan2(dy, distXZ) * (180.0 / Math.PI)));
        float desiredPitch = distXZ > 20.0 ? Mth.clamp(it, -maxPitch, maxPitch) : Mth.clamp(it, -90.0F, 90.0F);
        float pitchDiff = Mth.wrapDegrees(desiredPitch - this.getXRot());
        this.setXRot(this.getXRot() + Mth.clamp(pitchDiff, -currentTurnSpeed, currentTurnSpeed));
        it = (float) this.getDeltaMovement().length();
        float newSpeed = it + Mth.clamp(this.getSetSpeed() - it, -0.05F, 0.05F);
        Vec3 motion = Vec3.directionFromRotation(this.getXRot(), this.getYRot()).scale(newSpeed);
        if (this.launchTicks > 20) {
            Vec3 start = this.position();
            Vec3 end = start.add(motion.scale(1.5));
            BlockHitResult result = this.level().clip(new ClipContext(start, end, Block.COLLIDER, Fluid.NONE, this));
            if (result.getType() != Type.MISS) {
                this.setPos(result.getLocation());
                this.explode();
                return;
            }
        }

        this.setDeltaMovement(motion);
        this.move(MoverType.SELF, motion);
        if (this.launchTicks > 20 && (this.horizontalCollision || this.verticalCollision || this.onGround())) {
            this.explode();
        }
    }

    private final void spawnEngineParticles(ServerLevel serverLevel) {
        if (this.launchTicks % 2 == 0) {
            Vec3 particlePos = this.position()
                    .add(Vec3.directionFromRotation(this.getXRot(), this.getYRot())
                            .scale(-1.5));
            SimpleParticleType var10001 = ParticleTypes.SMOKE;
            ParticleTool.sendParticle(
                    serverLevel, var10001, particlePos.x, particlePos.y, particlePos.z, 2, 0.1, 0.1, 0.1, 0.01, true);
            if (this.launchTicks % 4 == 0) {
                var10001 = ParticleTypes.FLAME;
                ParticleTool.sendParticle(
                        serverLevel,
                        var10001,
                        particlePos.x,
                        particlePos.y,
                        particlePos.z,
                        1,
                        0.05,
                        0.05,
                        0.05,
                        0.001,
                        true);
            }
        }
    }

    private final void spawnSmokeTrail() {
        Level var3 = this.level();
        ServerLevel var10000 = var3 instanceof ServerLevel ? (ServerLevel) var3 : null;
        if ((var3 instanceof ServerLevel ? (ServerLevel) var3 : null) != null) {
            ServerLevel serverLevel = var10000;
            if (!this.level().isClientSide) {
                if (this.launchTicks % 3 == 0) {
                    Vec3 particlePos = this.position()
                            .add(Vec3.directionFromRotation(this.getXRot(), this.getYRot())
                                    .scale(-2.0));
                    // PWP: след виден издалека (force), как выхлоп мотора; раньше — только в 32 блоках
                    ParticleTool.sendParticle(
                            serverLevel,
                            ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            particlePos.x,
                            particlePos.y,
                            particlePos.z,
                            1,
                            0.1,
                            0.1,
                            0.1,
                            0.001,
                            true);
                }

                if (this.launchTicks % 5 == 0) {
                    Vec3 particlePos = this.position()
                            .add(Vec3.directionFromRotation(this.getXRot(), this.getYRot())
                                    .scale(-2.5));
                    ParticleTool.sendParticle(
                            serverLevel,
                            ParticleTypes.CLOUD,
                            particlePos.x,
                            particlePos.y,
                            particlePos.z,
                            1,
                            0.2,
                            0.2,
                            0.2,
                            0.005,
                            true);
                }
            }
        }
    }

    private final void handleChunkLoading(ServerLevel serverLevel) {
        if (this.isLaunched()) {
            int chunkX = this.blockPosition().getX() >> 4;
            int chunkZ = this.blockPosition().getZ() >> 4;
            Vec3 velocity = this.getDeltaMovement();
            int aheadX = (int) Math.signum(velocity.x);
            int aheadZ = (int) Math.signum(velocity.z);
            Set<ChunkPos> neededChunks = new LinkedHashSet<>();

            for (int dx = -1; dx < 2; dx++) {
                for (int dz = -1; dz < 2; dz++) {
                    neededChunks.add(new ChunkPos(chunkX + dx, chunkZ + dz));
                }
            }

            for (int i = 1; i < 3; i++) {
                neededChunks.add(new ChunkPos(chunkX + aheadX * i, chunkZ + aheadZ * i));
            }

            Set<ChunkPos> var13 = new LinkedHashSet<>(this.loadedChunks);
            var13.removeAll(neededChunks);

            for (ChunkPos pos : var13) {
                ChunkLoadManager.release(serverLevel, pos, this.getId());
                this.loadedChunks.remove(pos);
            }

            // Тикет с таймаутом: продлеваем каждый тик, иначе истечёт сам (не сохраняется в мир).
            for (ChunkPos pos : neededChunks) {
                this.loadedChunks.add(pos);
                ChunkLoadManager.hold(serverLevel, pos, this.getId());
            }
        }
    }

    private final void unloadChunks(ServerLevel serverLevel) {
        for (ChunkPos pos : this.loadedChunks) {
            ChunkLoadManager.release(serverLevel, pos, this.getId());
        }

        this.loadedChunks.clear();
    }

    private final void checkMaxDistance() {
        if (!this.level().isClientSide && this.isLaunched()) {
            DoubleValue var10000 = ServerConfig.SHAHED136_MAX_DISTANCE;
            Double maxDistance = var10000.get();
            Vec3 startPos = new Vec3(this.targetX, this.targetY, this.targetZ);
            if (this.position().distanceTo(startPos) > maxDistance * 2.0) {
                this.explode();
            }
        }
    }

    public final void explode() {
        Level radius = this.level();
        ServerLevel var10000 = radius instanceof ServerLevel ? (ServerLevel) radius : null;
        if ((radius instanceof ServerLevel ? (ServerLevel) radius : null) != null) {
            ServerLevel serverLevel = var10000;
            if (!this.level().isClientSide && !this.isRemoved()) {
                this.unloadChunks(serverLevel);
                double var5 = this.getX();
                double var10001 = this.getY();
                double var10002 = this.getZ();
                ResourceKey var10004 = this.level().dimension();
                UUID var10007 = this.uuid;
                ModNetworking.sendToAllNear(
                        var5, var10001, var10002, 512.0, var10004, new StopShahedSoundPacket(var10007));
                DoubleValue var6 = ServerConfig.SHAHED136_EXPLOSION_DAMAGE;
                float damage = (float) var6.get().doubleValue();
                DoubleValue var7 = ServerConfig.SHAHED136_EXPLOSION_RADIUS;
                float radiusx = (float) var7.get().doubleValue();
                Builder var8 = new Builder(this);
                RegistryAccess var9 = this.level().registryAccess();
                // PWP: убийство засчитывается тому, кто поставил Шахед (раньше — никому, тимкилл не виден)
                Entity attacker = this.ownerUUID != null ? serverLevel.getPlayerByUUID(this.ownerUUID) : null;
                var8.damageSource(ModDamageTypes.causeCustomExplosionDamage(var9, this, attacker))
                        .damage(damage)
                        .radius(radiusx)
                        .withParticleType(ParticleType.GIANT)
                        .explode();
                this.discard();
            }
        }
    }

    public final float getCurrentSpeed() {
        return (float) this.getDeltaMovement().length();
    }

    public final void launch() {
        if (!this.isLaunched()) {
            this.setLaunched(true);
            this.launchTicks = 0;
            this.closestApproachDistanceXZ = Double.MAX_VALUE;
            this.missedTargetTicks = 0;
            if (!this.level().isClientSide) {
                double var10000 = this.getX();
                double var10001 = this.getY();
                double var10002 = this.getZ();
                ResourceKey var10004 = this.level().dimension();
                UUID var10007 = this.uuid;
                ModNetworking.sendToAllNear(
                        var10000,
                        var10001,
                        var10002,
                        350.0, // PWP: как слышимость мотора; дальше пакет лишь выдавал точку пуска (≈ оператора)
                        var10004,
                        new StartShahedSoundPacket(var10007, this.getId(), this.getX(), this.getY(), this.getZ()));
                boosterBurst((ServerLevel) this.level());
            }

            RandomSource random = this.level().random;
            float spread = 25.0F;
            float dx = (random.nextFloat() * 2.0F - 1.0F) * spread;
            float dz = (random.nextFloat() * 2.0F - 1.0F) * spread;
            this.targetX = this.targetX + dx;
            this.targetZ = this.targetZ + dz;
            this.setDeltaMovement(
                    Vec3.directionFromRotation(0.0F, this.getYRot()).scale(0.1));
        }
    }

    /**
     * PWP: старт со стартовым ускорителем (как у настоящего Шахеда) — вспышка, клуб дыма и рёв ракетного
     * ускорителя. Раньше Шахед трогался беззвучно и без следа.
     */
    private void boosterBurst(ServerLevel level) {
        Vec3 back = this.position()
                .add(Vec3.directionFromRotation(this.getXRot(), this.getYRot()).scale(-1.8));
        ParticleTool.sendParticle(level, ParticleTypes.FLAME, back.x, back.y, back.z, 14, 0.25, 0.2, 0.25, 0.06, true);
        ParticleTool.sendParticle(
                level, ParticleTypes.LARGE_SMOKE, back.x, back.y, back.z, 18, 0.5, 0.3, 0.5, 0.04, true);
        ParticleTool.sendParticle(
                level, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, back.x, back.y, back.z, 6, 0.6, 0.2, 0.6, 0.01, true);
        level.playSound(
                null,
                back.x,
                back.y,
                back.z,
                net.minecraft.sounds.SoundEvents.FIREWORK_ROCKET_LAUNCH,
                net.minecraft.sounds.SoundSource.HOSTILE,
                6.0F,
                0.55F);
        level.playSound(
                null,
                back.x,
                back.y,
                back.z,
                net.minecraft.sounds.SoundEvents.FIRECHARGE_USE,
                net.minecraft.sounds.SoundSource.HOSTILE,
                3.0F,
                0.6F);
    }

    @Override
    public void remove(@NotNull RemovalReason reason) {
        Level var2 = this.level();
        ServerLevel var10000 = var2 instanceof ServerLevel ? (ServerLevel) var2 : null;
        if ((var2 instanceof ServerLevel ? (ServerLevel) var2 : null) != null) {
            ServerLevel it = var10000;
            if (!this.level().isClientSide) {
                this.unloadChunks(it);
            }
        }

        super.remove(reason);
    }

    @Override
    protected void readAdditionalSaveData(@NotNull CompoundTag tag) {
        if (tag.contains("Launched")) {
            this.setLaunched(tag.getBoolean("Launched"));
        }

        if (tag.contains("TargetX")) {
            this.targetX = tag.getFloat("TargetX");
        }

        if (tag.contains("TargetY")) {
            this.targetY = tag.getFloat("TargetY");
        }

        if (tag.contains("TargetZ")) {
            this.targetZ = tag.getFloat("TargetZ");
        }

        if (tag.contains("Health")) {
            this.setHealth(tag.getFloat("Health"));
        }

        if (tag.contains("LinkedRadioUUID")) {
            String var10001 = tag.getString("LinkedRadioUUID");
            this.setLinkedRadioUUID(var10001);
        }

        if (tag.hasUUID("OwnerUUID")) {
            this.ownerUUID = tag.getUUID("OwnerUUID");
        }

        if (tag.contains("SetSpeed")) {
            this.setSetSpeed(tag.getFloat("SetSpeed"));
        }

        if (tag.contains("SetAltitude")) {
            this.setSetAltitude(tag.getFloat("SetAltitude"));
        }

        if (tag.contains("EvasiveMode")) {
            this.setEvasiveMode(tag.getBoolean("EvasiveMode"));
        }

        this.launchTicks = tag.getInt("LaunchTicks");
        if (tag.contains("ClosestApproachDistanceXZ")) {
            this.closestApproachDistanceXZ = tag.getDouble("ClosestApproachDistanceXZ");
        }

        this.missedTargetTicks = tag.getInt("MissedTargetTicks");
    }

    @Override
    protected void addAdditionalSaveData(@NotNull CompoundTag tag) {
        tag.putBoolean("Launched", this.isLaunched());
        tag.putFloat("TargetX", this.targetX);
        tag.putFloat("TargetY", this.targetY);
        tag.putFloat("TargetZ", this.targetZ);
        tag.putFloat("Health", this.getHealth());
        tag.putString("LinkedRadioUUID", this.getLinkedRadioUUID());
        if (this.ownerUUID != null) {
            UUID it = this.ownerUUID;
            tag.putUUID("OwnerUUID", it);
        }

        tag.putInt("LaunchTicks", this.launchTicks);
        tag.putFloat("SetSpeed", this.getSetSpeed());
        tag.putFloat("SetAltitude", this.getSetAltitude());
        tag.putBoolean("EvasiveMode", this.isEvasiveMode());
        tag.putDouble("ClosestApproachDistanceXZ", this.closestApproachDistanceXZ);
        tag.putInt("MissedTargetTicks", this.missedTargetTicks);
    }

    @Override
    public void registerControllers(@NotNull ControllerRegistrar controllers) {
        AnimationController[] var2 = new AnimationController[] {
            new AnimationController<>(
                    this, "propeller_controller", 0, a0 -> Shahed136Entity.registerControllers$lambda$0(this, a0))
        };
        controllers.add(var2);
    }

    @NotNull
    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return this.cache;
    }

    private static final PlayState registerControllers$lambda$0(Shahed136Entity this$0, AnimationState state) {
        return state.setAndContinue(RawAnimation.begin().thenLoop(this$0.isLaunched() ? "fly" : "idle"));
    }

    static {
        EntityDataAccessor var10000 = SynchedEntityData.defineId(Shahed136Entity.class, EntityDataSerializers.BOOLEAN);
        LAUNCHED = var10000;
        var10000 = SynchedEntityData.defineId(Shahed136Entity.class, EntityDataSerializers.FLOAT);
        HEALTH = var10000;
        var10000 = SynchedEntityData.defineId(Shahed136Entity.class, EntityDataSerializers.FLOAT);
        ROLL = var10000;
    }

    public static final class Companion {
        private Companion() {}
    }
}
