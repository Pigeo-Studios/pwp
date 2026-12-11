package com.pigeostudios.pwp.warfare.network;

import com.pigeostudios.pwp.warfare.data.state.WarfareData;
import com.pigeostudios.pwp.warfare.data.state.WarfareKeys;
import com.pigeostudios.pwp.warfare.events.GameLogicEvents;
import com.pigeostudios.pwp.warfare.item.ModItems;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.api.util.PlayerFeedback;
import java.util.*;
import java.util.Map.Entry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;

// Обработчик пополнения запасов: выдача китов, ресапплай предметов,
// работа с Curios API и применение отложенных китов при респавне
public class ResupplyHandler {
    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(ResupplyHandler.class);
    // Выдаёт игроку полный набор предметов из указанного кита
    public static void applyKitToPlayer(ServerPlayer player, WarfareWorldData.KitInfo kit) {
        Inventory pInv = player.getInventory();
        pInv.clearContent();
        clearCurios(player);
        Map<Integer, CompoundTag> savedTags = GameLogicEvents.PERSISTENT_NBT_STORAGE.remove(player.getUUID());

        for (int i = 0; i < 49; i++) {
            ItemStack kitStack = (ItemStack) kit.inventory.get(i);
            if (kitStack.isEmpty()) continue;
            // Альтернативные слоты (__ALT__ в slotSkins) — только выбор в меню деплоя, не выдаются
            if (isAltSlot(kit, i)) continue;
            {
                ItemStack itemToGive = kitStack.copy();
                if (i < kit.saveNbtFlags.length
                        && kit.saveNbtFlags[i]
                        && savedTags != null
                        && savedTags.containsKey(i)) {
                    itemToGive.setTag(savedTags.get(i));
                }

                // Скин НЕ подменяет предмет кита (этап 8 беты): раньше надетый «скин-предмет» менял сам предмет
                // слота (и мог сменить GunId). Вид ствола меняет только WeaponSkinService (GunDisplayId + PwpSkin).

                if (i < 41) {
                    pInv.setItem(i, itemToGive);
                } else {
                    boolean equipped = false;
                    if (ModList.get().isLoaded("curios")) {
                        equipped = tryEquipInCurios(player, itemToGive);
                    }

                    if (!equipped && !pInv.add(itemToGive)) {
                        player.drop(itemToGive, false);
                    }
                }
            }
        }

        WarfareData.of(player).putString(WarfareKeys.CURRENT_KIT, kit.name);
        // Синхронизируем применённый кит клиенту (ClientData.myCurrentKit)
        com.pigeostudios.pwp.warfare.events.KitUtil.syncMyKit(player);
        // Apply slot selections (alternatives chosen in deploy screen)
        applySlotSelections(player, kit);
        // ночной слой — фонари на стволы (после выбора альтернатив: ставятся на итоговые стволы)
        com.pigeostudios.pwp.warfare.server.NightLightsService.equip(player);
        // скин, отделка и нож — сразу на выданные предметы (иначе до 2 с ствол без отделки)
        com.pwp.cosmetics.WeaponSkinService.apply(player);

        PacketHandler.broadcastPlayerSkin(player);
    }

    public static void clearCurios(ServerPlayer player) {
        if (ModList.get().isLoaded("curios")) {
            try {
                CuriosApi.getCuriosInventory(player).ifPresent(handler -> {
                    for (ICurioStacksHandler entry : handler.getCurios().values()) {
                        IDynamicStackHandler stacks = entry.getStacks();

                        for (int i = 0; i < stacks.getSlots(); i++) {
                            stacks.setStackInSlot(i, ItemStack.EMPTY);
                        }
                    }
                });
            } catch (Exception ex) {
                com.pwp.api.util.LogOnce.warn(
                        PWP_LOG, "ResupplyHandler:117", "ResupplyHandler.clearCurios: исключение", ex);
            }
        }
    }

