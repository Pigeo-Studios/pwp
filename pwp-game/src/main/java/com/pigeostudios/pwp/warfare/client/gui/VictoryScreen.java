package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.MatchEndClient;
import com.pigeostudios.pwp.warfare.match.VictoryDegree;
import com.pigeostudios.pwp.warfare.network.PacketOpenVictoryScreen;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pwp.api.progress.LevelCurve;
import com.pwp.coreclient.gui.animations.Easing;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.progress.ProgressClient;
import com.pwp.coreclient.ui.UIBackdrop;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.lwjgl.glfw.GLFW;

/**
 * Итоги матча (этап 5 беты): личный вердикт «ПОБЕДА» / «ПОРАЖЕНИЕ» с ударной анимацией и звуком, степень победы
 * ({@code VictoryDegree} — считает сервер), флаг победителя против приглушённого флага проигравших и
 * «<команда> — победа!», под ними прокрутка блоков — мой вклад (очки по категориям
 * {@code ScoreRules}, XP, Coins), лучшие по ролям (стрелок, медик, логист, лидер — с сервера), уровень «было → стало»
 * и задания недели; внизу — отсчёт до возврата в лобби и что будет дальше. Текст не режется троеточием: строки
 * переносятся, блоки — в {@link UIScrollArea}, при GUI 2–4 читается всё.
 *
 * <p>Перед блоками — сцена «Твой вклад» ({@link ContributionReelView}, расписание — ContributionReel в pwp-logic):
 * категории очков вылетают от слабой к главной со звуком, итог докручивается, карточки улетают в «Мой вклад».
 * Клик/пробел/Enter — пропустить. Галерея: {@code warfare.victory.reel_top|total|out} — застывшие моменты.
 *
 * <p>«Продолжить» не выкидывает в пустой мир без снаряжения (сервер переносит всех в лобби через
 * {@link MatchStatsTracker#END_SCREEN_SECONDS} с): экран остаётся плашкой «Возвращаемся в лобби…» с отсчётом.
 * Если переноса нет дольше {@link #STUCK_GRACE_MS} после срока — экран можно закрыть.
 */
public class VictoryScreen extends Screen {
    private static final long BG_MS = 400;
    private static final long CONTENT_DELAY_MS = 400;
    private static final long CONTENT_MS = 800;
    /** Перенос в лобби не случился через столько после срока — дать закрыть экран. */
    static final long STUCK_GRACE_MS = 15_000;
    /** Колонка блока не уже (две колонки — если влезают две такие). */
    static final int BLOCK_MIN_W = 200;

    private final String winnerName;
    private final String winnerFaction;
    private final String subText;
    private final boolean isBlueWinner;
    private final long openTime;
    private final int matchKills, matchDeaths;
    private final int matchVehicleKills, matchVehiclesDestroyed, matchAirVehiclesDestroyed;
    private final int matchCaptures, matchRevives, matchScore;
    private final int matchDurationSec;
    /** Код степени победы (сервер), исход для меня (PacketOpenVictoryScreen.OUTCOME_*), флаг проигравших. */
    private String degree = "";

    private byte outcome = 0;
    private String loserFaction = "";
    private static final long VERDICT_MS = 650;
    private final UILayer layer = new UILayer();
    private final List<InfoBlock> blocks = new ArrayList<>();
    private UIScrollArea area;
    private UIButton continueButton;
    private Rect flagR = Rect.of(0, 0, 0, 0), titleR = flagR, degreeR = flagR, subR = flagR, bodyR = flagR;
    private Rect footR = flagR;
    private int titleScale = 2;
    private boolean leaving;
    private int dataKey = Integer.MIN_VALUE;
    /** Сцена «Твой вклад» (после вердикта; карточки улетают в блок «Мой вклад»). */
    private final ContributionReelView reel = new ContributionReelView(Minecraft.getInstance().font);
    /** Превью галереи: застыть на моменте сцены («top», «total», «out»); null — живая сцена. */
    private String reelMoment;
    /** Пауза после вердикта перед сценой. */
    private static final long REEL_DELAY_MS = 250;

