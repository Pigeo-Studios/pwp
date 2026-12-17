package com.pwp.core.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Чистые правила страниц сайта (без БД и Javalin, тест {@code SitePagesTest}): топ за период, страница матча, гайды,
 * HTML-превью для шаринга. Наружу — только ники и счётчики: ни uuid, ни IP.
 */
public final class SitePages {
    private SitePages() {}

    // ───────────────────────── топ за период ─────────────────────────

    /** Показатели топа за период. {@code kd} — только у игроков с {@link #KD_MIN_MATCHES} боями и больше. */
    public static final Set<String> LEADER_BY = Set.of("score", "kills", "kd", "wins", "revives", "captures");

    public static final int KD_MIN_MATCHES = 3;

    /** Строка участия в матче: ник, команда, победитель матча, счётчики. */
    public record LeaderRow(
            String nickname, String team, String winner, int kills, int deaths, int revives, int captures, int score) {}

    /** Сводит участия по нику и раскладывает места по показателю {@code by} (ничья — по очкам, затем по нику). */
    public static List<Map<String, Object>> leaders(List<LeaderRow> rows, String by, int limit) {
        if (!LEADER_BY.contains(by)) by = "score";
        Map<String, long[]> sum = new HashMap<>(); // matches, wins, kills, deaths, revives, captures, score
        for (LeaderRow r : rows) {
            if (r.nickname() == null || r.nickname().isBlank()) continue;
            long[] s = sum.computeIfAbsent(r.nickname(), k -> new long[7]);
            s[0]++;
            if (r.winner() != null && r.team() != null && r.winner().equalsIgnoreCase(r.team())) s[1]++;
            s[2] += Math.max(0, r.kills());
            s[3] += Math.max(0, r.deaths());
            s[4] += Math.max(0, r.revives());
            s[5] += Math.max(0, r.captures());
            s[6] += Math.max(0, r.score());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<String, long[]> e : sum.entrySet()) {
            long[] s = e.getValue();
            if ("kd".equals(by) && s[0] < KD_MIN_MATCHES) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nickname", e.getKey());
            m.put("matches", s[0]);
            m.put("wins", s[1]);
            m.put("kills", s[2]);
            m.put("deaths", s[3]);
            m.put("kd", kd(s[2], s[3]));
            m.put("revives", s[4]);
            m.put("captures", s[5]);
            m.put("score", s[6]);
            out.add(m);
        }
        final String key = by;
        Comparator<Map<String, Object>> cmp = Comparator.comparingDouble(m -> -((Number) m.get(key)).doubleValue());
        cmp = cmp.thenComparingLong(m -> -((Number) m.get("score")).longValue())
                .thenComparing(m -> String.valueOf(m.get("nickname")).toLowerCase(Locale.ROOT));
        out.sort(cmp);
        if (out.size() > limit) out = new ArrayList<>(out.subList(0, limit));
        int place = 1;
        for (Map<String, Object> m : out) m.put("place", place++);
        return out;
    }

    static double kd(long kills, long deaths) {
        return Math.round(kills * 100.0 / Math.max(1, deaths)) / 100.0;
    }

    // ───────────────────────── страница матча ─────────────────────────

    /** Участник матча для страницы матча (ник, команда, роль, счётчики). */
    public record MatchPlayerRow(
            String nickname, String team, String role, int kills, int deaths, int revives, int captures, int score) {}

