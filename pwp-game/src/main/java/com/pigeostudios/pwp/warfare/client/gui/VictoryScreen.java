package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.MatchEndClient;
import com.pigeostudios.pwp.warfare.client.MatchNames;
import com.pigeostudios.pwp.warfare.client.SquadRegroupClient;
import com.pigeostudios.pwp.warfare.client.gui.ui.WDraw;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.match.VictoryDegree;
import com.pigeostudios.pwp.warfare.network.PacketOpenVictoryScreen;
import com.pigeostudios.pwp.warfare.sound.ModSounds;
import com.pigeostudios.pwp.warfare.stats.MatchStatsTracker;
import com.pigeostudios.pwp.warfare.stats.MatchTip;
import com.pigeostudios.pwp.warfare.stats.SquadRegroup;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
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
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIMath;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UITooltip;
import com.pwp.coreclient.ui.UIType;
import com.pwp.coreclient.ui.layout.Align;
import com.pwp.coreclient.ui.layout.Rect;
import com.pwp.coreclient.ui.layout.VictoryLayout;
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
 * Итоги матча «как Squad» (кадры {@code F_4204_end_summary}, {@code F_4237_end_scoreboard}; шаблон Д свода), геометрия
 * — {@link VictoryLayout} (pwp-logic). Две вкладки сверху по центру, справа — «Лобби через 0:29».
 *
 * <p>«Сводка»: длительность боя с картой и режимом; полоса исхода во всю ширину — личный вердикт «ПОБЕДА» /
 * «ПОРАЖЕНИЕ» (роль «событие», удар и звук), под ним степень победы ({@code VictoryDegree} — считает сервер); под
 * полосой — «<команда> — победа» и остаток тикетов; две карточки сторон (флаг победителя и тикеты; проигравшие
 * приглушены, их тикеты клиенту не приходят); ряд карточек «лучших по ролям» (стрелок, медик, логист, лидер — с
 * сервера, полный текст — в подсказке).
 *
 * <p>«Вклад и прогресс»: сцена «Твой вклад» ({@link ContributionReelView}, расписание — ContributionReel в pwp-logic:
 * категории очков вылетают от слабой к главной со звуком, итог докручивается, карточки улетают в «Мой вклад»), затем
 * прокрутка блоков — мой вклад (очки по категориям {@code ScoreRules}, XP, Coins), лучшие по ролям, уровень
 * «было → стало», задания недели. Вкладка открывается сама через несколько секунд после вердикта (если игрок не
 * выбрал вкладку сам); клик/пробел/Enter — пропустить сцену. Галерея: {@code warfare.victory.reel_top|total|out}.
 *
 * <p>Внизу: «Твои очки» слева, «что дальше» с отсчётом по центру и «Продолжить» справа. «Продолжить» (и Esc) не
 * выкидывает в пустой мир без снаряжения (сервер переносит всех в лобби через
 * {@link MatchStatsTracker#END_SCREEN_SECONDS} с): экран остаётся плашкой «Возвращаемся в лобби…» с отсчётом. Если
 * переноса нет дольше {@link #STUCK_GRACE_MS} после срока — экран можно закрыть.
 */
public class VictoryScreen extends Screen {
    private static final long BG_MS = 400;
    private static final long CONTENT_DELAY_MS = 400;
    private static final long CONTENT_MS = 800;
    /** Перенос в лобби не случился через столько после срока — дать закрыть экран. */
    static final long STUCK_GRACE_MS = 15_000;
    /** Колонка блока не уже (две колонки — если влезают две такие). */
    static final int BLOCK_MIN_W = 200;
    /** Сводка на экране столько после вердикта, потом — вкладка «Вклад» со сценой (если вкладку не выбрали сами). */
    private static final long SUMMARY_HOLD_MS = 3500;

    private static final int TAB_SUMMARY = 0;
    private static final int TAB_CONTRIBUTION = 1;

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
    private final UITooltip.Hover hoverTip = new UITooltip.Hover();
    private UIScrollArea area;
    private UIButton continueButton;
    private VictoryLayout.Result lay;
    private Rect bodyR = Rect.of(0, 0, 0, 0);
    private boolean leaving;
    private int dataKey = Integer.MIN_VALUE;
    private int tab = TAB_SUMMARY;
    /** Игрок сам выбрал вкладку — сами больше не переключаем. */
    private boolean tabChosen;
    /** Сцена «Твой вклад» (на вкладке «Вклад»; карточки улетают в блок «Мой вклад»). */
    private final ContributionReelView reel = new ContributionReelView(Minecraft.getInstance().font);
    /** Превью галереи: застыть на моменте сцены («top», «total», «out»); null — живая сцена. */
    private String reelMoment;
    /**
     * Бойцы своего отряда без себя — снимок на открытии итогов (потом отряды могут распасться): блок «Твой отряд» и
     * «Позвать отряд в пати» ({@link SquadRegroupClient}). Пусто — блока нет.
     */
    private List<String> squadMates;
    /** Был в отряде к концу боя — для совета {@link MatchTip}. */
    private boolean inSquad;
    /** Превью {@code /pwpui}: пакетов не шлём. */
    private boolean preview;
    /** «Позвать отряд» нажата — кнопка остаётся «позовём в лобби» и при перестройке экрана. */
    private boolean squadInvited;

    private InfoBlock squadBlock;
    private UIButton inviteButton;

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
        // свой отряд — по синхронизированным отрядам (данные игрока на клиент не приходят)
        Minecraft mc = Minecraft.getInstance();
        String me = mc.player != null
                ? mc.player.getGameProfile().getName()
                : mc.getUser().getName();
        WarfareWorldData.Squad sq = ClientData.mySquad(me);
        this.inSquad = sq != null;
        this.squadMates = sq == null ? List.of() : SquadRegroup.targets(sq.members, me);
        this.squadInvited = SquadRegroupClient.armed();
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
        preview = true;
        inSquad = true;
        squadInvited = false;
        squadMates = List.of("Steve", "Alex_Sniper", "Truck", "Lead", "Medic_Kate");
        return this;
    }

    /** Тест-стенд: застыть на моменте сцены вклада — «top» (посадка главной), «total» (итог), «out» (улёт). */
    public VictoryScreen withReelMoment(String moment) {
        this.reelMoment = moment;
        this.tab = TAB_CONTRIBUTION;
        this.tabChosen = true;
        return this;
    }

    /** Тест-стенд: сразу вкладка «Вклад и прогресс» (без сцены — блоки). */
    public VictoryScreen withContributionTab() {
        this.tab = TAB_CONTRIBUTION;
        this.tabChosen = true;
        return this;
    }

    /** Данные итогов пришли — построить сцену вклада (один раз); старт — при показе вкладки «Вклад». */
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
        if (tab == TAB_CONTRIBUTION) startReel();
    }

    /** Сцена идёт, только когда видна вкладка «Вклад»: не раньше конца вердикта. */
    private void startReel() {
        reel.startAt(Math.max(System.currentTimeMillis(), openTime + CONTENT_DELAY_MS + VERDICT_MS));
    }

    private void showTab(int t, boolean byPlayer) {
        if (byPlayer) tabChosen = true;
        tab = t;
        if (t == TAB_CONTRIBUTION && reel.hasData() && reelMoment == null) startReel();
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

    private static Component tabLabel(int t) {
        return UIType.caps(Component.translatable(
                t == TAB_SUMMARY ? "pwp_ui_game.victory.tab.summary" : "pwp_ui_game.victory.tab.contribution"));
    }

    /** Карточек «лучших» — сколько прислал сервер (до 4), до итогов — 3 заглушки. */
    private static int bestCount() {
        JsonObject s = MatchEndClient.summary;
        if (s == null || !s.has("best") || !s.get("best").isJsonArray()) return 3;
        int n = s.getAsJsonArray("best").size();
        return n == 0 ? 1 : Math.min(4, n);
    }

    private VictoryLayout.Result computeLayout() {
        int pad = 2 * Spacing.SM;
        int[] tabW = {font.width(tabLabel(TAB_SUMMARY)) + pad, font.width(tabLabel(TAB_CONTRIBUTION)) + pad};
        int countdownW = font.width(Component.translatable("pwp_ui_game.victory.lobby_in", "0:00")) + 2;
        int verdictW = font.width(verdictText());
        int myScoreW = font.width(Component.translatable("pwp_ui_game.victory.my_score", "0000")) + 2;
        // вместо значка — рамка клавиши Enter (UIButton.keyHint)
        int continueW = font.width(Component.translatable("gui.pwpwarfare.victory.continue"))
                + com.pwp.coreclient.ui.hud.HudPrompt.keyWidth(font, enterKey())
                + 4 * Spacing.SM;
        return VictoryLayout.compute(
                width,
                height,
                font.lineHeight,
                tabW,
                countdownW,
                verdictW,
                UIType.scale(UIType.Role.EVENT, height),
                myScoreW,
                bestCount(),
                continueW);
    }

    @Override
    protected void init() {
        layer.clear();
        lay = computeLayout();
        Rect body = lay.body();
        bodyR = body.align(Math.min(body.w(), 2 * Spacing.VICTORY_PANEL_MAX_W), body.h(), Align.CENTER, Align.STRETCH);
        area = layer.add(new UIScrollArea());
        area.setBounds(bodyR);
        blocks.clear();
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.mine"), this::mineRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.best"), this::bestRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.level"), this::levelRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.victory.quests"), this::questRows));
        squadBlock = null;
        inviteButton = null;
        if (!squadMates.isEmpty()) {
            squadBlock =
                    new InfoBlock(() -> Component.translatable("pwp_ui_game.victory.squad.title"), this::squadRows);
            inviteButton = new UIButton(inviteLabel(), this::onInviteSquad).style(UIButton.Style.OUTLINE);
            inviteButton.tooltip(new UITooltip.Content(
                    Component.translatable("pwp_ui_game.victory.squad.invite"),
                    List.of(Component.translatable("pwp_ui_game.victory.squad.invite_tip"))));
            inviteButton.setEnabled(!squadInvited);
        }
        layoutBlocks();
        continueButton =
                layer.add(new UIButton(Component.translatable("gui.pwpwarfare.victory.continue"), this::onContinue)
                        .style(UIButton.Style.ACCENT)
                        .keyHint(enterKey()));
        continueButton.tooltip(new UITooltip.Content(
                Component.translatable("gui.pwpwarfare.victory.continue"),
                List.of(Component.translatable("pwp_ui_game.victory.continue_tip"))));
        continueButton.setBounds(lay.continueButton());
        continueButton.setEnabled(false);
    }

    /**
     * Две колонки, если влезают (вклад и уровень слева, лучшие и задания справа; «Твой отряд» — под более короткой),
     * иначе одна («Твой отряд» — сразу под «Мой вклад»).
     */
    private void layoutBlocks() {
        area.clear();
        int gap = Spacing.SM;
        boolean two = bodyR.w() >= 2 * BLOCK_MIN_W + gap;
        if (two) {
            int cw = (bodyR.w() - gap) / 2;
            int left = blocks.get(0).measure(cw) + gap + blocks.get(2).measure(cw);
            int right = blocks.get(1).measure(cw) + gap + blocks.get(3).measure(cw);
            boolean squadRight = right <= left;
            int squad = squadBlock != null ? gap + squadHeight(cw) : 0;
            int full = area.contentWidth(Math.max(left + (squadRight ? 0 : squad), right + (squadRight ? squad : 0)));
            cw = (full - gap) / 2;
            int leftBottom = placeColumn(0, cw, 0, 2);
            int rightBottom = placeColumn(cw + gap, cw, 1, 3);
            if (squadBlock != null) {
                if (squadRight) placeSquad(cw + gap, rightBottom + gap, cw);
                else placeSquad(0, leftBottom + gap, cw);
            }
        } else {
            int total = 0;
            for (InfoBlock b : blocks) total += b.measure(bodyR.w()) + gap;
            if (squadBlock != null) total += squadHeight(bodyR.w()) + gap;
            int cw = area.contentWidth(total);
            int y = 0;
            for (InfoBlock b : blocks) {
                int h = b.measure(cw);
                if (b == blocks.get(0)) mineLocal = Rect.of(0, y, cw, h);
                area.place(b, Rect.of(0, y, cw, h));
                y += h + gap;
                if (b == blocks.get(0) && squadBlock != null) y = placeSquad(0, y, cw) + gap;
            }
        }
        dataKey = dataKey();
    }

    /** Высота блока «Твой отряд» с кнопкой внизу. */
    private int squadHeight(int w) {
        return squadBlock.measure(w) + VictoryLayout.BUTTON_H + Spacing.SM;
    }

    /** «Твой отряд»: строки блока и под ними внутри той же панели — «Позвать отряд в пати». Возвращает низ. */
    private int placeSquad(int x, int y, int w) {
        int h = squadHeight(w);
        area.place(squadBlock, Rect.of(x, y, w, h));
        int bh = VictoryLayout.BUTTON_H;
        area.place(inviteButton, Rect.of(x + Spacing.SM, y + h - Spacing.SM - bh, Math.max(0, w - 2 * Spacing.SM), bh));
        return y + h;
    }

    /** Бойцы отряда одной строкой (перенос, без «…»). */
    private List<InfoBlock.Row> squadRows() {
        return List.of(new InfoBlock.Row(
                Component.literal(String.join(", ", squadMates)), null, PWPTheme.Text.BODY, -1F, -1F, 0));
    }

    private Component inviteLabel() {
        return Component.translatable(
                squadInvited ? "pwp_ui_game.victory.squad.armed" : "pwp_ui_game.victory.squad.invite");
    }

    /**
     * «Позвать отряд в пати»: приглашения уйдут из лобби (пати принимает только лобби, решает сервер по правилам
     * пати) — здесь лишь запомнить, кого звать.
     */
    private void onInviteSquad() {
        if (squadInvited || squadMates.isEmpty()) return;
        if (!preview) SquadRegroupClient.arm(squadMates);
        squadInvited = true;
        if (inviteButton != null) {
            inviteButton.label(inviteLabel());
            inviteButton.setEnabled(false);
        }
    }

    /** Где блок «Мой вклад» в контенте прокрутки — цель полёта карточек сцены вклада. */
    private Rect mineLocal = Rect.of(0, 0, 0, 0);

    /** Колонка из двух блоков; возвращает низ второго. */
    private int placeColumn(int x, int w, int first, int second) {
        int h1 = blocks.get(first).measure(w);
        if (first == 0) mineLocal = Rect.of(x, 0, w, h1);
        area.place(blocks.get(first), Rect.of(x, 0, w, h1));
        int h2 = blocks.get(second).measure(w);
        area.place(blocks.get(second), Rect.of(x, h1 + Spacing.SM, w, h2));
        return h1 + Spacing.SM + h2;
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

    /** Совет «что делать лучше» по своим данным матча ({@link MatchTip}); NONE — строки нет. */
    private MatchTip.Tip tip() {
        JsonObject s = MatchEndClient.summary;
        JsonObject me = obj(s, "me");
        boolean best = false;
        if (s != null && s.has("best") && s.get("best").isJsonArray()) {
            for (JsonElement e : s.getAsJsonArray("best")) {
                JsonObject b = e.isJsonObject() ? e.getAsJsonObject() : null;
                if (b != null && b.has("me") && b.get("me").getAsBoolean()) best = true;
            }
        }
        return MatchTip.choose(new MatchTip.Stats(
                matchDurationSec,
                myScore(),
                (int) (me != null ? num(me, "kills") : matchKills + matchVehicleKills),
                (int) (me != null ? num(me, "deaths") : matchDeaths),
                matchRevives,
                matchCaptures,
                (int) catCount(me, "defend"),
                inSquad,
                best));
    }

    /** Счётчик категории очков из итогов ({@code me.cats}); нет — 0. */
    private static long catCount(JsonObject me, String id) {
        if (me == null || !me.has("cats") || !me.get("cats").isJsonArray()) return 0;
        for (JsonElement e : me.getAsJsonArray("cats")) {
            JsonObject c = e.isJsonObject() ? e.getAsJsonObject() : null;
            if (c != null && c.has("id") && id.equals(c.get("id").getAsString())) return num(c, "count");
        }
        return 0;
    }

    /** Мой вклад: совет, очки по категориям, итог, K/D/A, XP и Coins. */
    private List<InfoBlock.Row> mineRows() {
        List<InfoBlock.Row> rows = new ArrayList<>();
        MatchTip.Tip tip = tip();
        if (tip != MatchTip.Tip.NONE) {
            rows.add(InfoBlock.Row.accent(Component.translatable("pwp_ui_game.victory.tip." + tip.id()), null));
        }
        JsonObject me = obj(MatchEndClient.summary, "me");
        int head = rows.size();
        if (me != null && me.has("cats")) {
            for (JsonElement e : me.getAsJsonArray("cats")) {
                JsonObject c = e.getAsJsonObject();
                String id = c.get("id").getAsString();
                Component label = Component.translatable("pwpwarfare.xp.reason." + id);
                if (countable(id)) label = Component.translatable("pwp_core.victory.cat_count", label, num(c, "count"));
                rows.add(InfoBlock.Row.kv(
                        label, Component.translatable("pwp_core.victory.points", signed(num(c, "points")))));
            }
            if (rows.size() == head) rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.victory.no_points")));
        } else {
            rows.add(InfoBlock.Row.text(pending()));
        }
        long score = myScore();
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

    /** Очки за матч: с сервера (итоги), до них — из пакета открытия экрана. */
    private long myScore() {
        JsonObject me = obj(MatchEndClient.summary, "me");
        return me != null ? num(me, "score") : matchScore;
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

    /** Имя лучшего с титулом косметики («Ник «Титул»»). */
    private static Component bestName(JsonObject b) {
        Component name = Component.literal(b.get("name").getAsString());
        String titleId = com.pwp.cosmetics.client.CosmeticBadges.str(b, "title");
        if (!titleId.isEmpty())
            name = name.copy()
                    .append(" «")
                    .append(com.pwp.cosmetics.client.CosmeticBadges.title(
                            titleId, com.pwp.cosmetics.client.CosmeticBadges.str(b, "titleName")))
                    .append("»");
        return name;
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
            Component value =
                    Component.translatable("pwp_core.victory.best_value." + award, bestName(b), num(b, "value"));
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
        rows.addAll(eventRows(obj(p, "event")));
        return rows;
    }

    /** Праздник: «Снежинки +12 (всего 145)» и новые вещи дорожки, заданий и цели. */
    static List<InfoBlock.Row> eventRows(JsonObject ev) {
        if (ev == null) return List.of();
        List<InfoBlock.Row> rows = new ArrayList<>();
        String currency = com.pwp.cosmetics.gui.EventScreen.text(ev, "currency");
        if (currency.isEmpty()) currency = net.minecraft.client.resources.language.I18n.get("pwp_core.hub.event.title");
        rows.add(InfoBlock.Row.accent(
                Component.literal(currency),
                Component.translatable("pwp_core.victory.event_tokens", num(ev, "tokens"), num(ev, "balance"))));
        JsonArray items = ev.has("items") && ev.get("items").isJsonArray() ? ev.getAsJsonArray("items") : null;
        if (items != null && items.size() > 0) {
            rows.add(InfoBlock.Row.accent(Component.translatable("pwp_core.victory.event_items", items.size()), null));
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

    private static Component clock(int secs) {
        return Component.literal(com.pwp.api.util.TimeFmt.mss(secs));
    }

    private boolean stuck() {
        return System.currentTimeMillis() > deadline() + STUCK_GRACE_MS;
    }

    /** Подпись клавиши Enter на кнопке «В лобби» — через KeyNames, как у переназначаемых. */
    private static Component enterKey() {
        return com.pwp.coreclient.ui.KeyNames.of(
                com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_ENTER));
    }

    private void onContinue() {
        if (leaving && stuck()) {
            super.onClose();
            return;
        }
        leaving = true;
    }

    // ===================================================== тексты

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

    /** Остаток тикетов победителя (сервер шлёт числом) или текст с сервера; пусто — нет. */
    private Component ticketsText() {
        if (subText == null || subText.isEmpty()) return Component.empty();
        return subText.chars().allMatch(Character::isDigit)
                ? Component.translatable("gui.pwpwarfare.victory.tickets_left", subText)
                : Component.literal(subText);
    }

    /** Под полосой: кто победил (бойцу) и остаток тикетов победителя. */
    private Component subLine() {
        Component tickets = ticketsText();
        if (won() || lost()) {
            return tickets.getString().isEmpty()
                    ? winText()
                    : winText().copy().append("  ·  ").append(tickets);
        }
        return tickets;
    }

    // ===================================================== кадр

    @Override
    public void tick() {
        feedReel();
        if (area != null && dataKey != dataKey()) {
            lay = computeLayout(); // карточек «лучших» столько, сколько прислал сервер
            layoutBlocks();
        }
        // сводка показана — сама открывается вкладка «Вклад» со сценой, если игрок не выбрал вкладку
        long since = System.currentTimeMillis() - openTime;
        if (!tabChosen
                && tab == TAB_SUMMARY
                && reel.hasData()
                && since > CONTENT_DELAY_MS + VERDICT_MS + SUMMARY_HOLD_MS) {
            showTab(TAB_CONTRIBUTION, false);
        }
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
        int team = won() ? Colors.ACCENT : lost() ? Colors.DANGER : isBlueWinner ? Colors.TEAM_BLUE : Colors.TEAM_RED;
        if (bg > 0F) {
            UIBackdrop.overlay(g, width, height, UIBackdrop.Shade.NONE);
            // поражение — мир за экраном темнее и холоднее
            if (lost()) UIDraw.rect(g, Rect.of(0, 0, width, height), UIDraw.fade(0x60100808, bg));
            // плашка возврата — поверх плотного затемнения: мир без снаряжения за ней не нужен
            if (leaving) UIDraw.rect(g, Rect.of(0, 0, width, height), PWPTheme.Styles.Glass.BG_STRONG);
        }
        if (leaving) {
            area.setVisible(false);
            renderLeaving(g, mx, my, pt);
            return;
        }
        Object hovered = null;
        UITooltip.Content tip = null;
        if (content > 0.01F) {
            hovered = renderTabs(g, mx, my, content);
            renderCountdown(g, content);
            if (tab == TAB_SUMMARY) {
                Object h = renderSummary(g, elapsed, content, team, mx, my);
                if (h != null) {
                    hovered = h;
                    tip = bestTip((Integer) h);
                }
            }
            renderBottom(g, content);
        }
        // вкладка «Вклад»: пока идёт сцена — блоки (и полоса прокрутки) спрятаны; проявляются, когда карточки
        // влетают в «Мой вклад»
        long now = System.currentTimeMillis();
        boolean contribution = tab == TAB_CONTRIBUTION;
        area.setVisible(contribution);
        float blocksA = contribution ? reel.blocksAlpha(now) : 0F;
        area.setAppearance(content * blocksA, 0, 0);
        for (InfoBlock b : blocks) b.setAppearance(content * blocksA, 0, 0);
        if (squadBlock != null) {
            squadBlock.setAppearance(content * blocksA, 0, 0);
            inviteButton.setAppearance(content * blocksA, 0, 0);
        }
        if (content >= 1F && !continueButton.isEnabled()) continueButton.setEnabled(true);
        continueButton.setAppearance(content, 0, 0);
        layer.render(g, mx, my, pt, width, height);
        if (contribution && reel.active(now)) {
            // блок во время сцены не рисуется (его экранная рамка не обновляется) — цель из раскладки, прокрутка в
            // начале
            Rect target = mineLocal.w() > 0 ? mineLocal.translate(bodyR.x(), bodyR.y()) : bodyR;
            reel.render(g, bodyR, target, now, width, height);
        }
        if (!(hovered instanceof Integer)) hovered = null;
        hoverTip.render(g, hovered, tip, mx, my, width, height);
    }

    /** Вкладки по центру сверху (рамки как у Squad: выбранная — светлая заливка). Возвращает вкладку под курсором. */
    private Object renderTabs(GuiGraphics g, int mx, int my, float o) {
        Object hovered = null;
        Rect[] tabs = lay.tabs();
        for (int i = 0; i < tabs.length; i++) {
            Rect r = tabs[i];
            boolean sel = i == tab;
            boolean hover = r.contains(mx, my);
            if (hover) hovered = "tab" + i;
            if (sel) UIDraw.rect(g, r, UIDraw.fade(0xE6E8E6E0, o));
            else if (hover) UIDraw.rect(g, r, UIDraw.fade(0x40FFFFFF, o));
            else UIDraw.rect(g, r, UIDraw.fade(0x60000000, o));
            UIDraw.outline(g, r, UIDraw.fade(sel ? 0xFFFFFFFF : 0xA0FFFFFF, o));
            Component label = UIDraw.ellipsize(font, tabLabel(i), r.w() - 4);
            UIDraw.text(
                    g,
                    font,
                    label,
                    r.centerX() - font.width(label) / 2,
                    r.y() + (r.h() - font.lineHeight) / 2 + 1,
                    UIDraw.fade(sel ? 0xFF14161A : PWPTheme.Text.BODY, o),
                    false);
        }
        return hovered;
    }

    /** Справа в строке вкладок: «Лобби через 0:29» (как «VOTING BEGINS :57» у Squad). */
    private void renderCountdown(GuiGraphics g, float o) {
        Rect r = lay.countdown();
        int left = secondsLeft();
        Component c = left > 0
                ? Component.translatable("pwp_ui_game.victory.lobby_in", clock(left))
                : Component.translatable("pwp_ui_game.victory.lobby_now");
        Component shown = UIDraw.ellipsize(font, c, r.w());
        UIDraw.text(
                g,
                font,
                shown,
                r.right() - font.width(shown),
                r.y() + (r.h() - font.lineHeight) / 2 + 1,
                UIDraw.fade(PWPTheme.Text.BODY, o),
                false);
    }

    /** Вкладка «Сводка»; возвращает номер карточки «лучшего» под курсором (для подсказки) или null. */
    private Integer renderSummary(GuiGraphics g, long elapsed, float content, int team, int mx, int my) {
        // длительность с картой и режимом
        Component dur = Component.translatable(
                "pwp_ui_game.victory.duration",
                MatchNames.mapAndMode(ClientData.currentMapImage, ClientData.gameMode),
                duration(matchDurationSec));
        Rect d = lay.duration();
        Component dShown = UIDraw.ellipsize(font, dur, d.w());
        UIDraw.text(
                g,
                font,
                dShown,
                d.centerX() - font.width(dShown) / 2,
                d.y(),
                UIDraw.fade(PWPTheme.Text.BODY, content),
                false);

        // полоса исхода во всю ширину: цвет исхода плотнее к центру
        Rect band = lay.band();
        int mid = UIDraw.fade(Colors.withAlpha(team, 0x66), content);
        int edge = UIDraw.fade(Colors.withAlpha(team, 0x26), content);
        UIDraw.gradientH(g, band.left(width / 2), edge, mid);
        UIDraw.gradientH(g, band.rightStrip(width - width / 2), mid, edge);
        UIDraw.hline(g, 0, width, band.y(), UIDraw.fade(Colors.withAlpha(team, 0xA0), content));
        UIDraw.hline(g, 0, width, band.bottom() - 1, UIDraw.fade(Colors.withAlpha(team, 0xA0), content));
        renderVerdict(g, elapsed);
        Component deg = degreeText();
        if (!deg.getString().isEmpty()) {
            float da = UIMath.stagger(elapsed, 0, CONTENT_DELAY_MS + VERDICT_MS, 0, 400);
            Rect dr = lay.degree();
            int s = lay.degreeScale();
            Component shown = font.width(deg) * s <= dr.w() ? deg : UIDraw.ellipsize(font, deg, dr.w());
            if (font.width(deg) * s > dr.w()) s = 1;
            UIDraw.textScaled(
                    g,
                    font,
                    shown,
                    dr.centerX() - font.width(shown) * s / 2,
                    dr.y(),
                    s,
                    UIDraw.fade(lost() ? PWPTheme.Text.DANGER : Colors.TEXT_ACCENT, da),
                    true);
        }
        Rect w = lay.winner();
        Component sub = subLine();
        if (!sub.getString().isEmpty()) {
            Component subShown = UIDraw.ellipsize(font, sub, w.w());
            UIDraw.text(
                    g,
                    font,
                    subShown,
                    w.centerX() - font.width(subShown) / 2,
                    w.y(),
                    UIDraw.fade(PWPTheme.Text.HEADING, content),
                    true);
        }

        // карточки сторон: слева победитель с тикетами, справа проигравшие (приглушены; их тикеты не приходят)
        int winColor = isBlueWinner ? Colors.TEAM_BLUE : Colors.TEAM_RED;
        int loseColor = isBlueWinner ? Colors.TEAM_RED : Colors.TEAM_BLUE;
        String digits =
                subText != null && !subText.isEmpty() && subText.chars().allMatch(Character::isDigit) ? subText : null;
        sideCard(
                g,
                lay.tickets()[0],
                flag(winnerFaction),
                winColor,
                digits != null
                        ? Component.literal(digits)
                        : UIType.caps(Component.translatable("pwp_ui_game.victory.side_won")),
                digits != null,
                false,
                content);
        sideCard(
                g,
                lay.tickets()[1],
                flag(loserFaction),
                loseColor,
                UIType.caps(Component.translatable("pwp_ui_game.victory.side_lost")),
                false,
                true,
                content);

        // лучшие по ролям
        Integer hovered = null;
        Rect[] cards = lay.best();
        JsonObject s = MatchEndClient.summary;
        JsonArray best = s != null && s.has("best") && s.get("best").isJsonArray() ? s.getAsJsonArray("best") : null;
        for (int i = 0; i < cards.length; i++) {
            Rect r = cards[i];
            JsonObject b = best != null && i < best.size() ? best.get(i).getAsJsonObject() : null;
            bestCard(g, r, b, best != null && best.isEmpty(), content);
            if (r.contains(mx, my) && b != null) hovered = i;
        }
        return hovered;
    }

    /** Карточка стороны: флаг сверху (полоса цвета стороны), внизу — тикеты со значком или подпись. */
    private void sideCard(
            GuiGraphics g,
            Rect r,
            ResourceLocation flag,
            int color,
            Component value,
            boolean ticketIcon,
            boolean dim,
            float o) {
        UIDraw.rect(g, r, UIDraw.fade(0xC0101215, o));
        int fh = Math.max(4, r.h() - font.lineHeight - 8);
        Rect fr = Rect.of(r.x(), r.y(), r.w(), fh);
        if (flag != null) UIDraw.image(g, flag, fr, UIDraw.fade(dim ? 0xFF8A8A8A : 0xFFFFFFFF, o));
        else UIDraw.rect(g, fr, UIDraw.fade(color, o * (dim ? 0.5F : 1F)));
        if (dim) UIDraw.rect(g, fr, UIDraw.fade(0x50000000, o));
        UIDraw.rect(g, Rect.of(r.x(), fr.bottom(), r.w(), 2), UIDraw.fade(color, o));
        UIDraw.outline(g, r, UIDraw.fade(0x60FFFFFF, o));
        int iconW = ticketIcon ? font.lineHeight + 3 : 0;
        Component shown = UIDraw.ellipsize(font, value, r.w() - 2 * Spacing.SM - iconW);
        int tw = font.width(shown) + (ticketIcon ? font.lineHeight + 3 : 0);
        int tx = r.centerX() - tw / 2;
        int ty = fr.bottom() + 2 + (r.bottom() - fr.bottom() - 2 - font.lineHeight) / 2 + 1;
        if (ticketIcon) {
            WDraw.icon(g, WarfareIcon.TICKET, tx, ty - 1, font.lineHeight, UIDraw.fade(PWPTheme.Text.BODY, o));
            tx += font.lineHeight + 3;
        }
        UIDraw.text(g, font, shown, tx, ty, UIDraw.fade(dim ? PWPTheme.Text.MUTED : PWPTheme.Text.HEADING, o), false);
    }

    /** Карточка «лучшего»: роль капсом сверху, ник и значение — переносом; полный текст — в подсказке. */
    private void bestCard(GuiGraphics g, Rect r, JsonObject b, boolean none, float o) {
        int lh = font.lineHeight;
        boolean me = b != null && b.has("me") && b.get("me").getAsBoolean();
        UIDraw.rect(g, r, UIDraw.fade(0xC0101215, o));
        UIDraw.rect(g, Rect.of(r.x(), r.y(), r.w(), 2), UIDraw.fade(me ? Colors.TEXT_ACCENT : 0x80FFFFFF, o));
        UIDraw.outline(g, r, UIDraw.fade(me ? Colors.TEXT_ACCENT : 0x50FFFFFF, o));
        Rect in = r.inset(4, 5, 4, 3);
        Component caption = b != null
                ? UIType.caps(Component.translatable(
                        "pwp_core.victory.best." + b.get("award").getAsString()))
                : UIType.caps(Component.translatable("pwp_core.victory.best"));
        Component capShown = UIDraw.ellipsize(font, caption, in.w());
        UIDraw.text(
                g,
                font,
                capShown,
                in.centerX() - font.width(capShown) / 2,
                in.y(),
                UIDraw.fade(PWPTheme.Text.MUTED, o),
                false);
        Component body;
        if (b != null) {
            body = Component.translatable(
                    "pwp_core.victory.best_value." + b.get("award").getAsString(), bestName(b), num(b, "value"));
        } else {
            body = none ? Component.translatable("pwp_core.victory.best_none") : pending();
        }
        int lines = Math.max(1, (in.bottom() - (in.y() + lh + 3)) / (lh + 1));
        // перенос только по пробелам (WordWrap): ник не рвётся посреди слова; ник шире карточки — своей строкой
        // с «…» (ник — не смысл, полный — в подсказке), значение — следующими строками целиком
        String text = body.getString();
        List<String> wrapped = new java.util.ArrayList<>();
        if (b != null) {
            String full = bestName(b).getString();
            if (!full.isEmpty() && font.width(full) > in.w() && text.startsWith(full)) {
                // как NameBadgeFit: ник не режется ради титула — титул своей строкой («…» только если и он шире)
                String nick = b.get("name").getAsString();
                String title = full.substring(nick.length()).trim();
                wrapped.add(
                        UIDraw.ellipsize(font, Component.literal(nick), in.w()).getString());
                if (!title.isEmpty() && wrapped.size() < lines)
                    wrapped.add(UIDraw.ellipsize(font, Component.literal(title), in.w())
                            .getString());
                text = text.substring(full.length()).replaceFirst("^\\s*·\\s*", "");
            }
        }
        if (wrapped.size() < lines) {
            List<String> rest =
                    com.pwp.coreclient.ui.layout.WordWrap.wrap(text, in.w(), lines - wrapped.size(), font::width);
            if (com.pwp.coreclient.ui.UIAudit.ON && com.pwp.coreclient.ui.UIAudit.active()) {
                if (rest.size() > 1) com.pwp.coreclient.ui.UIAudit.wrapped(text, rest);
            }
            wrapped.addAll(rest);
        }
        int y = in.y() + lh + 3;
        for (String line : wrapped) {
            UIDraw.text(
                    g,
                    font,
                    Component.literal(line),
                    in.centerX() - font.width(line) / 2,
                    y,
                    UIDraw.fade(me ? PWPTheme.Text.ACCENT : PWPTheme.Text.BODY, o),
                    false);
            y += lh + 1;
        }
    }

    private UITooltip.Content bestTip(int i) {
        JsonObject s = MatchEndClient.summary;
        if (s == null || !s.has("best")) return null;
        JsonArray best = s.getAsJsonArray("best");
        if (i < 0 || i >= best.size()) return null;
        JsonObject b = best.get(i).getAsJsonObject();
        String award = b.get("award").getAsString();
        return new UITooltip.Content(
                Component.translatable("pwp_core.victory.best." + award),
                List.of(Component.translatable("pwp_core.victory.best_value." + award, bestName(b), num(b, "value"))));
    }

    /** Нижняя строка: «Твои очки» слева, «что дальше» с отсчётом — между ними и кнопкой (до двух строк). */
    private void renderBottom(GuiGraphics g, float o) {
        Rect ms = lay.myScore();
        Component score = Component.translatable("pwp_ui_game.victory.my_score", num(myScore()));
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, score, ms.w()),
                ms.x(),
                ms.y(),
                UIDraw.fade(Colors.TEXT_ACCENT, o),
                false);
        Rect r = lay.serverLine();
        List<FormattedCharSequence> lines = UIDraw.wrap(font, footText(), r.w(), 2);
        int step = font.lineHeight + 1;
        int y = r.y() + (r.h() - (lines.size() * step - 1)) / 2;
        for (FormattedCharSequence line : lines) {
            UIDraw.text(g, font, line, r.right() - font.width(line), y, UIDraw.fade(PWPTheme.Text.CAPTION, o), false);
            y += step;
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

    /**
     * Вердикт с ударом: влетает крупнее (×1,6 → ×1) с проявлением; у победы — проблеск по буквам. В конце масштаб
     * целый — пиксельный шрифт остаётся чётким.
     */
    private void renderVerdict(GuiGraphics g, long elapsed) {
        float k = UIMath.stagger(elapsed, 0, CONTENT_DELAY_MS, 0, VERDICT_MS);
        if (k <= 0F) return;
        Rect titleR = lay.verdict();
        int titleScale = Math.max(1, lay.verdictScale());
        Component win = verdictText();
        List<FormattedCharSequence> title = UIDraw.wrap(font, win, Math.max(1, (width - 8) / titleScale), 1);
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
            case "ukraine",
                    "russia",
                    "usa",
                    "nato",
                    "bluefor",
                    "redfor",
                    "insurgency",
                    "pmc",
                    "germany",
                    "militia" -> new ResourceLocation(
                    "pwpwarfare", "textures/gui/flags/" + faction.toLowerCase() + ".png");
            default -> null;
        };
    }

    // ===================================================== ввод

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // пробел/Enter — пропустить сцену вклада
        if ((keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_ENTER)
                && tab == TAB_CONTRIBUTION
                && reel.active(System.currentTimeMillis())) {
            reel.skip();
            return true;
        }
        // Enter — главное действие «В лобби» (как кнопка: пока она недоступна или идёт возврат — ничего)
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            if (continueButton != null && (leaving ? stuck() : continueButton.isEnabled())) onContinue();
            return true;
        }
        // Esc — как «В лобби»: не в пустой мир, а «Возвращаемся в лобби…»
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (leaving && stuck()) super.onClose();
            else leaving = true;
            return true;
        }
        // ←/→ — соседняя вкладка
        if (!leaving && (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT)) {
            showTab(keyCode == GLFW.GLFW_KEY_LEFT ? TAB_SUMMARY : TAB_CONTRIBUTION, true);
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
        if (lay != null && button == 0) {
            Rect[] tabs = lay.tabs();
            for (int i = 0; i < tabs.length; i++) {
                if (tabs[i].contains(mx, my)) {
                    showTab(i, true);
                    return true;
                }
            }
        }
        // клик во время сцены вклада — пропустить её (кнопки под сценой не нажимаются случайно)
        if (tab == TAB_CONTRIBUTION && reel.active(System.currentTimeMillis())) {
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
        if (!leaving && tab == TAB_CONTRIBUTION && layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
