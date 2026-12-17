package com.pwp.api.lobby;

import com.pwp.api.cosmetics.SupportPerks;
import java.util.Locale;

/**
 * Предметы-игрушки лобби вместо клавиш ({@code docs/SUPPORT.md}, {@code docs/rules/lobby.md}): лежат в правой части
 * хотбара, ПКМ с предметом в руке — действие. «Сесть» — всем; маркер пейнтбола — «Ветеран» и выше; хлопушка — любая
 * ступень поддержки. Сервер раз в секунду выдаёт недостающие, снимает лишние и чужие ступени; выбросить нельзя, в матч
 * не переносятся.
 */
public enum LobbyGadget {
    SIT(6),
    PAINT(7),
    POPPER(8);

    /** Метка предмета (строка NBT) — по ней сервер и клиент узнают игрушку. */
    public static final String NBT = "pwp_gadget";
    /** Слотов основного инвентаря: хотбар 0–8 и рюкзак 9–35. */
    public static final int MAIN_SLOTS = 36;

    /** Куда кладём, если слот свободен (хотбар, справа — пустая рука остаётся в первом слоте). */
    public final int slot;

    LobbyGadget(int slot) {
        this.slot = slot;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Игрушка по метке; чужая или пустая метка — {@code null}. */
    public static LobbyGadget byId(String id) {
        if (id == null) return null;
        for (LobbyGadget g : values()) if (g.id().equals(id)) return g;
        return null;
    }

    /** Положена ли игрушка игроку этой ступени поддержки (0 — без поддержки). */
    public boolean allowed(int tier) {
        return switch (this) {
            case SIT -> true;
            case PAINT -> SupportPerks.paintball(tier);
            case POPPER -> SupportPerks.confetti(tier);
        };
    }

    /**
     * Слот для недостающей игрушки: свой слот хотбара, если пуст; иначе первый пустой в рюкзаке, потом в хотбаре
     * (кит «Стрельбища» занимает хотбар); места нет — −1.
     */
    public int place(boolean[] empty) {
        if (slot < empty.length && empty[slot]) return slot;
        for (int i = 9; i < Math.min(MAIN_SLOTS, empty.length); i++) if (empty[i]) return i;
        for (int i = 0; i < Math.min(9, empty.length); i++) if (empty[i]) return i;
        return -1;
    }
}
