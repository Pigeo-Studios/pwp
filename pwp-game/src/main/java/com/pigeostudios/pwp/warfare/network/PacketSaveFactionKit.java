package com.pigeostudios.pwp.warfare.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.pigeostudios.pwp.warfare.menu.KitEditorMenu;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.core.CoreApi;
import com.pwp.api.util.PlayerFeedback;
import com.pwp.api.util.RequestGuard;
import com.pwp.api.util.ServerThread;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.network.NetworkEvent.Context;
import net.minecraftforge.registries.ForgeRegistries;

public class PacketSaveFactionKit {
    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(PacketSaveFactionKit.class);
    private final String faction;
    private final String kitName;
    private final String team;
    private final String category;
    private final String description;
    private final boolean isLeader;
    private final int maxTeam;
    private final int maxSquad;
    private final int minSquadPlayers;
    private final boolean[] resupplyFlags;
    private final boolean[] nbtFlags;
    private final Map<Integer, List<String>> slotSkins;

    public PacketSaveFactionKit(
            String faction,
            String kitName,
            String team,
            String category,
            String description,
            boolean isLeader,
            int maxTeam,
            int maxSquad,
            int minSquadPlayers,
            boolean[] resupplyFlags,
            boolean[] nbtFlags,
            Map<Integer, List<String>> slotSkins) {
        this.faction = faction;
        this.kitName = kitName;
        this.team = team;
        this.category = category;
        this.description = description;
        this.isLeader = isLeader;
        this.maxTeam = maxTeam;
        this.maxSquad = maxSquad;
        this.minSquadPlayers = minSquadPlayers;
        this.resupplyFlags = resupplyFlags;
        this.nbtFlags = nbtFlags;
        this.slotSkins = slotSkins != null ? slotSkins : new HashMap<>();
    }

    public static void encode(PacketSaveFactionKit msg, FriendlyByteBuf buf) {
        buf.writeUtf(msg.faction);
        buf.writeUtf(msg.kitName);
        buf.writeUtf(msg.team);
        buf.writeUtf(msg.category);
        buf.writeUtf(msg.description);
        buf.writeBoolean(msg.isLeader);
        buf.writeInt(msg.maxTeam);
        buf.writeInt(msg.maxSquad);
        buf.writeInt(msg.minSquadPlayers);

        for (int i = 0; i < 49; i++) {
            buf.writeBoolean(msg.resupplyFlags[i]);
        }

        for (int i = 0; i < 49; i++) {
            buf.writeBoolean(msg.nbtFlags[i]);
        }

        buf.writeInt(msg.slotSkins.size());
        for (Map.Entry<Integer, List<String>> e : msg.slotSkins.entrySet()) {
            buf.writeInt(e.getKey());
            buf.writeInt(e.getValue().size());
            for (String s : e.getValue()) buf.writeUtf(s);
        }
    }

    public static PacketSaveFactionKit decode(FriendlyByteBuf buf) {
        String f = buf.readUtf(PacketSaveKit.MAX_ID);
        String k = buf.readUtf(PacketSaveKit.MAX_ID);
        String t = buf.readUtf(PacketSaveKit.MAX_ID);
        String cat = buf.readUtf(PacketSaveKit.MAX_ID);
        String desc = buf.readUtf(PacketSaveKit.MAX_DESC);
        boolean l = buf.readBoolean();
        int mt = buf.readInt();
        int ms = buf.readInt();
        int minP = buf.readInt();
        boolean[] f1 = new boolean[49];

        for (int i = 0; i < 49; i++) {
            f1[i] = buf.readBoolean();
        }

        boolean[] f2 = new boolean[49];

        for (int i = 0; i < 49; i++) {
            f2[i] = buf.readBoolean();
        }

        Map<Integer, List<String>> skins = new HashMap<>();
        // лимиты чтения: слотов кита 49, скинов на слот — не больше MAX_SKINS_PER_SLOT (битый пакет не раздует память)
        int skinCount = PacketSaveKit.readCount(buf, 49);
        for (int i = 0; i < skinCount; i++) {
            int slot = buf.readInt();
            int listSize = PacketSaveKit.readCount(buf, PacketSaveKit.MAX_SKINS_PER_SLOT);
            List<String> ids = new ArrayList<>();
            for (int j = 0; j < listSize; j++) ids.add(buf.readUtf(PacketSaveKit.MAX_ID));
            skins.put(slot, ids);
        }

        return new PacketSaveFactionKit(f, k, t, cat, desc, l, mt, ms, minP, f1, f2, skins);
    }

