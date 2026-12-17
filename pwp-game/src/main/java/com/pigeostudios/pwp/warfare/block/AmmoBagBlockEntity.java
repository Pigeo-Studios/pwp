package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.build.FobSupply;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Мешок с патронами стрелка (как в Squad): хозяин, команда и запас очков боеприпасов ({@link FobSupply#BAG_POINTS}).
 * Клиенту в общем теге — команда и запас (меню показывает запас); хозяин — только своей команде при открытии меню
 * ({@link #sendOwnerTo}): общий тег получает всякий, кто прогрузил чанк, и враг узнавал бы, чей мешок. Действия —
 * {@code AmmoBagService}.
 */
public class AmmoBagBlockEntity extends BlockEntity {
    private UUID owner;
    private String team = "";
    private int points = FobSupply.BAG_POINTS;

    public AmmoBagBlockEntity(BlockPos pos, BlockState state) {
        super((BlockEntityType) ModBlocks.AMMO_BAG_BE.get(), pos, state);
    }

    public void init(UUID owner, String team, int points) {
        this.owner = owner;
        this.team = team == null ? "" : team;
        this.points = Math.max(0, Math.min(FobSupply.BAG_POINTS, points));
        changed();
    }

    public UUID owner() {
        return owner;
    }

    public String team() {
        return team;
    }

    public int points() {
        return points;
    }

    public void spend(int amount) {
        points = Math.max(0, points - Math.max(0, amount));
        changed();
    }

    private void changed() {
        setChanged();
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        if (owner != null) tag.putUUID("Owner", owner);
        tag.putString("Team", team);
        tag.putInt("Points", points);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        // хозяина нет в общем теге клиенту — не затирать пришедшего раньше полным тегом (на сервере BE свежий: то же)
        if (tag.hasUUID("Owner")) owner = tag.getUUID("Owner");
        team = tag.getString("Team");
        points = tag.contains("Points") ? tag.getInt("Points") : FobSupply.BAG_POINTS;
    }

    /** Общий тег клиенту (и врагу): команда и запас, без хозяина. */
    @Override
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Team", team);
        tag.putInt("Points", points);
        return tag;
    }

    /** Полный тег (с хозяином — «забрать может только он») игроку своей команды, открывшему меню мешка. */
    public void sendOwnerTo(net.minecraft.server.level.ServerPlayer player) {
        if (player.connection == null) return;
        player.connection.send(ClientboundBlockEntityDataPacket.create(this, be -> be.saveWithoutMetadata()));
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
