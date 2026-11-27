package com.pigeostudios.pwp.warfare.menu;

import com.mojang.datafixers.util.Pair;
import com.pigeostudios.pwp.warfare.kit.KitAltSlots;
import java.util.*;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

public class KitEditorMenu extends AbstractContainerMenu {
    public static final int MAX_KIT_SLOTS = 49;
    public final Container kitInventory;
    public final String faction;
    public final String team;
    public final String kitName;
    public String category = "INFANTRY";
    public String description = "";
    public boolean isLeaderOnly;
    public int maxPerTeam;
    public int maxPerSquad;
    public int minSquadPlayers;
    public final boolean[] resupplyFlags;
    public final boolean[] saveNbtFlags;
    public final Map<Integer, List<String>> slotSkins;
    private static final ResourceLocation[] ARMOR_SLOT_TEXTURES = new ResourceLocation[] {
        InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS,
        InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS,
        InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE,
        InventoryMenu.EMPTY_ARMOR_SLOT_HELMET
    };

    public KitEditorMenu(int id, Inventory playerInv, FriendlyByteBuf data) {
        this(
                id,
                playerInv,
                new SimpleContainer(49),
                data.readUtf(), // faction
                data.readUtf(), // team
                data.readUtf(),
                data.readUtf(),
                data.readUtf(),
                data.readBoolean(),
                data.readInt(),
                data.readInt(),
                data.readInt(),
                new boolean[49],
                new boolean[49],
                new HashMap<>());

        for (int i = 0; i < 49; i++) {
            this.resupplyFlags[i] = data.readBoolean();
        }

        for (int i = 0; i < 49; i++) {
            this.saveNbtFlags[i] = data.readBoolean();
        }

        int skinCount = data.readInt();
        for (int i = 0; i < skinCount; i++) {
            int slot = data.readInt();
            int listSize = data.readInt();
            List<String> ids = new ArrayList<>();
            for (int j = 0; j < listSize; j++) ids.add(data.readUtf());
            this.slotSkins.put(slot, ids);
        }
    }

    public KitEditorMenu(
            int id,
            Inventory playerInv,
            Container kitInv,
            String f,
            String t,
            String k,
            String cat,
            String desc,
            boolean l,
            int mt,
            int ms,
            int minPlayers,
            boolean[] flags,
            boolean[] nbtFlags,
            Map<Integer, List<String>> slotSkins) {
        super((MenuType) ModMenuTypes.KIT_EDITOR_MENU.get(), id);
        this.kitInventory = kitInv;
        this.faction = f;
        this.team = t;
        this.kitName = k;
        this.category = cat;
        this.description = desc;
        this.isLeaderOnly = l;
        this.maxPerTeam = mt;
        this.maxPerSquad = ms;
        this.minSquadPlayers = minPlayers;
        this.resupplyFlags = flags;
        this.saveNbtFlags = nbtFlags;
        this.slotSkins = slotSkins;

        // Hotbar 0-8 (PR, SE, TH, SP, B1-B5)
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(kitInv, col, 8 + col * 18, 144));
        }

        // Inventory 9-35 (3 rows of 9)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(kitInv, 9 + col + row * 9, 8 + col * 18, 86 + row * 18));
            }
        }

        for (int i = 0; i < 4; i++) {
            final int armorIndex = i;
            int slotIndex = 36 + i;
            this.addSlot(new Slot(kitInv, slotIndex, 8 + i * 18, 164) {
                public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
                    return Pair.of(InventoryMenu.BLOCK_ATLAS, KitEditorMenu.ARMOR_SLOT_TEXTURES[armorIndex]);
                }
            });
        }

        this.addSlot(new Slot(kitInv, 40, 84, 164) {
            public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
                return Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD);
            }
        });

        // Варианты для деплоя (KitAltSlots) — справа, по рядам: ствол 41–44 | вторичка 45–46 + спец 47 | гранаты 48
        for (int idx = KitAltSlots.FIRST; idx <= KitAltSlots.LAST; idx++) {
            this.addSlot(new Slot(kitInv, idx, altX(idx), altY(idx)));
        }

        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 9; j++) {
                this.addSlot(new Slot(playerInv, j + i * 9 + 9, 8 + j * 18, 180 + i * 18));
            }
        }

        for (int i = 0; i < 9; i++) {
            this.addSlot(new Slot(playerInv, i, 8 + i * 18, 238));
        }
    }

    /** Левый край колонки вариантов и шаг слотов в ней (общие с экраном — подписи рядов). */
    public static final int ALT_COL_X = 176;

    public static final int ALT_PITCH = 20;
    /** Верх рядов вариантов: подпись ряда, под ней слоты. */
    public static final int[] ALT_ROW_Y = {95, 124, 153};

    public static int altX(int idx) {
        if (idx <= 44) return ALT_COL_X + (idx - 41) * ALT_PITCH;
        if (idx <= 46) return ALT_COL_X + (idx - 45) * ALT_PITCH;
        if (idx == 47) return ALT_COL_X + 2 * ALT_PITCH + 4;
        return ALT_COL_X;
    }

    public static int altY(int idx) {
        if (idx <= 44) return ALT_ROW_Y[0];
        if (idx <= 47) return ALT_ROW_Y[1];
        return ALT_ROW_Y[2];
    }

    public boolean stillValid(Player p) {
        return true;
    }

    public ItemStack quickMoveStack(Player p, int index) {
        return ItemStack.EMPTY;
    }
}
