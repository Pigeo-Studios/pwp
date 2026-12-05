package com.pigeostudios.pwp.warfare.entity;

import com.pigeostudios.pwp.warfare.block.HubBlockEntity;
import com.pigeostudios.pwp.warfare.client.ClientHooks;
import com.pigeostudios.pwp.warfare.config.WarfareConfig;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.network.PacketVehicleStatus;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkHooks;
import net.minecraftforge.network.PacketDistributor;

// Сущность ящика снабжения
// Сбрасывается с техники снабжения, пополняет запасы FOB и ремонтирует технику
public class SupplyCrateEntity extends Entity {
    private static final EntityDataAccessor<Integer> MATERIALS =
            SynchedEntityData.defineId(SupplyCrateEntity.class, EntityDataSerializers.INT);
    /** Вид ящика: true — боеприпасы ФОБа, false — очки стройки (пункт 8, как в Squad). */
    private static final EntityDataAccessor<Boolean> AMMO_KIND =
            SynchedEntityData.defineId(SupplyCrateEntity.class, EntityDataSerializers.BOOLEAN);

    /** Праздник ({@code giftDrops}): ящик выглядит как подарок, содержимое и правила те же. */
    private static final EntityDataAccessor<Boolean> GIFT =
            SynchedEntityData.defineId(SupplyCrateEntity.class, EntityDataSerializers.BOOLEAN);

    private static final EntityDataAccessor<String> TEAM_OWNER =
            SynchedEntityData.defineId(SupplyCrateEntity.class, EntityDataSerializers.STRING);
    private boolean hasResupplied = false;
    private UUID ownerId = null;

