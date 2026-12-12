package com.pwp.coreclient.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pwp.coreclient.cosmetics.CatalogQuery.Entry;
import com.pwp.coreclient.cosmetics.CatalogQuery.Have;
import com.pwp.coreclient.cosmetics.CatalogQuery.Query;
import com.pwp.coreclient.cosmetics.CatalogQuery.Sort;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Фильтр, поиск и сортировка витрины косметики. */
class CatalogQueryTest {
    private static final Entry MEDIC =
            new Entry("Живая вода Медик: поднимите союзников 1 000 раз", "medic", 3, false, 0.7, false);
    private static final Entry OWNED = new Entry("Боец Достигните уровня 5", "progress", 0, true, 1.0, true);
    private static final Entry FAR = new Entry("Ёж Постройте 100 ФОБов", "logistics", 2, false, 0.1, false);
    private static final Entry SHOP = new Entry("Тигр За 2 000 Coins", "", 1, false, -1, false);

    @Test
    void searchIgnoresCaseYoAndNeedsAllWords() {
        assertTrue(CatalogQuery.matches(MEDIC, q("ЖИВАЯ", Have.ALL, "", false)));
        assertTrue(CatalogQuery.matches(MEDIC, q("  медик   вода ", Have.ALL, "", false)), "слова в любом порядке");
        assertFalse(CatalogQuery.matches(MEDIC, q("медик танк", Have.ALL, "", false)));
        assertTrue(CatalogQuery.matches(FAR, q("еж", Have.ALL, "", false)), "ё = е");
        assertTrue(CatalogQuery.matches(new Entry("еж", "", 0, false, -1, false), q("Ёж", Have.ALL, "", false)));
        assertTrue(CatalogQuery.matches(MEDIC, null));
        assertTrue(CatalogQuery.matches(MEDIC, Query.NONE));
    }

    @Test
    void haveStates() {
        assertTrue(CatalogQuery.matches(OWNED, q("", Have.OWNED, "", false)));
        assertFalse(CatalogQuery.matches(MEDIC, q("", Have.OWNED, "", false)));
        assertTrue(CatalogQuery.matches(MEDIC, q("", Have.NEAR, "", false)), "70 % — почти");
        assertFalse(CatalogQuery.matches(FAR, q("", Have.NEAR, "", false)));
        assertFalse(CatalogQuery.matches(OWNED, q("", Have.NEAR, "", false)), "своё — не «почти»");
        assertFalse(CatalogQuery.matches(SHOP, q("", Have.NEAR, "", false)), "без дорожки — не «почти»");
        assertTrue(CatalogQuery.matches(SHOP, q("", Have.MISSING, "", false)));
        assertFalse(CatalogQuery.matches(OWNED, q("", Have.MISSING, "", false)));
        assertTrue(CatalogQuery.matches(
                new Entry("x", "", 0, false, CatalogQuery.NEAR_SHARE, false), q("", Have.NEAR, "", false)));
    }

    @Test
    void themeAndFavorites() {
        assertTrue(CatalogQuery.matches(MEDIC, q("", Have.ALL, "medic", false)));
        assertFalse(CatalogQuery.matches(FAR, q("", Have.ALL, "medic", false)));
        assertFalse(CatalogQuery.matches(SHOP, q("", Have.ALL, "medic", false)), "у каталожного темы нет");
        assertTrue(CatalogQuery.matches(OWNED, q("", Have.ALL, "", true)));
        assertFalse(CatalogQuery.matches(MEDIC, q("", Have.ALL, "", true)));
        List<Entry> all = List.of(MEDIC, OWNED, FAR, SHOP, MEDIC);
        assertEquals(List.of("medic", "progress", "logistics"), CatalogQuery.themes(all));
        assertEquals(2, CatalogQuery.count(all, q("", Have.NEAR, "", false)));
        assertFalse(Query.NONE.active());
        assertFalse(q("   ", null, null, false).active());
        assertTrue(q("а", Have.ALL, "", false).active());
        assertTrue(q("", Have.ALL, "", true).active());
    }

    @Test
    void sorting() {
        List<Entry> src = List.of(OWNED, SHOP, FAR, MEDIC);
        Comparator<Entry> keep = (a, b) -> 0;
        assertEquals(src, sorted(src, Sort.RECOMMENDED, keep));
        assertEquals(List.of(MEDIC, FAR, SHOP, OWNED), sorted(src, Sort.CLOSEST, keep), "ближе к получению — раньше");
        assertEquals(List.of(MEDIC, FAR, SHOP, OWNED), sorted(src, Sort.RARITY, keep));
        assertEquals(List.of(OWNED, FAR, MEDIC, SHOP), sorted(src, Sort.NAME, keep), "«Ёж» между «Боец» и «Живая»");
        assertEquals(src, sorted(src, null, keep));
    }

    @Test
    void left() {
        assertEquals(188, CatalogQuery.left(412, 600));
        assertEquals(0, CatalogQuery.left(700, 600));
        assertEquals(600, CatalogQuery.left(-5, 600));
    }

    private static List<Entry> sorted(List<Entry> src, Sort sort, Comparator<Entry> rec) {
        List<Entry> out = new ArrayList<>(src);
        out.sort(CatalogQuery.order(sort, e -> e, rec));
        return out;
    }

    private static Query q(String s, Have h, String theme, boolean fav) {
        return new Query(s, h, theme, fav);
    }
}
