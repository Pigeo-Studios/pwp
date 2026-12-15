package com.pwp.api.net;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

class PacketBudgetTest {
    private static final String A = "player-a", B = "player-b";

    @Test
    void honestClientOncePerTickIsNeverDropped() {
        PacketBudget b = new PacketBudget(Set.of());
        // стрельба из техники и лопата — по пакету в тик (50 мс) минуту подряд, плюс клики интерфейса
        for (long t = 0; t < 60_000; t += 50) {
            assertEquals(PacketBudget.Verdict.OK, b.check(A, "VehicleShoot", t), "t=" + t);
            assertEquals(PacketBudget.Verdict.OK, b.check(A, "ShovelDig", t), "t=" + t);
            if (t % 1000 == 0) assertEquals(PacketBudget.Verdict.OK, b.check(A, "DataRequest", t));
        }
    }

    @Test
    void burstAfterFreezeFits() {
        PacketBudget b = new PacketBudget(Set.of());
        // фриз клиента на 2 с — 40 пакетов разом
        for (int i = 0; i < 40; i++) assertEquals(PacketBudget.Verdict.OK, b.check(A, "VehicleShoot", 0));
    }

    @Test
    void floodIsDroppedThenKicked() {
        PacketBudget b = new PacketBudget(Set.of());
        int ok = 0;
        PacketBudget.Verdict last = null;
        for (int i = 0; i < 2000 && last != PacketBudget.Verdict.KICK; i++) {
            last = b.check(A, "Spam", 0);
            if (last == PacketBudget.Verdict.OK) ok++;
        }
        assertEquals((int) PacketBudget.TYPE_BURST, ok);
        assertEquals(PacketBudget.Verdict.KICK, last);
        // другой игрок не задет
        assertEquals(PacketBudget.Verdict.OK, b.check(B, "Spam", 0));
    }

    @Test
    void spamOfOneTypeDoesNotBlockOthers() {
        PacketBudget b = new PacketBudget(Set.of());
        for (int i = 0; i < 300; i++) b.check(A, "Spam", 0);
        assertEquals(PacketBudget.Verdict.OK, b.check(A, "DownedAction", 0));
    }

    @Test
    void totalBudgetAcrossTypes() {
        PacketBudget b = new PacketBudget(Set.of());
        int ok = 0;
        for (int i = 0; i < 1000; i++) if (b.check(A, "T" + (i % 50), 0) == PacketBudget.Verdict.OK) ok++;
        assertEquals((int) PacketBudget.TOTAL_BURST, ok);
    }

    @Test
    void costlyTypesAreSlow() {
        PacketBudget b = new PacketBudget(Set.of("SquadAction"));
        int ok = 0;
        for (int i = 0; i < 50; i++) if (b.check(A, "SquadAction", 0) == PacketBudget.Verdict.OK) ok++;
        assertEquals((int) PacketBudget.COSTLY_BURST, ok);
        // через секунду — ещё COSTLY_PER_SECOND
        ok = 0;
        for (int i = 0; i < 50; i++) if (b.check(A, "SquadAction", 1000) == PacketBudget.Verdict.OK) ok++;
        assertEquals((int) PacketBudget.COSTLY_PER_SECOND, ok);
    }

    @Test
    void dropsWindowResets() {
        PacketBudget b = new PacketBudget(Set.of());
        for (int i = 0; i < PacketBudget.TYPE_BURST + PacketBudget.KICK_DROPS - 2; i++) b.check(A, "Spam", 0);
        // окно прошло — счёт отказов заново
        assertEquals(PacketBudget.Verdict.OK, b.check(A, "Spam", PacketBudget.KICK_WINDOW_MS + 1));
        for (int i = 0; i < 100; i++)
            assertNotEquals(PacketBudget.Verdict.KICK, b.check(A, "Spam", PacketBudget.KICK_WINDOW_MS + 1));
    }

    @Test
    void forgetDropsState() {
        PacketBudget b = new PacketBudget(Set.of());
        b.check(A, "X", 0);
        b.forget(A);
        assertEquals(0, b.tracked());
    }
}
