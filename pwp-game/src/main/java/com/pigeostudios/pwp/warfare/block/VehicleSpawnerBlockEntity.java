package com.pigeostudios.pwp.warfare.block;

import com.pigeostudios.pwp.warfare.data.FactionVehicleData;
import com.pigeostudios.pwp.warfare.item.SupplyTruckMarkerItem;
import com.pigeostudios.pwp.warfare.item.VehicleMarkerItem;
import com.pigeostudios.pwp.warfare.match.TeamVisibility;
import com.pigeostudios.pwp.warfare.menu.VehicleSpawnerMenu;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.time.GameClock;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemStackHandler;
import org.jetbrains.annotations.Nullable;

// Сущность блока спаунера техники
// Управляет таймерами возрождения, инвентарём и спауном транспортных средств
public class VehicleSpawnerBlockEntity extends BlockEntity implements MenuProvider {
    public final ItemStackHandler inventory = new ItemStackHandler(33) {
        protected void onContentsChanged(int slot) {
            VehicleSpawnerBlockEntity.this.setChanged();
            if (slot == 0) syncToWorldData();
        }
    };
    public float vehicleYaw = 0.0F;
    public int respawnTimeSettings = 60;
    public int initialTimeSettings = 60;
    public String vehicleIdString = "";
    public String vehicleName = "";
    public long targetSpawnTick = 0L;
    public boolean hasSpawnedOnce = false;
    private UUID lastVehicleUUID = null;
    private int loadTimer = 60;
    /** Команда маркера на клиенте: приходит всем в общем теге, полный тег — только своим ({@link #sendTeamData}). */
    private String clientTeam = "NEUTRAL";

    public VehicleSpawnerBlockEntity(BlockPos pos, BlockState state) {
        super((BlockEntityType) ModBlocks.VEHICLE_SPAWNER_BE.get(), pos, state);
    }

    public void onLoad() {
        super.onLoad();
        this.loadTimer = 60;
        syncToWorldData();
    }

    public void setRemoved() {
        if (this.level != null && !this.level.isClientSide) {
            WarfareWorldData data = WarfareWorldData.get((ServerLevel) this.level);
            data.vehicles.spawnerInfos.removeIf(s -> s.pos != null && s.pos.equals(this.worldPosition));
        }
        super.setRemoved();
    }

    public void syncToWorldData() {
        if (this.level == null || this.level.isClientSide) return;
        WarfareWorldData data = WarfareWorldData.get((ServerLevel) this.level);
        data.vehicles.spawnerInfos.removeIf(s -> s.pos != null && s.pos.equals(this.worldPosition));
        WarfareWorldData.SpawnerInfo info = getSpawnerInfo();
        if (info != null) {
            data.vehicles.spawnerInfos.add(info);
            data.setDirty();
        }
    }

    public void loadDefaultsFromFactionVehicle(FactionVehicleData veh) {
        if (veh == null) return;
        if (!veh.vehicleId.isEmpty()) this.vehicleIdString = veh.vehicleId;
        this.vehicleYaw = veh.yaw;
        this.respawnTimeSettings = veh.respawnTime;
        this.initialTimeSettings = veh.initialTime;
        // slot 0 = modifier/marker
        if (!veh.inventory.get(0).isEmpty()) {
            this.inventory.setStackInSlot(0, veh.inventory.get(0).copy());
        }
        // slots 1-32 = vehicle contents
        for (int i = 1; i < 33 && i < veh.inventory.size(); i++) {
            if (!veh.inventory.get(i).isEmpty()) {
                this.inventory.setStackInSlot(i, veh.inventory.get(i).copy());
            }
        }
        this.setChanged();
        syncToClient();
        syncToWorldData();
    }

    /** Команда спавнера: на сервере — по маркеру в слоте 0, на клиенте — из общего тега ({@link #getUpdateTag}). */
    public static String getSpawnerTeam(VehicleSpawnerBlockEntity be) {
        if (be.level != null && be.level.isClientSide) return be.clientTeam;
        ItemStack modifierStack = be.inventory.getStackInSlot(0);
        if (!modifierStack.isEmpty()) {
            if (modifierStack.getItem() instanceof VehicleMarkerItem marker) {
                return marker.getTeam();
            } else if (modifierStack.getItem() instanceof SupplyTruckMarkerItem supply) {
                return supply.getTeam();
            }
        }
        return "NEUTRAL";
    }