    public SupplyCrateEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noCulling = true;
    }

    public SupplyCrateEntity(Level level, double x, double y, double z, String team, UUID ownerId) {
        this((EntityType<?>) ModEntities.SUPPLY_CRATE.get(), level);
        this.setPos(x, y, z);
        this.setTeamOwner(team);
        this.setMaterials((Integer) WarfareConfig.SUPPLY_CRATE_MATERIALS.get());
        this.ownerId = ownerId;
    }

    protected void defineSynchedData() {
        this.entityData.define(MATERIALS, 50);
        this.entityData.define(AMMO_KIND, false);
        this.entityData.define(TEAM_OWNER, "NEUTRAL");
        this.entityData.define(GIFT, false);
    }

    public int getMaterials() {
        return (Integer) this.entityData.get(MATERIALS);
    }

    public void setMaterials(int amount) {
        this.entityData.set(MATERIALS, amount);
    }

    public boolean isAmmoCrate() {
        return this.entityData.get(AMMO_KIND);
    }

    public boolean isGift() {
        return this.entityData.get(GIFT);
    }

    public SupplyCrateEntity gift(boolean gift) {
        this.entityData.set(GIFT, gift);
        return this;
    }

    public SupplyCrateEntity ammoKind(boolean ammo) {
        this.entityData.set(AMMO_KIND, ammo);
        return this;
    }

    public String getTeamOwner() {
        return (String) this.entityData.get(TEAM_OWNER);
    }

    public void setTeamOwner(String team) {
        this.entityData.set(TEAM_OWNER, team);
    }

    public boolean isAttackable() {
        return true;
    }

    public boolean hurt(DamageSource source, float amount) {
        if (this.level().isClientSide || this.isRemoved()) {
            return false;
        }

        if (!source.is(DamageTypeTags.IS_EXPLOSION) && !(source.getEntity() instanceof Player)) {
            return false;
        }

        this.destroyCrate();
        return true;
    }

    public void destroyCrate() {
        if (this.level() instanceof ServerLevel serverLevel) {
            serverLevel.sendParticles(
                    ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    this.getX(),
                    this.getY() + 0.5,
                    this.getZ(),
                    5,
                    0.2,
                    0.2,
                    0.2,
                    0.05);
        }

        this.discard();
    }

    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }

        if (this.level().isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.openCrateMenu(this.getId()));
        }

        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.getMaterials() <= 0) {
            this.destroyCrate();
        } else {
            if (!this.isNoGravity()) {
                this.setDeltaMovement(this.getDeltaMovement().add(0.0, -0.04, 0.0));
            }

            this.move(MoverType.SELF, this.getDeltaMovement());
            float friction = 0.98F;
            if (this.onGround()) {
                friction = 0.7F;
            }

            this.setDeltaMovement(this.getDeltaMovement().scale(friction));
            if (!this.level().isClientSide) {
                if (!this.hasResupplied && this.tickCount > 20 && this.tickCount % 20 == 0 && this.onGround()) {
                    // ящик (сброс командира) разгружается в ФОБ рядом; технику больше не чинит — только станция
                    this.supplyNearbyHub();
                }

                if (this.tickCount > 6000) {
                    this.discard();
                }
            }
        }
    }

    // Статус техники в HUD вместо спама в actionbar
    private static void sendVehicleStatus(Entity vehicle, int kind, int secondsLeft) {
        PacketVehicleStatus pkt = new PacketVehicleStatus(vehicle.getId(), kind, secondsLeft);
        for (Entity passenger : vehicle.getPassengers()) {
            if (passenger instanceof ServerPlayer sp) {
                PacketHandler.INSTANCE.send(PacketDistributor.PLAYER.with(() -> sp), pkt);
            }
        }
    }

    // Пополнение материалов ближайшего FOB
    private void supplyNearbyHub() {
        if (!this.getTeamOwner().equals("NEUTRAL")) {
            ServerLevel currentLevel = (ServerLevel) this.level();
            WarfareWorldData data = WarfareWorldData.get(currentLevel);
            BlockPos myPos = this.blockPosition();
            double searchRadiusSq = 7500.0;
            String currentDim = currentLevel.dimension().location().toString();

            for (WarfareWorldData.HubInfo hubInfo : data.structures.hubs) {
                if ((hubInfo.dimension == null || hubInfo.dimension.equals(currentDim)) && hubInfo.constructed) {
                    BlockPos hubPos = hubInfo.pos;
                    if (hubPos.distSqr(myPos) <= searchRadiusSq
                            && currentLevel.isLoaded(hubPos)
                            && currentLevel.getBlockEntity(hubPos) instanceof HubBlockEntity hub) {
                        String hubTeam = hub.getTeam();
                        if (hubTeam.equalsIgnoreCase(this.getTeamOwner()) || hubTeam.equals("NEUTRAL")) {
                            if (hubTeam.equals("NEUTRAL")) {
                                hub.setTeam(this.getTeamOwner());
                                hubInfo.team = this.getTeamOwner();
                                data.setDirty();
                            }

                            if (this.isAmmoCrate()) hub.addAmmo(this.getMaterials());
                            else hub.addMaterials(this.getMaterials());
                            hubInfo.materials = hub.getMaterials();
                            hubInfo.ammo = hub.getAmmo();
                            data.setDirty();
                            this.hasResupplied = true;
                            if (this.ownerId != null) {
                                Player player = currentLevel.getPlayerByUUID(this.ownerId);
                                if (player != null) {
                                    ChatFormatting color = this.getTeamOwner().equals("BLUE")
                                            ? ChatFormatting.BLUE
                                            : ChatFormatting.RED;
                                    player.displayClientMessage(
                                            Component.translatable(
                                                            this.isAmmoCrate()
                                                                    ? "pwpwarfare.msg.crate.fob_resupplied_ammo"
                                                                    : "pwpwarfare.msg.crate.fob_resupplied",
                                                            this.getMaterials())
                                                    .withStyle(color),
                                            true);
                                    if (player instanceof net.minecraft.server.level.ServerPlayer sp) {
                                        com.pigeostudios.pwp.warfare.stats.MatchStatsTracker.get()
                                                .recordSuppliesDelivered(sp, this.getMaterials());
                                    }
                                }
                            }

                            currentLevel.sendParticles(
                                    ParticleTypes.HAPPY_VILLAGER,
                                    hubPos.getX() + 0.5,
                                    hubPos.getY() + 1.5,
                                    hubPos.getZ() + 0.5,
                                    20,
                                    0.5,
                                    0.5,
                                    0.5,
                                    0.1);
                            this.destroyCrate();
                            return;
                        }
                    }
                }
            }
        }
    }

    public boolean canBeCollidedWith() {
        return false;
    }

    public boolean isPickable() {
        return true;
    }

    public boolean isPushable() {
        return false;
    }

    protected void readAdditionalSaveData(CompoundTag tag) {
        this.setTeamOwner(tag.getString("Team"));
        this.setMaterials(tag.getInt("Materials"));
        this.ammoKind(tag.getBoolean("AmmoCrate"));
        this.hasResupplied = tag.getBoolean("HasResupplied");
        this.gift(tag.getBoolean("Gift"));
        if (tag.hasUUID("Owner")) {
            this.ownerId = tag.getUUID("Owner");
        }
    }

    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Team", this.getTeamOwner());
        tag.putInt("Materials", this.getMaterials());
        tag.putBoolean("AmmoCrate", this.isAmmoCrate());
        tag.putBoolean("HasResupplied", this.hasResupplied);
        tag.putBoolean("Gift", this.isGift());
        if (this.ownerId != null) {
            tag.putUUID("Owner", this.ownerId);
        }
    }

    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }
}
