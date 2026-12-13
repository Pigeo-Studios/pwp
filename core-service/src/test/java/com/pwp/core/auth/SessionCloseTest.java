package com.pwp.core.auth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Проверка безопасности 13.12, п. 3: входы аккаунта закрываются только через {@link Accounts#closeSessions} —
 * лаунчер, сайт и игровые токены вместе. Прямые удаления в обработчиках (так веб-сессии переживали «выйти везде»,
 * сброс пароля и восстановление) тест не пускает.
 */
class SessionCloseTest {
    private static final String[] DIRECT = {
        "deleteSessionsByUuid(", "deleteOtherSessions(", "deleteWebSessions(", "revokeAllForAccount("
    };
    /** Где прямые вызовы законны: сама функция и хранилища. */
    private static final Set<String> ALLOWED = Set.of("Accounts.java", "PlayerRepository.java", "AccountRepository.java");

    @Test
    void onlyAccountsClosesSessions() throws IOException {
        Path root = Path.of("src", "main", "java");
        List<String> bad = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                if (ALLOWED.contains(f.getFileName().toString())) continue;
                List<String> lines = Files.readAllLines(f, StandardCharsets.UTF_8);
                for (int i = 0; i < lines.size(); i++) {
                    for (String d : DIRECT) {
                        if (lines.get(i).contains(d)) bad.add(f + ":" + (i + 1) + " " + lines.get(i).trim());
                    }
                }
            }
        }
        assertTrue(bad.isEmpty(), "закрывать входы — через Accounts.closeSessions:\n" + String.join("\n", bad));
    }
}
