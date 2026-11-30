package com.pigeostudios.pwp.warfare.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

/** Анти-фарм подвоза и стройки (этап 4): перекладывание и «построил-разобрал» очков не дают. */
class SupplyCreditTest {
    @Test
    void mainSuppliesCountFobShufflingDoesNot() {
        // грузовик с мейна: всё засчитано
        assertEquals(new SupplyCredit.Unload(500, 0), SupplyCredit.unload(500, 0));
        // взял 250 с ФОБа и выгрузил обратно — ноль
        int fob = SupplyCredit.loadFromFob(0, 250, 750);
        assertEquals(250, fob);
        assertEquals(new SupplyCredit.Unload(0, 0), SupplyCredit.unload(250, fob));
        // 250 с ФОБа + 500 с мейна, выгрузил 600 — засчитано 350 (помеченное уходит первым)
        assertEquals(new SupplyCredit.Unload(350, 0), SupplyCredit.unload(600, 250));
        // выгрузил меньше помеченного — засчитано 0, помеченное уменьшилось
        assertEquals(new SupplyCredit.Unload(0, 150), SupplyCredit.unload(100, 250));
        // помеченного не больше, чем в машине
        assertEquals(300, SupplyCredit.loadFromFob(200, 250, 300));
        assertEquals(400, SupplyCredit.afterMainSplit(400, 1000), "мейн не «отмывает» взятое с ФОБа");
        assertEquals(300, SupplyCredit.afterMainSplit(400, 300));
        assertEquals(new SupplyCredit.Unload(0, 0), SupplyCredit.unload(-5, -5));
    }

    @Test
    void buildCountsOnCompletionAndRevokesOnOwnDismantle() {
        BuildLedger<String> l = new BuildLedger<>();
        l.work("wall", "a", 60);
        l.work("wall", "b", 40);
        l.work("wall", "a", 20);
        l.work("wall", "a", 0);
        assertEquals(1, l.pendingCount());
        assertEquals(Map.of("a", 80, "b", 40), l.complete("wall"));
        assertTrue(l.complete("wall").isEmpty(), "второй раз не засчитывается");
        assertEquals(Map.of("a", 80, "b", 40), l.revoke("wall"));
        assertTrue(l.revoke("wall").isEmpty());
        // каркас подкопали недостроенным — работа пропала
        l.work("hub", "a", 100);
        l.drop("hub");
        assertTrue(l.complete("hub").isEmpty());
        // установка: блок → сущность
        l.work("block", "c", 30);
        l.complete("block");
        l.rekey("block", "entity");
        assertTrue(l.revoke("block").isEmpty());
        assertEquals(Map.of("c", 30), l.revoke("entity"));
    }
}