    /** Надетое в Curios (копии): «снаряжение как у меня» для ботов «Режиссёра». */
    public static java.util.List<ItemStack> curioStacks(ServerPlayer player) {
        java.util.List<ItemStack> out = new java.util.ArrayList<>();
        if (!ModList.get().isLoaded("curios")) return out;
        try {
            CuriosApi.getCuriosInventory(player).ifPresent(handler -> {
                for (ICurioStacksHandler entry : handler.getCurios().values()) {
                    IDynamicStackHandler stacks = entry.getStacks();
                    for (int i = 0; i < stacks.getSlots(); i++) {
                        if (!stacks.getStackInSlot(i).isEmpty())
                            out.add(stacks.getStackInSlot(i).copy());
                    }
                }
            });
        } catch (RuntimeException ex) {
            com.pwp.api.util.LogOnce.warn(PWP_LOG, "ResupplyHandler:curios", "ResupplyHandler.curioStacks", ex);
        }
        return out;
    }

    /** Надеть предмет в свободный подходящий слот Curios; не влез — в инвентарь. */
    public static void equipCurio(ServerPlayer player, ItemStack stack) {
        ItemStack copy = stack.copy();
        boolean equipped = ModList.get().isLoaded("curios") && tryEquipInCurios(player, copy);
        if (!equipped && !copy.isEmpty()) player.getInventory().add(copy);
    }

    private static boolean tryEquipInCurios(ServerPlayer player, ItemStack stack) {
        try {
            return CuriosApi.getCuriosInventory(player)
                    .map(handler -> {
                        for (Entry<String, ICurioStacksHandler> entry :
                                handler.getCurios().entrySet()) {
                            IDynamicStackHandler stacksHandler =
                                    entry.getValue().getStacks();

                            for (int i = 0; i < stacksHandler.getSlots(); i++) {
                                if (stacksHandler.getStackInSlot(i).isEmpty() && stacksHandler.isItemValid(i, stack)) {
                                    stacksHandler.setStackInSlot(i, stack.copy());
                                    stack.setCount(0);
                                    return true;
                                }
                            }
                        }

                        return false;
                    })
                    .orElse(false);
        } catch (Exception e) {
            return false;
        }
    }

    // Пополняет недостающие предметы экипировки по флагам resupplyFlags
    public static boolean resupplyPlayer(ServerPlayer player, WarfareWorldData.KitInfo kit, boolean isAmmoBagSource) {
        return resupplyPlayer(player, kit, isAmmoBagSource, 1.0);
    }

    /**
     * Пополнить кит на долю {@code fraction} недостающего (1 — всё; частичное пополнение ФОБа/ящика, когда
     * боеприпасов меньше цены роли — {@link com.pigeostudios.pwp.warfare.build.FobSupply#give}).
     */
    public static boolean resupplyPlayer(
            ServerPlayer player, WarfareWorldData.KitInfo kit, boolean isAmmoBagSource, double fraction) {
        boolean gaveSomething = false;
        Inventory pInv = player.getInventory();
        for (int[] d : deficits(player, kit, isAmmoBagSource)) {
            ItemStack targetStack = kit.inventory.get(d[0]);
            int deficit = com.pigeostudios.pwp.warfare.build.FobSupply.give(d[1], fraction);
            if (deficit <= 0) continue;
            gaveSomething = true;
            while (deficit > 0) {
                int toGive = Math.min(deficit, targetStack.getMaxStackSize());
                ItemStack addStack = targetStack.copy();
                addStack.setCount(toGive);
                if (!pInv.add(addStack)) {
                    player.drop(addStack, false);
                }
                deficit -= toGive;
            }
        }
        return gaveSomething;
    }

    /** Недостающее и всего (в единицах) пополняемого снаряжения кита: {@code [missing, total]}. */
    public static int[] missingUnits(ServerPlayer player, WarfareWorldData.KitInfo kit, boolean isAmmoBagSource) {
        int missing = 0;
        int total = 0;
        for (int[] d : deficits(player, kit, isAmmoBagSource)) {
            missing += Math.max(0, d[1]);
            total += d[2];
        }
        return new int[] {missing, total};
    }

