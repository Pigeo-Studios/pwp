package com.pigeostudios.pwp.warfare.ammo;

import java.util.Arrays;

/**
 * Подсумок магазинов, как в Squad: каждый запасной магазин помнит свои патроны; перезарядка вставляет самый полный, а
 * вынутый (если в нём что-то осталось) возвращается в подсумок со своими патронами — россыпью не досыпается.
 *
 * <p>Патроны запаса физически — россыпь TaCZ в инвентаре (её считают мешок, ящик, киты). Список магазинов — лишь
 * разбиение этой россыпи, хранится на стволе. Всё, что меняет россыпь мимо перезарядки, сверяется {@link #reconcile}:
 * лишние патроны (пополнение, разрядка) сначала доливают неполные магазины, потом идут новыми полными; недостача
 * (выбросил, потратил иначе) снимается с самых пустых. Порядок в результате — от полного к пустому.
 */
public final class MagazinePouch {
    private MagazinePouch() {}

    /**
     * Итог перезарядки.
     *
     * @param insert сколько патронов в магазине, который вставили
     * @param pouch подсумок после перезарядки (вынутый магазин уже в нём)
     */
    public record Swap(int insert, int[] pouch) {}

    /**
     * Подсумок, сверенный с россыпью: сумма патронов = {@code reserve}, каждый магазин 1…{@code magSize}.
     *
     * @param stored список со ствола (может быть {@code null}, с мусором, на другую ёмкость)
     */
    public static int[] reconcile(int[] stored, int reserve, int magSize) {
        int size = Math.max(1, magSize);
        int target = Math.max(0, reserve);
        int[] mags = stored == null
                ? new int[0]
                : Arrays.stream(stored)
                        .map(n -> Math.min(n, size))
                        .filter(n -> n > 0)
                        .toArray();
        sortDesc(mags);
        int sum = Arrays.stream(mags).sum();
        if (sum > target) {
            // недостача — с самых пустых (они в конце)
            int cut = sum - target;
            for (int i = mags.length - 1; i >= 0 && cut > 0; i--) {
                int take = Math.min(cut, mags[i]);
                mags[i] -= take;
                cut -= take;
            }
            mags = Arrays.stream(mags).filter(n -> n > 0).toArray();
        } else if (sum < target) {
            // излишек — долить неполные (от полных к пустым: меньше неполных), потом новыми магазинами
            int add = target - sum;
            for (int i = 0; i < mags.length && add > 0; i++) {
                int put = Math.min(add, size - mags[i]);
                mags[i] += put;
                add -= put;
            }
            int extraFull = add / size;
            int rest = add % size;
            int[] grown = Arrays.copyOf(mags, mags.length + extraFull + (rest > 0 ? 1 : 0));
            for (int i = 0; i < extraFull; i++) grown[mags.length + i] = size;
            if (rest > 0) grown[grown.length - 1] = rest;
            mags = grown;
        }
        sortDesc(mags);
        return mags;
    }

    /**
     * Перезарядка: вставить самый полный магазин, вынутый с {@code loaded} патронами вернуть в подсумок (пустой —
     * выбросить). {@code null} — запасных магазинов нет.
     */
    public static Swap reload(int[] stored, int reserve, int magSize, int loaded) {
        int[] mags = reconcile(stored, reserve, magSize);
        if (mags.length == 0) return null;
        int insert = mags[0];
        int back = Math.max(0, Math.min(loaded, Math.max(1, magSize)));
        int[] pouch = Arrays.copyOf(Arrays.copyOfRange(mags, 1, mags.length), mags.length - 1 + (back > 0 ? 1 : 0));
        if (back > 0) pouch[pouch.length - 1] = back;
        sortDesc(pouch);
        return new Swap(insert, pouch);
    }

    private static void sortDesc(int[] a) {
        Arrays.sort(a);
        for (int i = 0, j = a.length - 1; i < j; i++, j--) {
            int t = a[i];
            a[i] = a[j];
            a[j] = t;
        }
    }
}