    public VictoryScreen(
            String winnerName,
            String winnerFaction,
            String subText,
            boolean isBlueWinner,
            int matchKills,
            int matchDeaths,
            int matchVehicleKills,
            int matchVehiclesDestroyed,
            int matchAirVehiclesDestroyed,
            int matchCaptures,
            int matchRevives,
            int matchHeadshots,
            int matchScore,
            int matchDurationSec) {
        super(Component.translatable("gui.pwpwarfare.victory.title"));
        this.winnerName = winnerName;
        this.winnerFaction = winnerFaction;
        this.subText = subText;
        this.isBlueWinner = isBlueWinner;
        this.matchKills = matchKills;
        this.matchDeaths = matchDeaths;
        this.matchVehicleKills = matchVehicleKills;
        this.matchVehiclesDestroyed = matchVehiclesDestroyed;
        this.matchAirVehiclesDestroyed = matchAirVehiclesDestroyed;
        this.matchCaptures = matchCaptures;
        this.matchRevives = matchRevives;
        this.matchScore = matchScore;
        this.matchDurationSec = matchDurationSec;
        this.openTime = System.currentTimeMillis();
        // итоги прошлого матча (второй матч подряд) не показываем: новые придут с сервера следом
        MatchEndClient.reset();
        ProgressClient.resetMatch();
    }

