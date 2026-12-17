package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.client.ClientHooks;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;

public class RallyPointBlockEntity extends BlockEntity {
    public boolean isDecay = false;
    public boolean wasDismantled = false;
    private int squadId = -1;
    private long expiryTick = -1L;
    private Object clientSoundRef = null;

    public RallyPointBlockEntity(BlockPos pos, BlockState state) {
        super((BlockEntityType) ModBlocks.RALLY_BE.get(), pos, state);
    }

    public void setSquadId(int id) {
        this.squadId = id;
        this.setChanged();
    }

    public int getSquadId() {
        return this.squadId;
    }

    public void setExpiryTick(long tick) {
        this.expiryTick = tick;
        this.setChanged();
    }

    public void cleanupData(ServerLevel level) {
        if (this.squadId != -1) {
            WarfareWorldData data = WarfareWorldData.get(level);
            boolean changed = false;
            for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                if (s.id == this.squadId) {
                    if (s.rallyPos != null && s.rallyPos.equals(this.worldPosition)) {
                        s.rallyPos = null;
                        s.rallyExpiryTick = -1L;
                        changed = true;
                    }
                    break;
                }
            }
            if (changed) {
                data.setDirty();
                PacketHandler.syncSquadsAll(data.squadRegistry.squads);
            }
        }
    }

    public void checkExpiry(Level level, BlockPos pos) {
        // пауза матча: ралли не истекает (срок сдвинет MatchPauseGuard при снятии паузы)
        if (level instanceof ServerLevel paused
                && com.pigeostudios.pwp.warfare.events.MatchPauseGuard.isPaused(paused)) {
            return;
        }
        if (this.expiryTick != -1L) {
            if (GameClock.worldTicks(level) >= this.expiryTick) {
                this.isDecay = true;
                level.removeBlock(pos, false);
                return;
            }
        }
        // ралли без отряда (отряд опустел/распущен/удалён админом или командой): раз в секунду — как истечение,
        // без тикетов. Отряд держит ралли, только если его rallyPos — этот блок (id мог достаться новому отряду)
        if (this.squadId != -1 && level instanceof ServerLevel sl && GameClock.worldTicks(level) % 20L == 0L) {
            WarfareWorldData data = WarfareWorldData.get(sl);
            boolean owned = false;
            for (WarfareWorldData.Squad s : data.squadRegistry.squads) {
                if (s.id == this.squadId) {
                    owned = pos.equals(s.rallyPos);
                    break;
                }
            }
            if (!owned) {
                this.isDecay = true;
                level.removeBlock(pos, false);
            }
        }
    }

    public void handleSoundClient() {
        DistExecutor.unsafeRunWhenOn(
                Dist.CLIENT, () -> () -> this.clientSoundRef = ClientHooks.playRallySound(this, this.clientSoundRef));
    }

    public void setRemoved() {
        if (this.level != null && this.level.isClientSide) {
            DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.stopRallySound(this.clientSoundRef));
        }
        super.setRemoved();
    }

    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putInt("SquadID", this.squadId);
        tag.putBoolean("IsDecay", this.isDecay);
        // срок ралли — в worldTicks (переживает рестарт), иначе после перезапуска ралли не истекало
        tag.putLong("ExpiryTick", this.expiryTick);
    }

    public void load(CompoundTag tag) {
        super.load(tag);
        this.squadId = tag.getInt("SquadID");
        this.isDecay = tag.getBoolean("IsDecay");
        this.expiryTick = tag.contains("ExpiryTick") ? tag.getLong("ExpiryTick") : -1L;
    }
}
