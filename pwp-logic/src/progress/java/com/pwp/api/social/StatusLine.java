package com.pwp.api.social;

import com.pwp.api.social.WhereNow.Status;
import com.pwp.api.social.WhereNow.Viewer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Строка статуса «где человек» с тегами — одна на игру, сайт, лаунчер и Discord (волна 3Б, шаг M). Место — по
 * {@link WhereNow} (кто что видит — там же), к нему теги: в бою своим — «карта · режим», «В пати N/M» своим, «Ищу пати»
 * всем, кто видит человека в сети (его собственный выбор). Перед ником — {@code [КЛАН]} и «✓» проверенного.
 *
 * <p>Слова — одна таблица {@link #WORDS} (ru/uk/en). Её копии обязаны совпадать слово в слово: lang игры
 * ({@code pwp_core.status.<слово>}), сайт ({@code STATUS_WORDS} в {@code site/index.html}) и лаунчер
 * ({@code status.<слово>} в {@code src/lib/strings.ts}) — тест {@code StatusWordsTest} в core-service. Число в
 * «В пати» — {@code %s} (в лаунчере — {@code {0}}/{@code {1}}).
 *
 * <p>Discord видят все: туда уходит свой статус ({@link Viewer#CLOSE}) с картой и режимом, без стороны и фракции;
 * размер пати — штатным полем Rich Presence, поэтому в {@link #discordState} «В пати» не пишется.
 */
public final class StatusLine {
    /** Разделитель тегов. */
    public static final String SEP = " · ";

    /** Значок проверенного аккаунта у ника. */
    public static final String VERIFIED = "✓";

    /** Слова статуса. */
    public enum Word {
        OFFLINE,
        ONLINE,
        LAUNCHER,
        SITE,
        LOBBY,
        MATCH,
        PARTY,
        LFG
    }

    /** Языки таблицы — в этом порядке в {@link #WORDS}. */
    public static final List<String> LANGS = List.of("ru", "uk", "en");

    /** Слова: ru, uk, en. Меняешь здесь — поменяй lang игры, сайт и лаунчер (тест поймает расхождение). */
    public static final Map<Word, List<String>> WORDS = new EnumMap<>(Word.class);

    static {
        WORDS.put(Word.OFFLINE, List.of("Не в сети", "Не в мережі", "Offline"));
        WORDS.put(Word.ONLINE, List.of("В сети", "У мережі", "Online"));
        WORDS.put(Word.LAUNCHER, List.of("В лаунчере", "У лаунчері", "In the launcher"));
        WORDS.put(Word.SITE, List.of("На сайте", "На сайті", "On the website"));
        WORDS.put(Word.LOBBY, List.of("В лобби", "У лобі", "In the lobby"));
        WORDS.put(Word.MATCH, List.of("В бою", "У бою", "In a match"));
        WORDS.put(Word.PARTY, List.of("В пати %s/%s", "У паті %s/%s", "In a party %s/%s"));
        WORDS.put(Word.LFG, List.of("Ищу пати", "Шукаю паті", "Looking for a party"));
    }

    /** Откуда брать слова: таблица (core, тесты) или lang игры. */
    public interface Words {
        String get(Word w, Object... args);
    }

    /** Слова таблицы на языке ({@code ru}/{@code uk}/{@code en}, иначе ru). */
    public static Words table(String lang) {
        int i = Math.max(0, LANGS.indexOf(lang == null ? "" : lang.toLowerCase(Locale.ROOT)));
        return (w, args) -> String.format(Locale.ROOT, WORDS.get(w).get(i), args);
    }

    /** Ключ lang игры для слова. */
    public static String langKey(Word w) {
        return "pwp_core.status." + w.name().toLowerCase(Locale.ROOT);
    }

    /** Слово места. */
    public static Word word(Status s) {
        return s == null ? Word.OFFLINE : Word.valueOf(s.name());
    }

    /**
     * Что известно о человеке. {@code map}/{@code mode} — уже человеческие имена (переводит вызывающий), пусто — нет;
     * {@code partySize} 0 — не в пати.
     */
    public record Info(Status status, String map, String mode, int partySize, int partyMax, boolean lfg) {
        public Info {
            if (status == null) status = Status.OFFLINE;
            map = map == null ? "" : map;
            mode = mode == null ? "" : mode;
        }
    }

    /**
     * Что видит смотрящий: чужим — только «в сети / не в сети» и «Ищу пати»; карта, режим и пати — своим и только по
     * {@link WhereNow}. «Ищу пати» не в сети — не показывается.
     */
    public static Info seen(Info actual, Viewer viewer) {
        Status shown = WhereNow.shown(actual.status(), viewer);
        boolean details = WhereNow.showsMatchDetails(actual.status(), viewer);
        boolean close = viewer == Viewer.CLOSE;
        boolean online = WhereNow.online(shown);
        return new Info(
                shown,
                details ? actual.map() : "",
                details ? actual.mode() : "",
                close && online ? actual.partySize() : 0,
                close && online ? actual.partyMax() : 0,
                online && actual.lfg());
    }

    /** Место: «В лобби», «В бою · Фаллуджа · Наступление». */
    public static String place(Info i, Words w) {
        List<String> parts = new ArrayList<>();
        parts.add(w.get(word(i.status())));
        if (i.status() == Status.MATCH) {
            if (!i.map().isEmpty()) parts.add(i.map());
            if (!i.mode().isEmpty()) parts.add(i.mode());
        }
        return String.join(SEP, parts);
    }

    /** Строка целиком: место, «В пати 2/5», «Ищу пати». Звать с уже {@link #seen} увиденным. */
    public static String line(Info i, Words w) {
        StringBuilder b = new StringBuilder(place(i, w));
        if (i.partySize() > 0) b.append(SEP).append(w.get(Word.PARTY, i.partySize(), i.partyMax()));
        if (i.lfg() && WhereNow.online(i.status())) b.append(SEP).append(w.get(Word.LFG));
        return b.toString();
    }

    /** Строка состояния Discord: место и «Ищу пати» (пати — штатным полем Rich Presence). */
    public static String discordState(Info i, Words w) {
        String p = place(i, w);
        return i.lfg() && WhereNow.online(i.status()) ? p + SEP + w.get(Word.LFG) : p;
    }

    /** Ник с тегами: «[ТЕГ] Ник ✓». */
    public static String name(String clanTag, String nick, boolean verified) {
        StringBuilder b = new StringBuilder();
        if (clanTag != null && !clanTag.isBlank())
            b.append('[').append(clanTag.trim()).append("] ");
        b.append(nick == null ? "" : nick);
        if (verified) b.append(' ').append(VERIFIED);
        return b.toString();
    }

    /**
     * Держится ли «Ищу пати»: включён, человек в сети и ещё не в пати. Иначе флаг снимается сам — вошёл в пати или
     * вышел из сети.
     */
    public static boolean keepLfg(boolean on, Status actual, boolean inParty) {
        return on && WhereNow.online(actual) && !inParty;
    }

    private StatusLine() {}
}