    private static final RequestGuard GUARD = new RequestGuard(1000);

    public static void handle(PacketSaveFactionKit msg, Supplier<Context> ctx) {
        ctx.get().enqueueWork(() -> {
            ServerPlayer player = ctx.get().getSender();
            if (player == null) return;
            // право — по таблице StaffPerm (CONTENT_KITS), отказ — в аудит и игроку
            String what = msg.faction + "/" + msg.kitName;
            if (!EditorAudit.allowed(player, "factionKit.save", what)) {
                PlayerFeedback.deny(player, "pwpwarfare.msg.no_permission");
                return;
            }
            if (player.containerMenu instanceof KitEditorMenu menu) {
                WarfareWorldData data = WarfareWorldData.get(player.serverLevel());

                JsonArray itemsArray = new JsonArray();
                for (int i = 0; i < 49; i++) {
                    ItemStack stack = menu.kitInventory.getItem(i);
                    if (!stack.isEmpty()) {
                        JsonObject itemJson = new JsonObject();
                        itemJson.addProperty("slot", i);
                        itemJson.addProperty("resupply", msg.resupplyFlags[i]);
                        itemJson.addProperty("saveNbt", msg.nbtFlags[i]);

                        JsonObject itemData = new JsonObject();
                        ResourceLocation registryName = ForgeRegistries.ITEMS.getKey(stack.getItem());
                        itemData.addProperty("id", registryName != null ? registryName.toString() : "minecraft:air");
                        itemData.addProperty("Count", stack.getCount());

                        if (stack.hasTag()) {
                            try {
                                CompoundTag tag = stack.getTag();
                                JsonObject tagJson = nbtToJson(tag);
                                if (tagJson != null) itemData.add("tag", tagJson);
                            } catch (Exception ignored) {
                                PWP_LOG.warn("PacketSaveFactionKit.handle: исключение", ignored);
                            }
                        }

                        itemJson.add("item", itemData);
                        itemsArray.add(itemJson);
                    }
                }

                JsonObject slotSkinsJson = new JsonObject();
                for (Map.Entry<Integer, List<String>> e : msg.slotSkins.entrySet()) {
                    JsonArray list = new JsonArray();
                    for (String s : e.getValue()) list.add(s);
                    slotSkinsJson.add(String.valueOf(e.getKey()), list);
                }

                JsonObject kitPayload = new JsonObject();
                kitPayload.addProperty("kitName", msg.kitName);
                kitPayload.addProperty("category", msg.category);
                kitPayload.addProperty("description", msg.description);
                kitPayload.addProperty("leaderOnly", msg.isLeader);
                kitPayload.addProperty("maxPerTeam", msg.maxTeam);
                kitPayload.addProperty("maxPerSquad", msg.maxSquad);
                kitPayload.addProperty("minSquadPlayers", msg.minSquadPlayers);
                kitPayload.addProperty("items", itemsArray.toString());
                kitPayload.addProperty("slotSkins", slotSkinsJson.toString());

                // Сохранение в API — в фоне; локальная копия кита ниже обновляется сразу
                // Антиспам: пока предыдущее сохранение в полёте — новое не принимается
                boolean started = ServerThread.guardedForPlayer(
                        GUARD,
                        "saveFactionKit",
                        player,
                        () -> CoreApi.saveFactionKit(msg.faction, msg.kitName, kitPayload),
                        (online, saveResult) -> {
                            if (CoreApi.isSuccess(saveResult)) {
                                EditorAudit.ok(online, "factionKit.save", what);
                            } else {
                                EditorAudit.failed(online, "factionKit.save", what, "core_save_failed");
                                LogUtils.getLogger()
                                        .warn("Core API save failed for faction kit {}/{}", msg.faction, msg.kitName);
                                online.displayClientMessage(
                                        Component.translatable("pwpwarfare.msg.save.kit_failed"), false);
                            }
                        });
                if (!started) {
                    player.displayClientMessage(Component.translatable("pwpwarfare.msg.save.in_progress"), true);
                    return;
                }

                WarfareWorldData.KitInfo kit = null;
                if (msg.team.equalsIgnoreCase("BLUE")) {
                    kit = data.blueKits.get(msg.kitName);
                } else if (msg.team.equalsIgnoreCase("RED")) {
                    kit = data.redKits.get(msg.kitName);
                }

                if (kit != null) {
                    kit.category = msg.category;
                    kit.description = msg.description;
                    kit.isLeaderOnly = msg.isLeader;
                    kit.maxPerTeam = msg.maxTeam;
                    kit.maxPerSquad = msg.maxSquad;
                    kit.minSquadPlayers = msg.minSquadPlayers;
                    kit.resupplyFlags = msg.resupplyFlags;
                    kit.saveNbtFlags = msg.nbtFlags;
                    kit.slotSkins = msg.slotSkins;
                    for (int i = 0; i < 49; i++) {
                        kit.inventory.set(i, menu.kitInventory.getItem(i).copy());
                    }
                    data.setDirty();
                    PacketHandler.sendToAllClients(player.serverLevel(), data);

                    // Broadcast updated kit menu to all players on the same team
                    for (ServerPlayer p : player.server.getPlayerList().getPlayers()) {
                        if (p.getTeam() != null
                                && p.getTeam().getName().toUpperCase().equals(msg.team)) {
                            PacketRequestKitMenu.sendKitMenu(p, data);
                        }
                    }
                }

                player.displayClientMessage(Component.translatable("gui.pwpwarfare.kit_editor.saved"), true);
            }
        });
        ctx.get().setPacketHandled(true);
    }