    // Тик спаунера: управляет таймерами возрождения и спаунит технику
    public static void tick(Level level, BlockPos pos, BlockState state, VehicleSpawnerBlockEntity be) {
        if (!level.isClientSide) {
            if (be.loadTimer > 0) {
                be.loadTimer--;
            } else {
                WarfareWorldData data = WarfareWorldData.get((ServerLevel) level);
                // стейджинг (этап 4): техника стоит в мейне с начала ожидания, выезд до GO держит удержание мейна
                if (data.match.isGameStarted || data.match.waitingActive || data.match.countdownActive) {
                    // During invasion setup: skip vehicle spawn for attackers
                    if (data.match.invasionSetupActive) {
                        String vTeam = getSpawnerTeam(be);
                        if (!vTeam.equalsIgnoreCase(data.match.invasionDefender)) {
                            if (be.hasSpawnedOnce || be.targetSpawnTick != 0L || be.lastVehicleUUID != null) {
                                be.hasSpawnedOnce = false;
                                be.targetSpawnTick = 0L;
                                be.lastVehicleUUID = null;
                                be.setChanged();
                                be.syncToClient();
                                be.syncToWorldData();
                            }
                            return;
                        }
                    }
                    long currentTick = GameClock.worldTicks(level);
                    boolean vehicleExistsGlobally = data.vehicles.markedVehicles.stream()
                            .anyMatch(v -> v.spawnerPos != null && v.spawnerPos.equals(pos));
                    if (vehicleExistsGlobally) {
                        if (be.targetSpawnTick != 0L) {
                            be.targetSpawnTick = 0L;
                            be.setChanged();
                            be.syncToClient();
                            be.syncToWorldData();
                        }
                    } else {
                        if (be.lastVehicleUUID != null) {
                            be.lastVehicleUUID = null;
                            int delay = be.respawnTimeSettings * 20;
                            be.targetSpawnTick = currentTick + delay;
                            be.setChanged();
                            be.syncToClient();
                            be.syncToWorldData();
                        }

                        if (be.targetSpawnTick == 0L && !be.hasSpawnedOnce) {
                            int delay = be.initialTimeSettings * 20;
                            be.targetSpawnTick = currentTick + delay;
                            be.setChanged();
                            be.syncToClient();
                            be.syncToWorldData();
                        }

                        if (be.targetSpawnTick != 0L && currentTick >= be.targetSpawnTick) {
                            be.spawnVehicle();
                            be.targetSpawnTick = 0L;
                            be.setChanged();
                            be.syncToClient();
                            be.syncToWorldData();
                        }
                    }
                } else {
                    if (be.hasSpawnedOnce || be.targetSpawnTick != 0L || be.lastVehicleUUID != null) {
                        be.hasSpawnedOnce = false;
                        be.targetSpawnTick = 0L;
                        be.lastVehicleUUID = null;
                        be.setChanged();
                        be.syncToClient();
                        be.syncToWorldData();
                    }
                }
            }
        }
    }

    // Создаёт транспортное средство с настройками из инвентаря спаунера (общий код с площадкой техники, этап 16b)
    private void spawnVehicle() {
        if (!(this.level instanceof ServerLevel sl)) return;
        Entity entity = com.pigeostudios.pwp.warfare.server.VehicleSpawning.spawn(
                sl, this.worldPosition, this.vehicleYaw, this.vehicleIdString, this.inventory::getStackInSlot, "");
        if (entity != null) {
            this.lastVehicleUUID = entity.getUUID();
            this.hasSpawnedOnce = true;
            this.setChanged();
        }
    }

    private void insertItemIntoSlot(IItemHandler handler, int slot, ItemStack stack) {
        if (slot < handler.getSlots()) {
            if (handler instanceof IItemHandlerModifiable modifiable) {
                modifiable.setStackInSlot(slot, stack);
            } else {
                handler.insertItem(slot, stack, false);
            }
        }
    }

