package com.pwp.coreclient.gui.screens;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.cosmetics.CosmeticRules;
import com.pwp.api.progress.FirstBattle;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.progress.ProgressClient;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UINav;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.layout.Fit;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Карточка «Задания» в «Меню PWP» (этап 6 беты): уровень и XP до следующего, три задания недели с прогрессом и
 * наградой, сколько осталось до новой недели, титул «Основатель». Новичку первым — «Первый бой» ({@link FirstBattle}):
 * блок есть, только пока core присылает {@code firstBattle}. Данные — тип {@code weeklyQuests} (сервер → core),
 * экран только показывает. Тест-стенд: {@code /pwpui open core.quests}.
 */
@OnlyIn(Dist.CLIENT)
public class PWPQuestsScreen extends Screen {
    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final List<InfoBlock> blocks = new ArrayList<>();
    /** «Первый бой» новичка — над остальными, только когда данные его несут. */
    private InfoBlock firstBlock;

    private UIScrollArea area;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private int seenVersion = -1;
    private int laidOutFor = -1;

    public PWPQuestsScreen(Screen parent) {
        this(parent, false);
    }

    private PWPQuestsScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.quests.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Превью без сети: пример недели (этап 6). */
    public static PWPQuestsScreen preview() {
        JsonObject d = new JsonObject();
        d.addProperty("endsAt", GameClock.realMillis() + 3L * 86_400_000 + 4 * 3_600_000);
        JsonArray q = new JsonArray();
        q.add(sample("matches", 5, 3, false));
        q.add(sample("kills", 30, 30, true));
        q.add(sample("revives", 10, 4, false));
        d.add("quests", q);
        JsonObject lvl = new JsonObject();
        lvl.addProperty("level", 4);
        lvl.addProperty("xp", 1250);
        lvl.addProperty("cost", 4000);
        d.add("level", lvl);
        d.addProperty("founder", true);
        JsonObject first = new JsonObject();
        JsonArray steps = new JsonArray();
        for (FirstBattle.Step s : FirstBattle.Step.values()) {
            JsonObject st = new JsonObject();
            st.addProperty("id", s.id());
            st.addProperty("done", s != FirstBattle.Step.CAPTURE);
            steps.add(st);
        }
        first.add("steps", steps);
        first.addProperty("done", false);
        d.add("firstBattle", first);
        ProgressClient.weekly = d;
        ProgressClient.weeklyState = ProgressClient.State.OK;
        ProgressClient.version++;
        return new PWPQuestsScreen(null, true);
    }

    private static JsonObject sample(String kind, int target, int progress, boolean done) {
        JsonObject o = new JsonObject();
        o.addProperty("id", kind);
        o.addProperty("kind", kind);
        o.addProperty("target", target);
        o.addProperty("progress", progress);
        o.addProperty("done", done);
        o.addProperty("rewardXp", 500);
        o.addProperty("rewardCoins", 100);
        return o;
    }

