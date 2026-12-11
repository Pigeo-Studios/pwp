package com.pwp.lobby;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Разбор «кто слушает порт матча»: убивать надо ровно слушающих этот порт, не соседние и не исходящие. */
class ServerManagerPortsTest {
    @Test
    void netstatTakesOnlyListeningOnExactPort() {
        String out = String.join(
                "\r\n",
                "Active Connections",
                "",
                "  Proto  Local Address          Foreign Address        State           PID",
                "  TCP    0.0.0.0:25566          0.0.0.0:0              LISTENING       4242",
                "  TCP    [::]:25566             [::]:0                 LISTENING       4242",
                "  TCP    0.0.0.0:255660         0.0.0.0:0              LISTENING       1111",
                "  TCP    0.0.0.0:25575          0.0.0.0:0              LISTENING       7777",
                "  TCP    127.0.0.1:50000        127.0.0.1:25566        ESTABLISHED     9999");
        assertEquals(List.of(4242L), ServerManager.netstatPids(out, 25566));
        assertEquals(List.of(7777L), ServerManager.netstatPids(out, 25575));
        assertEquals(List.of(), ServerManager.netstatPids(out, 25567));
    }

    @Test
    void fuserListsPids() {
        assertEquals(List.of(123L, 456L), ServerManager.fuserPids(" 123 456\n"));
        assertEquals(List.of(), ServerManager.fuserPids(""));
    }
}