    /** Составы по командам (BLUE/RED, остальное — «other»), внутри — по очкам; лучший по очкам — {@code mvp}. */
    public static Map<String, Object> matchTeams(List<MatchPlayerRow> players) {
        Map<String, List<Map<String, Object>>> teams = new LinkedHashMap<>();
        teams.put("BLUE", new ArrayList<>());
        teams.put("RED", new ArrayList<>());
        String mvp = null;
        int best = Integer.MIN_VALUE;
        List<MatchPlayerRow> sorted = new ArrayList<>(players);
        sorted.sort(Comparator.comparingInt(MatchPlayerRow::score).reversed()
                .thenComparing(p -> String.valueOf(p.nickname()).toLowerCase(Locale.ROOT)));
        for (MatchPlayerRow p : sorted) {
            if (p.nickname() == null || p.nickname().isBlank()) continue;
            String team = p.team() == null ? "" : p.team().toUpperCase(Locale.ROOT);
            if (!teams.containsKey(team)) team = "other";
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("nickname", p.nickname());
            m.put("role", p.role() == null ? "" : p.role());
            m.put("kills", p.kills());
            m.put("deaths", p.deaths());
            m.put("revives", p.revives());
            m.put("captures", p.captures());
            m.put("score", p.score());
            teams.computeIfAbsent(team, k -> new ArrayList<>()).add(m);
            if (p.score() > best) {
                best = p.score();
                mvp = p.nickname();
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("teams", teams);
        if (mvp != null && best > 0) out.put("mvp", mvp);
        return out;
    }

    // ───────────────────────── гайды ─────────────────────────

    private static final Pattern HEADING = Pattern.compile("^\\W*\\*{2,3}_{2}(.+?)_{2}\\*{2,3}\\s*$");
    private static final Pattern ID = Pattern.compile("^[0-9]{3}_[a-z0-9_]{1,40}$");

    /** Имя файла гайда без {@code .md} — допустимый id ({@code 001_quick_start}). */
    public static boolean guideId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    /** Заголовки разделов гайда (строки вида «🚀 ***__ПЕРВЫЙ МАТЧ__***»), по порядку. */
    public static List<String> guideHeadings(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\\R")) {
            Matcher m = HEADING.matcher(line.trim());
            if (m.matches()) out.add(clean(m.group(1)));
        }
        return out;
    }

    /** Заголовок гайда — первый раздел, «Как в предложении» (в файлах — капсом для Discord). */
    public static String guideTitle(String id, String text) {
        List<String> h = guideHeadings(text);
        if (h.isEmpty() || h.get(0).isEmpty()) return id;
        return sentenceCase(h.get(0));
    }

    private static final Pattern WORD = Pattern.compile("[\\p{L}]+");

    /** «ДОБРО ПОЖАЛОВАТЬ В PWP» → «Добро пожаловать в PWP»: латиница и сокращения в 2–3 буквы (ДРГ, КМД) остаются. */
    static String sentenceCase(String caps) {
        Locale ru = new Locale("ru");
        Matcher m = WORD.matcher(caps);
        StringBuilder b = new StringBuilder();
        boolean first = true;
        while (m.find()) {
            String w = m.group();
            boolean latin = w.chars().allMatch(c -> c < 128);
            boolean abbr = w.length() >= 2 && w.length() <= 3 && w.equals(w.toUpperCase(ru));
            String out = latin || abbr ? w : w.toLowerCase(ru);
            if (first && !latin && !abbr) out = Character.toUpperCase(out.charAt(0)) + out.substring(1);
            first = false;
            m.appendReplacement(b, Matcher.quoteReplacement(out));
        }
        m.appendTail(b);
        return b.toString();
    }

    /** Группа в оглавлении: 0xx — «Начало», 1xx — «Гайды по ролям и режимам». */
    public static String guideGroup(String id) {
        return id.startsWith("0") ? "start" : "guides";
    }

    /** Текст без разметки Discord — для поиска и описания. */
    public static String plain(String text) {
        return text.replaceAll("━+", " ")
                .replaceAll("\\|\\|", "")
                .replaceAll("(\\*\\*\\*|\\*\\*|__|~~|`|>>> ?)", "")
                .replaceAll("[┣┗]", "")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String clean(String s) {
        return plain(s).replaceAll("\\s+", " ").trim();
    }

    /** Отрывок вокруг первого вхождения {@code q} (без учёта регистра) или null. */
    public static String snippet(String plainText, String q, int radius) {
        if (q == null || q.isBlank()) return null;
        String low = plainText.toLowerCase(Locale.ROOT);
        int i = low.indexOf(q.toLowerCase(Locale.ROOT).trim());
        if (i < 0) return null;
        int from = Math.max(0, i - radius);
        int to = Math.min(plainText.length(), i + q.trim().length() + radius);
        return (from > 0 ? "…" : "") + plainText.substring(from, to).trim() + (to < plainText.length() ? "…" : "");
    }

    // ───────────────────────── превью для шаринга ─────────────────────────

    /**
     * Страница-превью для мессенджеров: Open Graph-мета и мгновенный переход на страницу сайта ({@code target} —
     * якорь вида {@code /#player/Nick}). Все значения экранируются; {@code base} — адрес сайта ({@code https://…}).
     */
    public static String shareHtml(String base, String path, String target, String title, String description) {
        String url = base + path;
        String to = base + target;
        String t = esc(title), d = esc(description), u = esc(url), go = esc(to);
        return "<!DOCTYPE html><html lang=\"ru\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + t + "</title>"
                + "<meta name=\"description\" content=\"" + d + "\">"
                + "<meta property=\"og:type\" content=\"website\"><meta property=\"og:site_name\" content=\"PWP\">"
                + "<meta property=\"og:title\" content=\"" + t + "\">"
                + "<meta property=\"og:description\" content=\"" + d + "\">"
                + "<meta property=\"og:url\" content=\"" + u + "\">"
                + "<meta property=\"og:image\" content=\"" + esc(base + "/img/hero.webp") + "\">"
                + "<meta name=\"twitter:card\" content=\"summary_large_image\">"
                + "<meta name=\"theme-color\" content=\"#111310\">"
                + "<link rel=\"canonical\" href=\"" + u + "\">"
                + "<meta http-equiv=\"refresh\" content=\"0;url=" + go + "\">"
                + "</head><body style=\"background:#111310;color:#e8e6dc;font-family:sans-serif\">"
                + "<p><a style=\"color:#ebcb35\" href=\"" + go + "\">" + t + "</a></p></body></html>";
    }

    /** Экранирование для HTML-текста и атрибутов. */
    public static String esc(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            switch (c) {
                case '&' -> b.append("&amp;");
                case '<' -> b.append("&lt;");
                case '>' -> b.append("&gt;");
                case '"' -> b.append("&quot;");
                case '\'' -> b.append("&#39;");
                default -> b.append(c < ' ' ? ' ' : c);
            }
        }
        return b.toString();
    }

    /** Адрес сайта для превью: {@code http(s)://host} без хвостового «/», иначе — из заголовков запроса. */
    /**
     * robots.txt: поисковикам — сайт и превью, без модерации и API; карта сайта — главная (страницы сайта — якоря
     * одной страницы, отдельных адресов у них нет).
     */
    public static String robots(String base) {
        return "User-agent: *\nDisallow: /admin/\nDisallow: /api/\nAllow: /\n\nSitemap: " + base + "/sitemap.xml\n";
    }

    /** sitemap.xml: одна главная — разделы сайта живут на ней по якорям. */
    public static String sitemap(String base) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">"
                + "<url><loc>" + esc(base + "/") + "</loc><changefreq>daily</changefreq></url></urlset>\n";
    }

    public static String base(String configured, String scheme, String host) {
        String c = PublicController.safeUrl(configured);
        if (!c.isEmpty()) return c.endsWith("/") ? c.substring(0, c.length() - 1) : c;
        String h = host == null ? "" : host.trim();
        if (!h.matches("[A-Za-z0-9.\\-]{1,253}(:[0-9]{1,5})?")) h = "localhost";
        return ("https".equalsIgnoreCase(scheme) ? "https" : "http") + "://" + h;
    }
}