    /** По каждому уникальному пополняемому предмету кита: {слот кита, нехватка, нужно по киту}. */
    private static List<int[]> deficits(ServerPlayer player, WarfareWorldData.KitInfo kit, boolean isAmmoBagSource) {
        List<int[]> out = new ArrayList<>();
        Inventory pInv = player.getInventory();
        List<ItemStack> processedItems = new ArrayList<>();
        for (int i = 0; i < 49; i++) {
            if (!kit.resupplyFlags[i]) continue;
            ItemStack targetStack = kit.inventory.get(i);
            if (targetStack.isEmpty() || (isAmmoBagSource && targetStack.getItem() == ModItems.AMMO_BAG.get())) {
                continue;
            }
            boolean alreadyProcessed = false;
            for (ItemStack processed : processedItems) {
                if (ItemStack.isSameItemSameTags(processed, targetStack)) {
                    alreadyProcessed = true;
                    break;
                }
            }
            if (alreadyProcessed) continue;
            processedItems.add(targetStack);
            int totalKitNeeds = 0;
            for (int k = 0; k < 49; k++) {
                if (kit.resupplyFlags[k] && ItemStack.isSameItemSameTags(kit.inventory.get(k), targetStack)) {
                    totalKitNeeds += kit.inventory.get(k).getCount();
                }
            }
            int totalPlayerHas = 0;
            for (int j = 0; j < pInv.getContainerSize(); j++) {
                ItemStack st = pInv.getItem(j);
                if (ItemStack.isSameItemSameTags(st, targetStack)) totalPlayerHas += st.getCount();
            }
            if (ModList.get().isLoaded("curios")) totalPlayerHas += countInCurios(player, targetStack);
            out.add(new int[] {i, totalKitNeeds - totalPlayerHas, totalKitNeeds});
        }
        return out;
    }

    /**
     * Пополнение кита за боеприпасы (ФОБ, ящик боеприпасов): цена по роли, частично, если очков мало
     * ({@link com.pigeostudios.pwp.warfare.build.FobSupply#refill}). Сам выдаёт предметы; списать
     * {@code spend()} — вызывающему. Нет кита — отказ с причиной.
     */
    public static com.pigeostudios.pwp.warfare.build.FobSupply.Refill refillKit(ServerPlayer player, int available) {
        return refillKit(player, available, false);
    }

    /** То же; {@code fromBag} — источник мешок стрелка: сам мешок из него не выдаётся. */
    public static com.pigeostudios.pwp.warfare.build.FobSupply.Refill refillKit(
            ServerPlayer player, int available, boolean fromBag) {
        String kitName = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String t = player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "NEUTRAL";
        WarfareWorldData.KitInfo kit = kitName.isEmpty() || kitName.equals("Unassigned")
                ? null
                : data.effectiveKits(t).get(kitName);
        if (kit == null) {
            return new com.pigeostudios.pwp.warfare.build.FobSupply.Refill(0, 0, "pwpwarfare.msg.kit.not_equipped");
        }
        int[] mu = missingUnits(player, kit, fromBag);
        var r = com.pigeostudios.pwp.warfare.build.FobSupply.refill(
                mu[0],
                mu[1],
                com.pigeostudios.pwp.warfare.build.FobSupply.roleCost(kitName),
                available,
                player.isCreative());
        if (r.denyKey() == null) resupplyPlayer(player, kit, fromBag, r.fraction());
        return r;
    }