    /** Исход для этого игрока и степень победы (с сервера); звук — победы или поражения. */
    public VictoryScreen withOutcome(String degree, byte outcome, String loserFaction) {
        this.degree = degree == null ? "" : degree;
        this.outcome = outcome;
        this.loserFaction = loserFaction == null ? "" : loserFaction;
        var sound = outcome == PacketOpenVictoryScreen.OUTCOME_LOSE
                ? ModSounds.MATCH_DEFEAT.get()
                : ModSounds.MATCH_VICTORY.get();
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F, 1.0F));
        return this;
    }

    private boolean won() {
        return outcome == PacketOpenVictoryScreen.OUTCOME_WIN;
    }

    private boolean lost() {
        return outcome == PacketOpenVictoryScreen.OUTCOME_LOSE;
    }

    /** Тест-стенд {@code /pwpui}: пример итогов, наград и прогресса без сервера. */
    public VictoryScreen withSampleData() {
        MatchEndClient.summary = JsonParser.parseString("{\"returnIn\":30,\"winner\":\"BLUE\",\"me\":{\"score\":215,"
                        + "\"kills\":6,\"deaths\":3,\"assists\":4,\"cats\":[{\"id\":\"kill\",\"count\":6,\"points\":60},"
                        + "{\"id\":\"assist\",\"count\":4,\"points\":20},{\"id\":\"revive\",\"count\":2,\"points\":30},"
                        + "{\"id\":\"capture\",\"count\":2,\"points\":50},{\"id\":\"vehicle\",\"count\":1,\"points\":30},"
                        + "{\"id\":\"build\",\"count\":500,\"points\":5},{\"id\":\"heal\",\"count\":200,\"points\":20}]},"
                        + "\"best\":[{\"award\":\"shooter\",\"name\":\"Alex_Sniper_With_A_Long_Name\",\"value\":14,"
                        + "\"me\":false},{\"award\":\"medic\",\"name\":\"Steve\",\"value\":7,\"me\":true},"
                        + "{\"award\":\"logistics\",\"name\":\"Truck\",\"value\":44,\"me\":false},"
                        + "{\"award\":\"leader\",\"name\":\"Lead\",\"value\":610,\"me\":false}]}")
                .getAsJsonObject();
        MatchEndClient.receivedAt = System.currentTimeMillis();
        MatchEndClient.version++;
        ProgressClient.matchProgress = JsonParser.parseString("{\"xp\":1675,\"questXp\":500,\"questCoins\":100,"
                        + "\"level\":{\"before\":{\"level\":3,\"xp\":2400,\"cost\":3000},"
                        + "\"after\":{\"level\":4,\"xp\":1075,\"cost\":4000}},\"founder\":\"new\",\"quests\":["
                        + "{\"id\":\"matches\",\"kind\":\"matches\",\"target\":5,\"progress\":3,\"done\":false,"
                        + "\"rewardXp\":500,\"rewardCoins\":100},{\"id\":\"kills\",\"kind\":\"kills\",\"target\":30,"
                        + "\"progress\":30,\"done\":true,\"justDone\":true,\"rewardXp\":500,\"rewardCoins\":100},"
                        + "{\"id\":\"revives\",\"kind\":\"revives\",\"target\":10,\"progress\":4,\"done\":false,"
                        + "\"rewardXp\":500,\"rewardCoins\":100}]}")
                .getAsJsonObject();
        ProgressClient.version++;
        ClientData.onMatchRewards(1175, 160, 4);
        return this;
    }

    /** Тест-стенд: застыть на моменте сцены вклада — «top» (посадка главной), «total» (итог), «out» (улёт). */
    public VictoryScreen withReelMoment(String moment) {
        this.reelMoment = moment;
        return this;
    }

    /** Данные итогов пришли — построить и запустить сцену вклада (один раз). */
    private void feedReel() {
        if (reel.hasData()) return;
        JsonObject me = obj(MatchEndClient.summary, "me");
        if (me == null) return;
        reel.setData(me, num(me, "score"));
        if (!reel.hasData()) return;
        var plan = com.pigeostudios.pwp.warfare.stats.ContributionReel.plan(reelItems(me), num(me, "score"));
        if (reelMoment != null && !plan.isEmpty()) {
            var last = plan.cards().get(plan.cards().size() - 1);
            reel.freezeAt(
                    switch (reelMoment) {
                        case "total" -> plan.totalEndMs() + 120;
                        case "out" -> plan.outStartMs()
                                + com.pigeostudios.pwp.warfare.stats.ContributionReel.OUT_MS / 2;
                        default -> last.landMs() + 140;
                    });
            return;
        }
        reel.startAt(Math.max(System.currentTimeMillis(), openTime + CONTENT_DELAY_MS + VERDICT_MS + REEL_DELAY_MS));
    }

    private static List<com.pigeostudios.pwp.warfare.stats.ContributionReel.Item> reelItems(JsonObject me) {
        List<com.pigeostudios.pwp.warfare.stats.ContributionReel.Item> items = new ArrayList<>();
        if (me == null || !me.has("cats")) return items;
        for (JsonElement e : me.getAsJsonArray("cats")) {
            JsonObject c = e.getAsJsonObject();
            items.add(new com.pigeostudios.pwp.warfare.stats.ContributionReel.Item(
                    c.get("id").getAsString(), num(c, "count"), num(c, "points")));
        }
        return items;
    }

    // ===================================================== раскладка

    @Override
    protected void init() {
        layer.clear();
        int m = Spacing.SM;
        Rect screen = Rect.of(m, m, width - 2 * m, height - 2 * m);
        int lh = font.lineHeight;
        boolean compact = height < 300;
        Component win = verdictText();
        int ww = font.width(win);
        titleScale = compact ? (ww * 2 <= screen.w() ? 2 : 1) : ww * 4 <= screen.w() ? 4 : ww * 3 <= screen.w() ? 3 : 2;
        if (ww * titleScale > screen.w()) titleScale = 1;
        int flagH = compact ? 0 : height < 400 ? Spacing.XL : Spacing.HUGE;
        int btnH = compact ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int footH = UIDraw.linesHeight(font, footLines(screen.w()).size());
        int subH = UIDraw.linesHeight(
                font, Math.max(1, UIDraw.wrap(font, subLine(), screen.w(), 0).size()));
        Rect[] col = Flow.column(
                screen,
                0,
                Flow.Justify.START,
                flagH,
                flagH > 0 ? Spacing.SM : 0,
                (lh - 1) * titleScale,
                Spacing.XS,
                lh,
                Spacing.XXS,
                subH,
                Spacing.SM,
                Flow.flex(1),
                Spacing.SM,
                footH,
                Spacing.XS,
                btnH);
        flagR = col[0];
        titleR = col[2];
        degreeR = col[4];
        subR = col[6];
        bodyR = col[8].align(
                Math.min(screen.w(), 2 * Spacing.VICTORY_PANEL_MAX_W), col[8].h(), Align.CENTER, Align.STRETCH);
        footR = col[10];
        area = layer.add(new UIScrollArea());
        area.setBounds(bodyR);
        blocks.clear();
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.mine"), this::mineRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.best"), this::bestRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.level"), this::levelRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.quests"), this::questRows));
        layoutBlocks();
        continueButton =
                layer.add(new UIButton(Component.translatable("gui.pwpwarfare.victory.continue"), this::onContinue)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.PLAY));
        int bw = Math.min(screen.w(), Math.max(Spacing.BUTTON_WIDTH, continueButton.preferredWidth()));
        continueButton.setBounds(col[12].align(bw, btnH, Align.CENTER, Align.STRETCH));
        continueButton.setEnabled(false);
    }

    /** Две колонки, если влезают (вклад и уровень слева, лучшие и задания справа), иначе одна. */
    private void layoutBlocks() {
        area.clear();
        int gap = Spacing.SM;
        boolean two = bodyR.w() >= 2 * BLOCK_MIN_W + gap;
        if (two) {
            int cw = (bodyR.w() - gap) / 2;
            int left = blocks.get(0).measure(cw) + gap + blocks.get(2).measure(cw);
            int right = blocks.get(1).measure(cw) + gap + blocks.get(3).measure(cw);
            int full = area.contentWidth(Math.max(left, right));
            cw = (full - gap) / 2;
            placeColumn(0, cw, 0, 2);
            placeColumn(cw + gap, cw, 1, 3);
        } else {
            int total = 0;
            for (InfoBlock b : blocks) total += b.measure(bodyR.w()) + gap;
            int cw = area.contentWidth(total);
            int y = 0;
            for (InfoBlock b : blocks) {
                int h = b.measure(cw);
                if (b == blocks.get(0)) mineLocal = Rect.of(0, y, cw, h);
                area.place(b, Rect.of(0, y, cw, h));
                y += h + gap;
            }
        }
        dataKey = dataKey();
    }

    /** Где блок «Мой вклад» в контенте прокрутки — цель полёта карточек сцены вклада. */
    private Rect mineLocal = Rect.of(0, 0, 0, 0);

    private void placeColumn(int x, int w, int first, int second) {
        int h1 = blocks.get(first).measure(w);
        if (first == 0) mineLocal = Rect.of(x, 0, w, h1);
        area.place(blocks.get(first), Rect.of(x, 0, w, h1));
        area.place(
                blocks.get(second),
                Rect.of(x, h1 + Spacing.SM, w, blocks.get(second).measure(w)));
    }

    /** Меняется, когда пришли новые данные (итоги, награды, прогресс) — блоки перекладываются. */
    private static int dataKey() {
        return Objects.hash(
                MatchEndClient.version,
                ProgressClient.version,
                ClientData.lastMatchXp,
                ClientData.lastMatchCoins,
                ClientData.lastMatchAssists);
    }

    // ===================================================== строки блоков

    private static Component pending() {
        return Component.translatable("pwp_core.victory.pending");
    }

    private static String num(long v) {
        return String.format("%,d", v);
    }

    private static JsonObject obj(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null;
    }

    private static long num(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsLong() : 0;
    }

    /** Мой вклад: очки по категориям, итог, K/D/A, XP и Coins. */
    private List<InfoBlock.Row> mineRows() {
        List<InfoBlock.Row> rows = new ArrayList<>();
        JsonObject me = obj(MatchEndClient.summary, "me");
        if (me != null && me.has("cats")) {
            for (JsonElement e : me.getAsJsonArray("cats")) {
                JsonObject c = e.getAsJsonObject();
                String id = c.get("id").getAsString();
                Component label = Component.translatable("pwpwarfare.xp.reason." + id);
                if (countable(id)) label = Component.translatable("pwp_core.victory.cat_count", label, num(c, "count"));
                rows.add(InfoBlock.Row.kv(
                        label, Component.translatable("pwp_core.victory.points", signed(num(c, "points")))));
            }
            if (rows.isEmpty()) rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.victory.no_points")));
        } else {
            rows.add(InfoBlock.Row.text(pending()));
        }
        long score = me != null ? num(me, "score") : matchScore;
        rows.add(InfoBlock.Row.accent(Component.translatable("pwp_core.victory.total"), Component.literal(num(score))));
        long kills = me != null ? num(me, "kills") : matchKills + matchVehicleKills;
        long deaths = me != null ? num(me, "deaths") : matchDeaths;
        Component assists = me != null
                ? Component.literal(num(num(me, "assists")))
                : ClientData.lastMatchAssists < 0 ? pending() : Component.literal(num(ClientData.lastMatchAssists));
        rows.add(InfoBlock.Row.kv(
                Component.translatable("pwp_core.victory.kda"),
                Component.translatable("pwp_core.victory.kda_value", num(kills), num(deaths), assists)));
        int vehicles = matchVehiclesDestroyed + matchAirVehiclesDestroyed;
        if (vehicles > 0 || matchCaptures > 0 || matchRevives > 0) {
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwp_core.victory.objectives"),
                    Component.translatable(
                            "pwp_core.victory.objectives_value", matchCaptures, matchRevives, vehicles)));
        }
        rows.add(InfoBlock.Row.kv(Component.translatable("pwp_core.victory.time"), duration(matchDurationSec)));
        JsonObject prog = ProgressClient.matchProgress;
        long questXp = num(prog, "questXp"), questCoins = num(prog, "questCoins");
        rows.add(InfoBlock.Row.accent(
                Component.translatable("pwp_core.victory.xp"), reward(ClientData.lastMatchXp, questXp, "xp")));
        rows.add(InfoBlock.Row.accent(
                Component.translatable("pwp_core.victory.coins"),
                reward(ClientData.lastMatchCoins, questCoins, "coins")));
        return rows;
    }

    static boolean countable(String id) {
        return switch (id) {
            case "kill",
                    "assist",
                    "revive",
                    "capture",
                    "vehicle",
                    "teamkill",
                    "fob_built",
                    "rally_placed",
                    "spawn_on",
                    "fob_kill",
                    "rally_kill",
                    "defend",
                    "transport",
                    "vehicle_assist" -> true;
            default -> false;
        };
    }

    private static String signed(long v) {
        return v > 0 ? "+" + num(v) : num(v);
    }

    /** «+1 175» или «+1 175 (+500 за задания)»; ещё считаются — «…». */
    private static Component reward(long match, long quests, String kind) {
        if (match < 0) return pending();
        if (quests <= 0) return Component.literal("+" + num(match));
        return Component.translatable("pwp_core.victory.reward_with_quests", num(match), num(quests));
    }

    /** Лучшие по ролям (с сервера; ники — свои и чужие, это итоги). */
    private List<InfoBlock.Row> bestRows() {
        JsonObject s = MatchEndClient.summary;
        if (s == null || !s.has("best")) return List.of(InfoBlock.Row.text(pending()));
        JsonArray best = s.getAsJsonArray("best");
        List<InfoBlock.Row> rows = new ArrayList<>();
        for (JsonElement e : best) {
            JsonObject b = e.getAsJsonObject();
            String award = b.get("award").getAsString();
            boolean me = b.has("me") && b.get("me").getAsBoolean();
            Component name = Component.literal(b.get("name").getAsString());
            String titleId = com.pwp.cosmetics.client.CosmeticBadges.str(b, "title");
            if (!titleId.isEmpty())
                name = name.copy()
                        .append(" «")
                        .append(com.pwp.cosmetics.client.CosmeticBadges.title(
                                titleId, com.pwp.cosmetics.client.CosmeticBadges.str(b, "titleName")))
                        .append("»");
            Component value = Component.translatable("pwp_core.victory.best_value." + award, name, num(b, "value"));
            rows.add(new InfoBlock.Row(
                    Component.translatable("pwp_core.victory.best." + award),
                    value,
                    me ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY,
                    -1F,
                    -1F,
                    0));
        }
        if (rows.isEmpty()) rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.victory.best_none")));
        return rows;
    }

    /** Уровень «было → стало» (после записи XP в core). */
    private List<InfoBlock.Row> levelRows() {
        JsonObject p = ProgressClient.matchProgress;
        if (p == null) return List.of(InfoBlock.Row.text(Component.translatable("pwp_core.victory.progress_pending")));
        JsonObject level = obj(p, "level");
        if (level == null) return List.of(InfoBlock.Row.text(Component.translatable("pwp_core.victory.offline")));
        LevelCurve.Level after = ProgressClient.level(obj(level, "after"));
        LevelCurve.Level before = ProgressClient.level(obj(level, "before"));
        return ProgressClient.levelRows(after, before, num(p, "xp"));
    }

    /** Задания недели после этого матча; «Основатель» — если выдан сейчас. */
    private List<InfoBlock.Row> questRows() {
        JsonObject p = ProgressClient.matchProgress;
        if (p == null) return List.of(InfoBlock.Row.text(Component.translatable("pwp_core.victory.progress_pending")));
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (p.has("quests") && p.get("quests").isJsonArray()) {
            rows.addAll(ProgressClient.questRows(p.getAsJsonArray("quests")));
        } else {
            rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.victory.offline")));
        }
        if (p.has("founder") && "new".equals(p.get("founder").getAsString())) {
            rows.add(InfoBlock.Row.accent(Component.translatable("pwp_core.victory.founder"), null));
        }
        return rows;
    }

    // ===================================================== отсчёт и «что дальше»

    /** Срок переноса в лобби (мс клиента): от прихода итогов, до них — от открытия экрана. */
    private long deadline() {
        JsonObject s = MatchEndClient.summary;
        if (s != null && MatchEndClient.receivedAt > 0) return MatchEndClient.receivedAt + num(s, "returnIn") * 1000L;
        return openTime + MatchStatsTracker.END_SCREEN_SECONDS * 1000L;
    }

    private int secondsLeft() {
        return (int) Math.max(0, (deadline() - System.currentTimeMillis() + 999) / 1000);
    }

    private Component footText() {
        int left = secondsLeft();
        if (left > 0) {
            return Component.translatable(
                    leaving ? "pwp_core.victory.leaving_in" : "pwp_core.victory.next", clock(left));
        }
        return Component.translatable("pwp_core.victory.leaving_now");
    }

    private List<FormattedCharSequence> footLines(int w) {
        // высота под самую длинную формулировку (с отсчётом), чтобы раскладка не прыгала
        Component longest =
                Component.translatable("pwp_core.victory.next", clock(MatchStatsTracker.END_SCREEN_SECONDS));
        List<FormattedCharSequence> a = UIDraw.wrap(font, longest, w, 0);
        List<FormattedCharSequence> b = UIDraw.wrap(font, footText(), w, 0);
        return a.size() >= b.size() ? a : b;
    }

    private static Component clock(int secs) {
        return Component.literal(String.format("%d:%02d", secs / 60, secs % 60));
    }

    private boolean stuck() {
        return System.currentTimeMillis() > deadline() + STUCK_GRACE_MS;
    }

    private void onContinue() {
        if (leaving && stuck()) {
            super.onClose();
            return;
        }
        leaving = true;
    }

    // ===================================================== отрисовка

    /** Победитель: фракция из lang («ЧВК», «Россия»), иначе имя с сервера (своё имя команды). */
    private Component winText() {
        boolean faction = winnerFaction != null
                && !winnerFaction.isEmpty()
                && !winnerFaction.equals("none")
                && !winnerFaction.equals("bluefor")
                && !winnerFaction.equals("redfor");
        Object name = faction ? com.pwp.coreclient.gui.screens.tabs.LobbyText.faction(winnerFaction) : winnerName;
        return Component.translatable("gui.pwpwarfare.victory.winner", name);
    }

    /** Крупно: «ПОБЕДА» / «ПОРАЖЕНИЕ» для бойца; наблюдателю — «<команда> — победа!». */
    private Component verdictText() {
        if (won()) return Component.translatable("gui.pwpwarfare.victory.verdict.win");
        if (lost()) return Component.translatable("gui.pwpwarfare.victory.verdict.lose");
        return winText();
    }

    /** Степень: «Сокрушительная победа» / «Разгром»… (код с сервера); неизвестна — пусто. */
    private Component degreeText() {
        VictoryDegree d = VictoryDegree.fromCode(degree);
        if (d == VictoryDegree.NONE) return Component.empty();
        return Component.translatable("pwpwarfare.victory.degree." + d.code() + (lost() ? ".lose" : ".win"));
    }

    /** Подзаголовок: кто победил (бойцу) и остаток тикетов победителя (сервер шлёт числом). */
    private Component subLine() {
        Component tickets = Component.empty();
        if (subText != null && !subText.isEmpty()) {
            tickets = subText.chars().allMatch(Character::isDigit)
                    ? Component.translatable("gui.pwpwarfare.victory.tickets_left", subText)
                    : Component.literal(subText);
        }
        if (won() || lost()) {
            return tickets.getString().isEmpty()
                    ? winText()
                    : winText().copy().append("  ·  ").append(tickets);
        }
        return tickets;
    }

    @Override
    public void tick() {
        feedReel();
        if (area != null && dataKey != dataKey()) layoutBlocks();
        if (leaving && stuck() && continueButton != null) {
            continueButton.setVisible(true);
            continueButton.setEnabled(true);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        long elapsed = System.currentTimeMillis() - openTime;
        float bg = UIMath.stagger(elapsed, 0, 0, 0, BG_MS);
        float content = UIMath.stagger(elapsed, 0, CONTENT_DELAY_MS, 0, CONTENT_MS);
        int team = won() ? Colors.ACCENT : lost() ? LOSE_COLOR : isBlueWinner ? Colors.TEAM_BLUE : Colors.TEAM_RED;
        if (bg > 0F) {
            UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
            // поражение — мир за экраном темнее и холоднее
            if (lost()) UIDraw.rect(g, Rect.of(0, 0, width, height), UIDraw.fade(0x60100808, bg));
            // плашка возврата — поверх плотного затемнения: мир без снаряжения за ней не нужен
            if (leaving) UIDraw.rect(g, Rect.of(0, 0, width, height), PWPTheme.Styles.Glass.BG_STRONG);
            Rect band = Rect.of(0, titleR.y() - Spacing.SM, width, subR.bottom() - titleR.y() + 2 * Spacing.SM);
            int c = UIDraw.fade(Colors.withAlpha(team, 0x55), bg);
            UIDraw.gradientH(g, band.left(width / 2), Colors.withAlpha(team, 0), c);
            UIDraw.gradientH(g, band.rightStrip(width - width / 2), c, Colors.withAlpha(team, 0));
        }
        if (leaving) {
            renderLeaving(g, mx, my, pt);
            return;
        }
        if (content > 0.01F) {
            if (flagR.h() > 0) renderFlags(g, flagR, content, team);
            renderVerdict(g, elapsed);
            Component deg = degreeText();
            if (!deg.getString().isEmpty()) {
                float da = UIMath.stagger(elapsed, 0, CONTENT_DELAY_MS + VERDICT_MS, 0, 400);
                UIDraw.centered(
                        g,
                        font,
                        deg,
                        degreeR.centerX(),
                        degreeR.centerY(),
                        UIDraw.fade(lost() ? 0xFFD08A7A : Colors.TEXT_ACCENT, da));
            }
            UIDraw.lines(
                    g,
                    font,
                    UIDraw.wrap(font, subLine(), subR.w(), 0),
                    subR,
                    true,
                    UIDraw.fade(PWPTheme.Text.MUTED, content),
                    false);
            UIDraw.lines(
                    g,
                    font,
                    UIDraw.wrap(font, footText(), footR.w(), 0),
                    footR,
                    true,
                    UIDraw.fade(PWPTheme.Text.CAPTION, content),
                    false);
        }
        // пока идёт сцена вклада — блоки (и полоса прокрутки) спрятаны; проявляются, когда карточки влетают в «Мой
        // вклад»
        long now = System.currentTimeMillis();
        float blocksA = reel.blocksAlpha(now);
        area.setAppearance(content * blocksA, 0, 0);
        for (InfoBlock b : blocks) b.setAppearance(content * blocksA, 0, 0);
        if (content >= 1F && !continueButton.isEnabled()) continueButton.setEnabled(true);
        continueButton.setAppearance(content, 0, 0);
        layer.render(g, mx, my, pt, width, height);
        if (reel.active(now)) {
            // блок во время сцены не рисуется (его экранная рамка не обновляется) — цель из раскладки, прокрутка в
            // начале
            Rect target = mineLocal.w() > 0 ? mineLocal.translate(bodyR.x(), bodyR.y()) : bodyR;
            reel.render(g, bodyR, target, now, width, height);
        }
    }

    /** После «Продолжить»: не пустой мир, а плашка «Возвращаемся в лобби…» с отсчётом. */
    private void renderLeaving(GuiGraphics g, int mx, int my, float pt) {
        int w = Math.min(width - 2 * Spacing.SM, Spacing.VICTORY_PANEL_MAX_W);
        Component head = Component.translatable("pwp_core.victory.leaving");
        Component sub = footText();
        List<FormattedCharSequence> subLines = UIDraw.wrap(font, sub, w - 2 * Spacing.MD, 0);
        int h = Spacing.MD * 2 + font.lineHeight * 2 + Spacing.SM + UIDraw.linesHeight(font, subLines.size());
        Rect plate = Rect.of((width - w) / 2, (height - h) / 2, w, h);
        UIDraw.glass(g, plate, 1F, true);
        List<FormattedCharSequence> headLines = UIDraw.wrap(font, head, (w - 2 * Spacing.MD) / 2, 1);
        FormattedCharSequence hl = headLines.isEmpty() ? head.getVisualOrderText() : headLines.get(0);
        int hw = font.width(hl) * 2;
        g.pose().pushPose();
        g.pose().translate(plate.centerX() - hw / 2F, plate.y() + Spacing.MD, 0);
        g.pose().scale(2F, 2F, 1F);
        UIDraw.text(g, font, hl, 0, 0, PWPTheme.Text.HEADING, true);
        g.pose().popPose();
        UIDraw.lines(
                g,
                font,
                subLines,
                Rect.of(
                        plate.x() + Spacing.MD,
                        plate.y() + Spacing.MD + font.lineHeight * 2 + Spacing.SM,
                        w - 2 * Spacing.MD,
                        h),
                true,
                PWPTheme.Text.MUTED,
                false);
        if (stuck()) {
            continueButton.setBounds(Rect.of(
                    plate.centerX() - Spacing.BUTTON_WIDTH / 2,
                    plate.bottom() + Spacing.SM,
                    Spacing.BUTTON_WIDTH,
                    Spacing.BUTTON_HEIGHT));
            continueButton.setAppearance(1F, 0, 0);
            continueButton.render(g, mx, my, pt);
        }
    }

    /** Цвет полосы и подсветки при поражении — приглушённый красный. */
    private static final int LOSE_COLOR = 0xFF8A2E2E;

    /**
     * Вердикт с ударом: влетает крупнее (×1,6 → ×1) с проявлением; у победы — проблеск по буквам. В конце масштаб
     * целый — пиксельный шрифт остаётся чётким.
     */
    private void renderVerdict(GuiGraphics g, long elapsed) {
        float k = UIMath.stagger(elapsed, 0, CONTENT_DELAY_MS, 0, VERDICT_MS);
        if (k <= 0F) return;
        Component win = verdictText();
        List<FormattedCharSequence> title = UIDraw.wrap(font, win, titleR.w() / titleScale, 1);
        FormattedCharSequence line = title.isEmpty() ? win.getVisualOrderText() : title.get(0);
        float punch = 1F + (1F - Easing.easeOutBack(k)) * 0.6F;
        float s = titleScale * punch;
        float tw = font.width(line) * s;
        float th = (font.lineHeight - 1) * s;
        int color = won() ? Colors.TEXT_ACCENT : lost() ? 0xFFE0DCD8 : PWPTheme.Text.HEADING;
        g.pose().pushPose();
        g.pose().translate(titleR.centerX() - tw / 2F, titleR.centerY() - th / 2F, 0);
        g.pose().scale(s, s, 1F);
        UIDraw.text(g, font, line, 0, 0, UIDraw.fade(color, Math.min(1F, k * 1.6F)), true);
        g.pose().popPose();
        float sweep = UIMath.stagger(elapsed, 0, CONTENT_DELAY_MS + VERDICT_MS, 0, 700);
        if (won() && sweep > 0F && sweep < 1F) {
            int left = Math.round(titleR.centerX() - tw / 2F);
            int right = Math.round(titleR.centerX() + tw / 2F);
            int bw = Math.max(8, titleR.h());
            int x = Math.round(left - bw + sweep * (right - left + bw));
            g.enableScissor(left, titleR.y(), right, titleR.bottom());
            UIDraw.gradientH(g, Rect.of(x, titleR.y(), bw / 2, titleR.h()), 0x00FFFFFF, 0x50FFFFFF);
            UIDraw.gradientH(g, Rect.of(x + bw / 2, titleR.y(), bw - bw / 2, titleR.h()), 0x50FFFFFF, 0x00FFFFFF);
            g.disableScissor();
        }
    }

    /** Флаг победителя (крупно, с подсветкой) против флага проигравших (меньше, приглушён). */
    private void renderFlags(GuiGraphics g, Rect row, float o, int team) {
        int h = row.h();
        int w = h * 16 / 9;
        ResourceLocation loser = flag(loserFaction);
        int lh = Math.round(h * 0.62F);
        int lw = lh * 16 / 9;
        Component vs = Component.translatable("pwpwarfare.intro.vs");
        int gap = Spacing.MD * 2 + font.width(vs);
        int total = loser != null ? w + gap + lw : w;
        Rect win = Rect.of(row.centerX() - total / 2, row.y(), w, h);
        UIDraw.rect(g, win.outset(3), UIDraw.fade(Colors.withAlpha(team, 0x50), o));
        UIDraw.shadow(g, win, o);
        ResourceLocation tex = flag(winnerFaction);
        if (tex != null) UIDraw.image(g, tex, win, UIDraw.fade(0xFFFFFFFF, o));
        else UIDraw.rect(g, win, UIDraw.fade(team, o));
        UIDraw.outline(g, win.outset(1), UIDraw.fade(PWPTheme.Styles.Glass.FRAME_TINT, o));
        UIDraw.rect(g, Rect.of(win.x(), win.bottom() + Spacing.XXS, win.w(), Spacing.ACCENT_BAR), UIDraw.fade(team, o));
        if (loser == null) return;
        UIDraw.centered(g, font, vs, win.right() + gap / 2, row.centerY(), UIDraw.fade(PWPTheme.Text.MUTED, o));
        Rect lr = Rect.of(win.right() + gap, row.centerY() - lh / 2, lw, lh);
        UIDraw.image(g, loser, lr, UIDraw.fade(0xFF8A8A8A, o * 0.75F));
        UIDraw.rect(g, lr, UIDraw.fade(0x50000000, o));
        UIDraw.outline(g, lr.outset(1), UIDraw.fade(0x40FFFFFF, o));
    }

    /** «17 мин 4 с» на языке клиента (было латиницей «17m 4s»). */
    static Component duration(int secs) {
        int s = Math.max(0, secs);
        if (s < 60) return Component.translatable("pwp_core.time.sec", s);
        int m = s / 60;
        if (m >= 60) return Component.translatable("pwp_core.time.hours_minutes", m / 60, m % 60);
        return Component.translatable("pwp_core.time.min_sec", m, s % 60);
    }

    private static ResourceLocation flag(String faction) {
        if (faction == null || faction.isBlank() || faction.equals("none")) return null;
        return switch (faction.toLowerCase()) {
            case "ukraine", "russia", "usa", "nato", "bluefor", "redfor", "insurgency", "pmc" -> new ResourceLocation(
                    "pwpwarfare", "textures/gui/flags/" + faction.toLowerCase() + ".png");
            default -> null;
        };
    }

    // ===================================================== ввод

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // пробел/Enter — пропустить сцену вклада
        if ((keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER)
                && reel.active(System.currentTimeMillis())) {
            reel.skip();
            return true;
        }
        // Esc — как «Продолжить»: не в пустой мир, а «Возвращаемся в лобби…»
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (leaving && stuck()) super.onClose();
            else leaving = true;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (leaving) {
            if (stuck() && continueButton.isMouseOver(mx, my)) return continueButton.mouseClicked(mx, my, button);
            return true;
        }
        // клик во время сцены вклада — пропустить её (кнопки под сценой не нажимаются случайно)
        if (reel.active(System.currentTimeMillis())) {
            reel.skip();
            return true;
        }
        if (layer.mouseClicked(mx, my, button)) return true;
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        layer.mouseReleased(mx, my, button);
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        if (!leaving && layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