    public static JsonObject nbtToJson(CompoundTag tag) {
        if (tag == null || tag.isEmpty()) return null;
        JsonObject json = new JsonObject();
        for (String key : tag.getAllKeys()) {
            var base = tag.get(key);
            if (base instanceof CompoundTag) {
                JsonObject child = nbtToJson((CompoundTag) base);
                if (child != null) json.add(key, child);
            } else if (base instanceof net.minecraft.nbt.StringTag) {
                json.addProperty(key, base.getAsString());
            } else if (base instanceof net.minecraft.nbt.IntTag) {
                json.addProperty(key, ((net.minecraft.nbt.IntTag) base).getAsInt());
            } else if (base instanceof net.minecraft.nbt.ByteTag) {
                json.addProperty(key, ((net.minecraft.nbt.ByteTag) base).getAsByte());
            } else if (base instanceof net.minecraft.nbt.ShortTag) {
                json.addProperty(key, ((net.minecraft.nbt.ShortTag) base).getAsShort());
            } else if (base instanceof net.minecraft.nbt.LongTag) {
                json.addProperty(key, ((net.minecraft.nbt.LongTag) base).getAsLong());
            } else if (base instanceof net.minecraft.nbt.FloatTag) {
                json.addProperty(key, ((net.minecraft.nbt.FloatTag) base).getAsFloat());
            } else if (base instanceof net.minecraft.nbt.DoubleTag) {
                json.addProperty(key, ((net.minecraft.nbt.DoubleTag) base).getAsDouble());
            } else if (base instanceof net.minecraft.nbt.ListTag listTag) {
                JsonArray arr = new JsonArray();
                for (int i = 0; i < listTag.size(); i++) {
                    var elem = listTag.get(i);
                    if (elem instanceof CompoundTag) {
                        JsonObject child = nbtToJson((CompoundTag) elem);
                        if (child != null) arr.add(child);
                    } else {
                        arr.add(elem.getAsString());
                    }
                }
                json.add(key, arr);
            }
        }
        return json;
    }
}