    /**
     * Пополнение из мешка стрелка по цене предметов ({@link com.pigeostudios.pwp.warfare.build.AmmoBagCost}): каждый
     * предмет кита стоит своё, дешёвое выдаётся первым. Сам выдаёт предметы; списать {@code spend()} — вызывающему.
     * Итог — в форме {@code Refill} (доля — выдано из недостающего) для общего {@link #tellRefill}.
     */
    public static com.pigeostudios.pwp.warfare.build.FobSupply.Refill refillFromBag(
            ServerPlayer player, int available) {
        String kitName = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
        WarfareWorldData data = WarfareWorldData.get(player.serverLevel());
        String t = player.getTeam() != null ? player.getTeam().getName().toUpperCase() : "NEUTRAL";
        WarfareWorldData.KitInfo kit = kitName.isEmpty() || kitName.equals("Unassigned")
                ? null
                : data.effectiveKits(t).get(kitName);
        if (kit == null) {
            return new com.pigeostudios.pwp.warfare.build.FobSupply.Refill(0, 0, "pwpwarfare.msg.kit.not_equipped");
        }
        List<int[]> defs = deficits(player, kit, true);
        List<com.pigeostudios.pwp.warfare.build.AmmoBagCost.Need> needs = new ArrayList<>();
        int missing = 0;
        for (int[] d : defs) {
            ItemStack st = kit.inventory.get(d[0]);
            String id = String.valueOf(net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(st.getItem()));
            needs.add(new com.pigeostudios.pwp.warfare.build.AmmoBagCost.Need(
                    com.pigeostudios.pwp.warfare.build.AmmoBagCost.kindOf(id), Math.max(0, d[1])));
            missing += Math.max(0, d[1]);
        }
        var plan = com.pigeostudios.pwp.warfare.build.AmmoBagCost.plan(needs, available, player.isCreative());
        if (plan.denyKey() != null) {
            return new com.pigeostudios.pwp.warfare.build.FobSupply.Refill(0, 0, plan.denyKey());
        }
        Inventory pInv = player.getInventory();
        for (int i = 0; i < defs.size(); i++) {
            int left = plan.give()[i];
            ItemStack target = kit.inventory.get(defs.get(i)[0]);
            while (left > 0) {
                int n = Math.min(left, target.getMaxStackSize());
                ItemStack add = target.copy();
                add.setCount(n);
                if (!pInv.add(add)) player.drop(add, false);
                left -= n;
            }
        }
        double fraction = missing <= 0 ? 1 : Math.min(1, plan.given() / (double) missing);
        return new com.pigeostudios.pwp.warfare.build.FobSupply.Refill(plan.spend(), fraction, null);
    }

