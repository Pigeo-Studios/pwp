package com.pwp.coreclient.cosmetics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pwp.coreclient.cosmetics.Showcase.State;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShowcaseTest {

    @Test
    void stateByOwnershipPriceAndCoins() {
        assertEquals(State.EQUIPPED, Showcase.state(true, true, 0, 0));
        assertEquals(State.OWNED, Showcase.state(true, false, 500, 0), "купленное — своё, цена не важна");
        assertEquals(State.LOCKED, Showcase.state(false, false, 0, 99_999), "не продаётся — только «как получить»");
        assertEquals(State.AFFORDABLE, Showcase.state(false, false, 500, 500));
        assertEquals(State.EXPENSIVE, Showcase.state(false, false, 501, 500));
        assertEquals(State.AFFORDABLE, Showcase.state(false, false, 5000, -1), "баланс неизвестен — проверит core");
    }

    @Test
    void needCoins() {
        assertEquals(3500, Showcase.need(5000, 1500));
        assertEquals(0, Showcase.need(500, 1500));
        assertEquals(0, Showcase.need(500, -1));
        assertEquals(0, Showcase.need(0, 10));
    }

    @Test
    void percentNeverShowsHundredBeforeDone() {
        assertEquals(42, Showcase.percent(4200, 10_000));
        assertEquals(99, Showcase.percent(9_999, 10_000));
        assertEquals(100, Showcase.percent(10_000, 10_000));
        assertEquals(100, Showcase.percent(20, 10));
        assertEquals(0, Showcase.percent(5, 0));
        assertEquals(0, Showcase.percent(-3, 10));
    }

    record It(String id, State state, double progress) {}

    @Test
    void orderEquippedOwnedBuyableLockedStable() {
        List<It> items = new ArrayList<>(List.of(
                new It("locked_far", State.LOCKED, 0.1),
                new It("expensive", State.EXPENSIVE, 0),
                new It("owned_a", State.OWNED, 0),
                new It("locked_near", State.LOCKED, 0.9),
                new It("buy", State.AFFORDABLE, 0),
                new It("equipped", State.EQUIPPED, 0),
                new It("owned_b", State.OWNED, 0)));
        items.sort(Showcase.order(It::state, It::progress));
        assertEquals(
                List.of("equipped", "owned_a", "owned_b", "buy", "expensive", "locked_near", "locked_far"),
                items.stream().map(It::id).toList());
    }
}
