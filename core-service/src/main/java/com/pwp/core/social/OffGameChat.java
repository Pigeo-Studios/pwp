package com.pwp.core.social;

import com.pwp.api.chat.ChatFilter;
import com.pwp.api.chat.ChatRate;
import com.pwp.api.chat.ChatText;
import com.pwp.core.db.ChatMuteRepository;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Строка, пришедшая не из игры (сайт, лаунчер, мост Discord), — те же правила, что у игры (волна 3Б, шаг I):
 * {@link ChatText#clean} (без § и управляющих, ≤ 256), мут чата из базы ({@code chat_mutes}), лимит частоты
 * {@link ChatRate}, фильтр слов {@link ChatFilter}.
 *
 * <p><b>Фильтр один:</b> строку маскирует то место, где она входит в PWP. Ввод в игре — игровой сервер
 * ({@code ChatGuard}, его {@code config/pwp_chat_filter.txt}); всё, что входит через core (сайт, лаунчер, Discord), —
 * core здесь (тот же класс и тот же формат файла {@code config/pwp_chat_filter.txt} рядом с core; нет файла —
 * список по умолчанию). Показ больше ничего не маскирует.
 */
public final class OffGameChat {
    private static final Logger LOG = LoggerFactory.getLogger(OffGameChat.class);
    static final Path FILE = Path.of("config", "pwp_chat_filter.txt");
    /** Как в игре по умолчанию: сообщений за 5 с. */
    static final int PER_WINDOW = 4;

    /** Мут из базы (шов для тестов). */
    public interface Mutes {
        boolean muted(String uuid, long now) throws Exception;
    }

    public static volatile Mutes mutes = (uuid, now) -> !ChatMuteRepository.active(List.of(uuid), now).isEmpty();

    private static final ChatRate RATE = new ChatRate();
    private static volatile ChatFilter filter;
    private static volatile long filterStamp = Long.MIN_VALUE;

    private OffGameChat() {}

    /** Итог: {@code deny} — код отказа (empty, muted, spam, repeat), иначе текст после правил. */
    public record Check(String deny, String text) {
        public boolean ok() {
            return deny == null;
        }
    }

    public static Check check(String uuid, String raw, long now) throws Exception {
        String text = ChatText.clean(raw);
        if (text == null || text.isBlank()) return new Check("empty", null);
        if (mutes.muted(uuid, now)) return new Check("muted", null);
        String rate = RATE.check(uuid, text, now, PER_WINDOW);
        if (rate != null) return new Check(rate.equals(ChatRate.REPEAT) ? "repeat" : "spam", null);
        return new Check(null, mask(text));
    }

    /** Только фильтр слов (то, что уже прошло свои проверки, например строка бота). */
    public static String mask(String text) {
        if (text == null) return "";
        return filter().apply(text).text();
    }

    /** Файл фильтра правят руками — перечитать, если поменялся. */
    static ChatFilter filter() {
        long stamp;
        try {
            stamp = Files.isRegularFile(FILE) ? Files.getLastModifiedTime(FILE).toMillis() : -1;
        } catch (java.io.IOException e) {
            stamp = -1;
        }
        ChatFilter f = filter;
        if (f != null && stamp == filterStamp) return f;
        synchronized (OffGameChat.class) {
            if (filter != null && stamp == filterStamp) return filter;
            ChatFilter next = ChatFilter.defaults();
            if (stamp >= 0) {
                try {
                    next = new ChatFilter(Files.readAllLines(FILE, StandardCharsets.UTF_8));
                    LOG.info("Фильтр чата core: {} правил из {}", next.size(), FILE);
                } catch (java.io.IOException e) {
                    LOG.warn("Фильтр чата core: {} не прочитан — список по умолчанию", FILE, e);
                }
            }
            filter = next;
            filterStamp = stamp;
            return next;
        }
    }

    /** Только для тестов. */
    static void forget(String uuid) {
        RATE.forget(uuid);
    }
}