    /** Сообщение игроку по итогу пополнения (полное / частичное / отказ). */
    public static void tellRefill(ServerPlayer player, com.pigeostudios.pwp.warfare.build.FobSupply.Refill r) {
        if (r.denyKey() != null) {
            com.pwp.api.util.PlayerFeedback.deny(player, r.denyKey());
        } else if (r.fraction() < 1) {
            com.pwp.api.util.PlayerFeedback.info(
                    player, "pwpwarfare.msg.resupply.partial", r.spend(), Math.round(r.fraction() * 100));
        } else {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                                    "pwpwarfare.msg.resupply.kit_resupplied", r.spend())
                            .withStyle(net.minecraft.ChatFormatting.GREEN),
                    true);
        }
    }

    private static int countInCurios(ServerPlayer player, ItemStack target) {
        return CuriosApi.getCuriosInventory(player)
                .map(handler -> {
                    int count = 0;

                    for (ICurioStacksHandler entry : handler.getCurios().values()) {
                        IDynamicStackHandler stacks = entry.getStacks();

                        for (int i = 0; i < stacks.getSlots(); i++) {
                            ItemStack s = stacks.getStackInSlot(i);
                            if (ItemStack.isSameItemSameTags(s, target)) {
                                count += s.getCount();
                            }
                        }
                    }

                    return count;
                })
                .orElse(0);
    }

    // Применяет отложенный кит (WARFARE_PendingKit) при возрождении игрока
    private static void applySlotSelections(ServerPlayer player, WarfareWorldData.KitInfo kit) {
        CompoundTag selTag = WarfareData.of(player).getCompound(WarfareKeys.SLOT_SELECTIONS);
        if (selTag.isEmpty() || kit.slotSkins == null || kit.slotSkins.isEmpty()) return;

        // Slot index for each target label
        Map<String, Integer> targetSlots = Map.of("PRIMARY", 0, "SECONDARY", 1, "THROWABLE", 2, "SPECIAL", 3);
        String prefix = "__ALT__";

        for (String label : targetSlots.keySet()) {
            if (!selTag.contains(label)) continue;
            int desiredIdx = selTag.getInt(label);
            if (desiredIdx <= 0) continue;

            // Find the desiredIdx-th __ALT__label slot in slotSkins
            // Индекс из меню деплоя: 1 = первая альтернатива, 2 = вторая (0 = дефолт, пропускается выше)
            int found = -1, count = 0;
            for (var e : kit.slotSkins.entrySet()) {
                for (String skinVal : e.getValue()) {
                    if (skinVal.equals(prefix + label)) {
                        if (count == desiredIdx - 1) {
                            found = e.getKey();
                            break;
                        }
                        count++;
                    }
                }
                if (found >= 0) break;
            }

            if (found >= 0 && found < 49) {
                int tgt = targetSlots.get(label);
                ItemStack altStack = kit.inventory.get(found);
                if (!altStack.isEmpty()) {
                    player.getInventory().setItem(tgt, altStack.copy());
                }
            }
        }
    }

    // Альтернативный слот кита (метка __ALT__ в slotSkins) — только для выбора в меню деплоя
    private static boolean isAltSlot(WarfareWorldData.KitInfo kit, int slot) {
        if (kit.slotSkins == null) return false;
        List<String> meta = kit.slotSkins.get(slot);
        if (meta == null) return false;
        for (String s : meta) {
            if (s.startsWith("__ALT__")) return true;
        }
        return false;
    }

    /**
     * Применяет отложенный кит (PendingKit) при спавне. Доступность — единый путь {@link
     * KitAccess#unavailableReason}; занятая/запрещённая роль — спавн с Unassigned.
     */
    public static void tryApplyPendingKit(ServerPlayer player, WarfareWorldData data) {
        String pending = WarfareData.of(player).getString(WarfareKeys.PENDING_KIT);
        if (pending.isEmpty()) return;
        Map<String, WarfareWorldData.KitInfo> kits = KitAccess.teamKits(player, data);
        if (kits == null) return;
        WarfareWorldData.KitInfo kit = kits.get(pending);
        if (kit == null) return;
        applyCheckedOrUnassigned(player, data, kits, pending, kit);
        WarfareData.of(player).remove(WarfareKeys.PENDING_KIT);
        PacketHandler.sendToAllClients(player.serverLevel(), data);
    }

    /**
     * Выдаёт текущий кит (CurrentKit) при спавне без ожидающего выбора — с той же проверкой
     * лимитов, что и {@link #tryApplyPendingKit}.
     */
    public static void applyCurrentKit(ServerPlayer player, WarfareWorldData data) {
        String current = WarfareData.of(player).getString(WarfareKeys.CURRENT_KIT);
        if (current.isEmpty() || current.equals(KitAccess.UNASSIGNED)) return;
        Map<String, WarfareWorldData.KitInfo> kits = KitAccess.teamKits(player, data);
        if (kits == null) return;
        WarfareWorldData.KitInfo kit = kits.get(current);
        if (kit == null) return;
        applyCheckedOrUnassigned(player, data, kits, current, kit);
    }

    /** Кит при спавне: PendingKit, если выбран, иначе CurrentKit. */
    public static void applyKitOnSpawn(ServerPlayer player, WarfareWorldData data) {
        if (WarfareData.of(player).contains(WarfareKeys.PENDING_KIT)) {
            tryApplyPendingKit(player, data);
        } else {
            applyCurrentKit(player, data);
        }
    }

    private static void applyCheckedOrUnassigned(
            ServerPlayer player,
            WarfareWorldData data,
            Map<String, WarfareWorldData.KitInfo> kits,
            String kitName,
            WarfareWorldData.KitInfo kit) {
        String reason = KitAccess.unavailableReason(player, data, kitName, kit);
        if (reason == null) {
            applyKitToPlayer(player, kit);
            return;
        }
        PlayerFeedback.deny(
                player,
                "pwpwarfare.message.kit_unavailable_spawn",
                KitAccess.displayName(kitName),
                KitReasonText.withHint(reason));
        WarfareWorldData.KitInfo unassigned = kits.get(KitAccess.UNASSIGNED);
        if (unassigned != null) {
            applyKitToPlayer(player, unassigned);
        }
    }
}
