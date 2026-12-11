package com.pigeostudios.pwp.warfare.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Пополнение из мешка патронов стрелка по цене предмета (как в Squad: запас мешка — {@link FobSupply#BAG_POINTS}
 * очков, каждое пополнение стоит своё: магазин дешевле гранаты, труба — дороже всего). ФОБ и ящик по-прежнему берут
 * цену роли ({@link FobSupply#roleCost}); мешок — по предметам, чтобы гранатомётчик не выпивал его за один подход.
 *
 * <p>Цены выбраны сами, в Squad точных чисел мешка не опубликовано (порядок как в Squad): патроны — 2/15 очка за
 * патрон (магазин на 30 — 4 очка), коробка SBW — 6, бинт и медицина — 2, дымовая — 6, граната — 10, мина/C4 — 30,
 * труба/выстрел гранатомёта — 40, прочее — 3.
 */
public final class AmmoBagCost {
    private AmmoBagCost() {}

    /** Вид предмета кита для цены мешка; порядок — очередь выдачи (сначала патроны, труба последней). */
    public enum Kind {
        AMMO(133), // тысячных очка за единицу: TaCZ — за патрон
        AMMO_BOX(6000),
        MEDICAL(2000),
        SMOKE(6000),
        GRENADE(10000),
        OTHER(3000),
        EXPLOSIVE(30000),
        TUBE(40000);

        /** Цена одной единицы, тысячных очка. */
        public final int milli;

        Kind(int milli) {
            this.milli = milli;
        }
    }

    /** Вид по id предмета ({@code namespace:path}). */
    public static Kind kindOf(String itemId) {
        String id = itemId == null ? "" : itemId.toLowerCase(Locale.ROOT);
        if (id.equals("tacz:ammo")) return Kind.AMMO;
        if (id.endsWith(":ammo_box") || id.contains("ammo_box")) return Kind.AMMO_BOX;
        if (id.startsWith("pwp_medicine:") || id.contains("bandage") || id.contains("medkit")) return Kind.MEDICAL;
        if (id.contains("smoke")) return Kind.SMOKE;
        if (id.contains("rocket")
                || id.contains("missile")
                || id.contains("rpg")
                || id.contains("javelin")
                || id.equals("vvp:at4")
                || id.contains("m72")
                || id.contains("law")) return Kind.TUBE;
        String path = id.substring(id.indexOf(':') + 1); // «minecraft:» — не мина
        if (path.contains("mine") || path.contains("c4") || path.contains("claymore") || path.contains("tm_62")) {
            return Kind.EXPLOSIVE;
        }
        if (id.contains("grenade") || id.equals("lrtactical:throwable") || id.contains("molotov")) {
            return Kind.GRENADE;
        }
        if (id.contains("ammo")) return Kind.AMMO;
        return Kind.OTHER;
    }

    /** Нехватка одного предмета кита: вид и сколько единиц не хватает. */
    public record Need(Kind kind, int missing) {}

    /**
     * Итог: сколько единиц выдать по каждой нехватке (в том же порядке), сколько очков списать и ключ отказа (null —
     * выдано хоть что-то).
     */
    public record Plan(int[] give, int spend, String denyKey) {
        public int given() {
            int n = 0;
            for (int g : give) n += g;
            return n;
        }
    }

    /**
     * Что выдать из мешка с {@code available} очками: предметы по очереди видов ({@link Kind}, дешёвые первыми), по
     * единице, пока хватает очков. Списывается округлённая вверх сумма (минимум 1, если выдано). Творческий — всё
     * даром. Ничего не нужно — «полный»; не хватает и на одну единицу — «мало в мешке».
     */
    public static Plan plan(List<Need> needs, int available, boolean creative) {
        int[] give = new int[needs.size()];
        int total = 0;
        for (Need n : needs) total += Math.max(0, n.missing());
        if (total == 0) return new Plan(give, 0, "pwpwarfare.msg.ammo.full");
        if (creative) {
            for (int i = 0; i < give.length; i++)
                give[i] = Math.max(0, needs.get(i).missing());
            return new Plan(give, 0, null);
        }
        long budget = Math.max(0, available) * 1000L;
        long spent = 0;
        List<Integer> order = new ArrayList<>();
        for (Kind k : Kind.values()) {
            for (int i = 0; i < needs.size(); i++) if (needs.get(i).kind() == k) order.add(i);
        }
        for (int i : order) {
            Need n = needs.get(i);
            int unit = n.kind().milli;
            int can = (int) Math.min(Math.max(0, n.missing()), (budget - spent) / unit);
            give[i] = can;
            spent += (long) can * unit;
        }
        if (spent == 0) return new Plan(give, 0, "pwpwarfare.msg.ammo_bag.too_little");
        int spend = (int) Math.min(Math.max(1, (spent + 999) / 1000), Math.max(0, available));
        return new Plan(give, spend, null);
    }
}