    @Override
    protected void init() {
        if (!preview && seenVersion < 0) ProgressClient.requestWeekly();
        layer.clear();
        blocks.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        panel = v[0];
        area = layer.add(new UIScrollArea());
        area.setBounds(panel);
        firstBlock = new InfoBlock(() -> Component.translatable("pwp_core.quests.first_battle"), this::firstRows);
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.quests.level"), this::levelRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.quests.week"), this::questRows));
        blocks.add(new InfoBlock(() -> Component.translatable("pwp_core.quests.founder"), this::founderRows));
        layoutBlocks();
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw);
        layer.add(new UIButton(UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(foot[1]);
    }

    /** Блоки друг под другом в прокрутке; высота каждого — по его строкам. */
    private void layoutBlocks() {
        area.clear();
        List<InfoBlock> shown = new ArrayList<>(blocks.size() + 1);
        if (firstBattle() != null) shown.add(firstBlock);
        shown.addAll(blocks);
        int total = 0;
        for (InfoBlock b : shown) total += b.measure(panel.w()) + Spacing.SM;
        int cw = area.contentWidth(total);
        int y = 0;
        for (InfoBlock b : shown) {
            int h = b.measure(cw);
            area.place(b, Rect.of(0, y, cw, h));
            y += h + Spacing.SM;
        }
        laidOutFor = ProgressClient.version;
    }

    private List<InfoBlock.Row> stateRows() {
        return List.of(InfoBlock.Row.text(Component.translatable(
                ProgressClient.weeklyState == ProgressClient.State.OFFLINE
                        ? "pwp_core.quests.offline"
                        : "pwp_core.quests.loading")));
    }

    private List<InfoBlock.Row> levelRows() {
        JsonObject d = ProgressClient.weekly;
        if (d == null || !d.has("level")) return stateRows();
        return ProgressClient.levelRows(ProgressClient.level(d.getAsJsonObject("level")), null, 0);
    }

    private List<InfoBlock.Row> questRows() {
        JsonObject d = ProgressClient.weekly;
        if (d == null || !d.has("quests")) return stateRows();
        List<InfoBlock.Row> rows = new ArrayList<>(ProgressClient.questRows(d.getAsJsonArray("quests")));
        if (d.has("endsAt")) {
            rows.add(InfoBlock.Row.text(ProgressClient.weekLeft(d.get("endsAt").getAsLong(), GameClock.realMillis())));
        }
        rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.quests.hint")));
        return rows;
    }

    /** Блок «Первый бой» из данных core; нет — null (игрок не новичок или старый core). */
    private static JsonObject firstBattle() {
        JsonObject d = ProgressClient.weekly;
        if (d == null || !d.has("firstBattle") || !d.get("firstBattle").isJsonObject()) return null;
        return d.getAsJsonObject("firstBattle");
    }

    private static boolean flag(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    /** Шаги с отметкой «выполнено», затем награда — титул «Первый бой». */
    private List<InfoBlock.Row> firstRows() {
        JsonObject f = firstBattle();
        if (f == null) return stateRows();
        boolean done = flag(f, "done");
        Component title = Component.translatable(CosmeticRules.titleKey(FirstBattle.TITLE_ID));
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (!done) rows.add(InfoBlock.Row.accent(Component.translatable("pwp_core.quests.first_battle.hint"), null));
        JsonArray steps = f.has("steps") && f.get("steps").isJsonArray() ? f.getAsJsonArray("steps") : new JsonArray();
        for (JsonElement e : steps) {
            if (!e.isJsonObject()) continue;
            JsonObject st = e.getAsJsonObject();
            FirstBattle.Step s =
                    FirstBattle.Step.byId(st.has("id") ? st.get("id").getAsString() : "");
            if (s == null) continue;
            boolean ok = flag(st, "done");
            int color = ok ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Styles.Progress.FILL_XP;
            rows.add(new InfoBlock.Row(
                    Component.translatable(s.langKey()),
                    ok
                            ? Component.translatable("pwp_core.quest.done")
                            : Component.translatable("pwp_core.quest.progress", 0, 1),
                    ok ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Text.BODY,
                    ok ? 1F : 0F,
                    -1F,
                    color));
        }
        rows.add(
                done
                        ? InfoBlock.Row.accent(Component.translatable("pwp_core.quests.first_battle.done", title), null)
                        : InfoBlock.Row.text(Component.translatable("pwp_core.quests.first_battle.reward", title)));
        return rows;
    }

    private List<InfoBlock.Row> founderRows() {
        JsonObject d = ProgressClient.weekly;
        if (d == null) return stateRows();
        boolean has = d.has("founder") && d.get("founder").getAsBoolean();
        return List.of(InfoBlock.Row.text(
                Component.translatable(has ? "pwp_core.quests.founder_have" : "pwp_core.quests.founder_hint")));
    }

    @Override
    public void tick() {
        seenVersion = ProgressClient.version;
        if (laidOutFor != ProgressClient.version && area != null) layoutBlocks();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PWPPauseScreen.renderMenuBackground(g, width, height);
        Fit.Density d = PWPChrome.density(width, height);
        PWPChrome.topBar(g, PWPTheme.Fonts.display(), width, d, 1F, title);
        layer.render(g, mouseX, mouseY, partialTick, width, height);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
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
        if (layer.mouseScrolled(mx, my, delta)) return true;
        return super.mouseScrolled(mx, my, delta);
    }

    @Override
    public boolean isPauseScreen() {
        return parent == null || parent.isPauseScreen();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }
}