    /**
     * Синхронизирует спавнер с клиентами: всем, кто прогрузил чанк, — только команду ({@link #getUpdateTag}); таймер,
     * машина и груз — своей команде, модератору-наблюдателю и админу с инструментом спавнеров ({@link #sendTeamData}).
     */
    public void syncToClient() {
        if (this.level != null && !this.level.isClientSide) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 3);
            this.sendTeamData();
        }
    }

    /** Видит ли игрок полный тег спавнера: своя команда, наблюдатель с правом обзора, админ с инструментом. */
    public boolean seesFull(ServerPlayer p) {
        return VehicleSpawnerBlock.seesSpawners(p)
                || TeamVisibility.visible(getSpawnerTeam(this), PacketHandler.viewerKey(p));
    }

    /** Полный тег одному игроку (без проверки права — её делает вызывающий). */
    public void sendTeamData(ServerPlayer p) {
        if (p.connection == null) return;
        p.connection.send(ClientboundBlockEntityDataPacket.create(this, be -> {
            CompoundTag tag = be.saveWithoutMetadata();
            tag.putString("Team", getSpawnerTeam(this));
            return tag;
        }));
    }

    private void sendTeamData() {
        if (!(this.level instanceof ServerLevel sl)) return;
        for (ServerPlayer p : sl.getChunkSource().chunkMap.getPlayers(new ChunkPos(this.worldPosition), false)) {
            if (this.seesFull(p)) this.sendTeamData(p);
        }
    }

    public WarfareWorldData.SpawnerInfo getSpawnerInfo() {
        if (this.level == null) return null;
        if (this.vehicleIdString == null || this.vehicleIdString.trim().isEmpty()) return null;
        ItemStack modifierStack = this.inventory.getStackInSlot(0);
        if (modifierStack.isEmpty()) return null;
        String team = "NEUTRAL";
        String type = "DEFAULT";
        int penalty = 0;
        if (modifierStack.getItem() instanceof VehicleMarkerItem marker) {
            team = marker.getTeam();
            type = marker.getType();
            penalty = marker.getPenalty();
        } else if (modifierStack.getItem() instanceof SupplyTruckMarkerItem supply) {
            team = supply.getTeam();
            type = supply.getVehicleType();
            penalty = supply.getPenalty();
        } else {
            return null;
        }
        var info = new WarfareWorldData.SpawnerInfo(
                this.worldPosition,
                team,
                type,
                penalty,
                this.respawnTimeSettings,
                this.targetSpawnTick,
                false,
                this.hasSpawnedOnce);
        info.vehicleId = this.vehicleIdString == null ? "" : this.vehicleIdString;
        return info;
    }

    public void load(CompoundTag tag) {
        super.load(tag);
        if (tag.contains("Inventory")) {
            this.inventory.deserializeNBT(tag.getCompound("Inventory"));
        }

        if (this.inventory.getSlots() < 33) {
            this.inventory.setSize(33);
        }

        this.respawnTimeSettings = tag.getInt("RespawnTime");
        this.initialTimeSettings = tag.getInt("InitialTime");
        this.targetSpawnTick = tag.getLong("TargetSpawnTick");
        this.hasSpawnedOnce = tag.getBoolean("HasSpawnedOnce");
        this.vehicleIdString = tag.getString("VehicleID");
        this.vehicleName = tag.getString("VehicleName");
        this.vehicleYaw = tag.getFloat("VehicleYaw");
        if (tag.hasUUID("LastVehicle")) {
            this.lastVehicleUUID = tag.getUUID("LastVehicle");
        }
    }

    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.put("Inventory", this.inventory.serializeNBT());
        tag.putInt("RespawnTime", this.respawnTimeSettings);
        tag.putInt("InitialTime", this.initialTimeSettings);
        tag.putLong("TargetSpawnTick", this.targetSpawnTick);
        tag.putBoolean("HasSpawnedOnce", this.hasSpawnedOnce);
        tag.putString("VehicleID", this.vehicleIdString);
        tag.putString("VehicleName", this.vehicleName);
        tag.putFloat("VehicleYaw", this.vehicleYaw);
        if (this.lastVehicleUUID != null) {
            tag.putUUID("LastVehicle", this.lastVehicleUUID);
        }
    }

    /**
     * Общий тег — уходит всем, кто прогрузил чанк, и врагу тоже: только команда маркера (цвет таймера своим). Таймер
     * выезда, машина и груз — {@link #sendTeamData}; диск — полный {@link #saveAdditional}.
     */
    public CompoundTag getUpdateTag() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Team", getSpawnerTeam(this));
        return tag;
    }

    /** Клиент: общий тег несёт только команду — остальные поля не сбрасываем, читаем лишь пришедшие. */
    @Override
    public void handleUpdateTag(CompoundTag tag) {
        this.readClient(tag);
    }

    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        if (pkt.getTag() != null) this.readClient(pkt.getTag());
    }

    private void readClient(CompoundTag tag) {
        if (tag.contains("Team")) this.clientTeam = tag.getString("Team");
        if (tag.contains("Inventory")) this.inventory.deserializeNBT(tag.getCompound("Inventory"));
        if (this.inventory.getSlots() < 33) this.inventory.setSize(33);
        if (tag.contains("RespawnTime")) this.respawnTimeSettings = tag.getInt("RespawnTime");
        if (tag.contains("InitialTime")) this.initialTimeSettings = tag.getInt("InitialTime");
        if (tag.contains("TargetSpawnTick")) this.targetSpawnTick = tag.getLong("TargetSpawnTick");
        if (tag.contains("HasSpawnedOnce")) this.hasSpawnedOnce = tag.getBoolean("HasSpawnedOnce");
        if (tag.contains("VehicleID")) this.vehicleIdString = tag.getString("VehicleID");
        if (tag.contains("VehicleName")) this.vehicleName = tag.getString("VehicleName");
        if (tag.contains("VehicleYaw")) this.vehicleYaw = tag.getFloat("VehicleYaw");
    }

    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public Component getDisplayName() {
        return Component.translatable("pwpwarfare.container.vehicle_spawner_config");
    }

    @Nullable
    public AbstractContainerMenu createMenu(int id, Inventory playerInv, Player player) {
        return new VehicleSpawnerMenu(id, playerInv, this);
    }
}
