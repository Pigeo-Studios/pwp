package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.network.PacketHandler;
import com.pigeostudios.pwp.warfare.server.DivisionVoteService;
import com.pigeostudios.pwp.warfare.util.DivisionNames;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
import com.pwp.coreclient.ui.UIScrollArea;
import com.pwp.coreclient.ui.UIToast;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Голосование за дивизию перед боем: слева варианты с числом голосов, справа техника и параметры выбранного.
 * Открывается само (если не открыт другой экран) и из карточки «Дивизии». Тест-стенд: {@code /pwpui} →
 * {@code warfare.divisionvote}.
 */
@OnlyIn(Dist.CLIENT)
public class DivisionVoteScreen extends Screen implements com.pwp.coreclient.ui.UINav.Child {
    private static final Logger LOG = LoggerFactory.getLogger(DivisionVoteScreen.class);
    private static JsonObject data;
    private static int version;
    private static boolean listening;

    private final Screen parent;
    private final boolean preview;
    private final UILayer layer = new UILayer();
    private final List<UIButton> buttons = new ArrayList<>();
    private UIScrollArea details;
    private UIButton done;
    /** Состав выбранной дивизии: подписи читают {@code data}/{@code shown} в момент отрисовки. */
    private final InfoBlock block = new InfoBlock(
            () -> Component.translatable("pwpwarfare.divisions.vote.timer", data == null ? 0 : number(data, "seconds")),
            () -> rows(selected()));

    private String shown = "";
    private int laidOutFor = -1;
    private int optionCount = -1;
    private int ticks;
    /** Первый показ уже был: запрос данных и сброс — не на каждый ресайз. */
    private boolean opened;

    public DivisionVoteScreen(Screen parent) {
        this(parent, false);
    }

    private DivisionVoteScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwpwarfare.divisions.vote.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Сервер открыл голосование: показать экран (из игры или меню K), а если игрок занят другим — напомнить. */
    public static void invite() {
        Minecraft mc = Minecraft.getInstance();
        // после выбора команды клиент сам открывает меню K — без этого голосование не открылось бы никогда
        if (mc.screen == null || mc.screen instanceof DeployScreen) mc.setScreen(new DivisionVoteScreen(mc.screen));
        else UIToast.showKey("pwpwarfare.divisions.vote.started", UIToast.Kind.INFO);
    }

    private static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!DivisionVoteService.DATA_TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> {
                    data = o;
                    version++;
                });
            } catch (RuntimeException e) {
                LOG.warn("Голосование за дивизию: битый ответ", e);
            }
        });
    }

    /** Превью без сети. */
    public static DivisionVoteScreen preview() {
        data = JsonParser.parseString(
                        "{\"active\":true,\"faction\":\"russia\",\"seconds\":64,\"mine\":\"armored\",\"options\":["
                                + "{\"id\":\"armored\",\"name\":\"Танковая\",\"votes\":7,\"fobLimit\":8,\"supplyBonus\":0,"
                                + "\"vehicles\":[{\"role\":\"TANK\",\"name\":\"Т-90\",\"count\":2},"
                                + "{\"role\":\"SUPPLY\",\"name\":\"Урал\",\"count\":2}]},"
                                + "{\"id\":\"logistics\",\"name\":\"Тыловая (логистика)\",\"votes\":3,\"fobLimit\":10,"
                                + "\"supplyBonus\":50,\"vehicles\":[{\"role\":\"SUPPLY\",\"name\":\"КамАЗ\",\"count\":4}]},"
                                + "{\"id\":\"light\",\"name\":\"Лёгкая\",\"votes\":0,\"fobLimit\":8,\"supplyBonus\":0,"
                                + "\"vehicles\":[]}]}")
                .getAsJsonObject();
        version++;
        return new DivisionVoteScreen(null, true);
    }

    @Override
    protected void init() {
        // данные — один раз при открытии (дальше их обновляет tick): на ресайз init зовётся снова, и прежний
        // сброс data = null гасил экран до ответа сервера. Сброс нужен только при открытии — data общая
        // для всех экранов, ответ прошлого голосования («active»: false) закрыл бы новый экран сразу
        if (!preview && !opened) {
            opened = true;
            listen();
            data = null;
            request();
        }
        optionCount = -1;
        laidOutFor = -1;
        build();
    }

    private void request() {
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(
                new DataRequest(DivisionVoteService.DATA_TYPE, "{}"));
    }

    private List<JsonObject> options() {
        List<JsonObject> out = new ArrayList<>();
        if (data != null && data.has("options")) {
            for (JsonElement e : data.getAsJsonArray("options")) out.add(e.getAsJsonObject());
        }
        return out;
    }

    /** Разметка заново — при первом ответе и если сменилось число вариантов. */
    private void build() {
        layer.clear();
        buttons.clear();
        Fit.Density d = PWPChrome.density(width, height);
        int m = d == Fit.Density.COMPACT ? Spacing.SM : PWPChrome.margin(width);
        int top = PWPChrome.topBarHeight(d);
        int footer = PWPChrome.footerHeight(d);
        int actionH = d == Fit.Density.COMPACT ? Spacing.BUTTON_SMALL_HEIGHT : Spacing.BUTTON_HEIGHT;
        int w = Math.min(width - 2 * m, Spacing.MENU_WIDTH_MAX * 2);
        Rect body = Rect.of((width - w) / 2, top + m / 2, w, height - top - footer - m);
        Rect[] v = Flow.column(body, Spacing.SM, Flow.Justify.START, Flow.flex(1), actionH);
        Rect[] cols = Flow.row(v[0], Spacing.SM, Flow.Justify.START, Flow.flex(2), Flow.flex(3));

        List<JsonObject> options = options();
        optionCount = options.size();
        int step = options.isEmpty() ? actionH : Math.min(actionH + Spacing.XS, cols[0].h() / options.size());
        for (int i = 0; i < options.size(); i++) {
            String id = str(options.get(i), "id");
            UIButton b = new UIButton(name(options.get(i)), () -> choose(id));
            b.setBounds(Rect.of(cols[0].x(), cols[0].y() + i * step, cols[0].w(), step - Spacing.XS));
            buttons.add(layer.add(b));
        }
        details = layer.add(new UIScrollArea());
        details.setBounds(cols[1]);
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw);
        done = new UIButton(com.pwp.coreclient.ui.UINav.backLabel(parent), this::onClose)
                .style(UIButton.Style.ACCENT)
                .icon(UIIcon.CHECK);
        layer.add(done).setBounds(foot[1]);
        refresh();
    }

    private void choose(String id) {
        shown = id;
        if (!preview) {
            PacketHandler.INSTANCE.sendToServer(new DivisionVoteService.Vote(id));
            request();
        }
        refresh();
    }

    /** Подписи с голосами и подробности — по свежему ответу, без пересборки кнопок. */
    private void refresh() {
        laidOutFor = version;
        List<JsonObject> options = options();
        String mine = data == null ? "" : str(data, "mine");
        for (int i = 0; i < Math.min(options.size(), buttons.size()); i++) {
            JsonObject o = options.get(i);
            buttons.get(i)
                    .label(Component.translatable("pwpwarfare.divisions.vote.option", name(o), number(o, "votes")))
                    .style(str(o, "id").equals(mine) ? UIButton.Style.ACCENT : UIButton.Style.DARK);
        }
        // перекладываем тот же блок: высота зависит от числа машин
        details.clear();
        int width = details.contentWidth(block.measure(details.bounds().w()));
        details.place(block, Rect.of(0, 0, width, block.measure(width)));
    }

    /** Вариант, чей состав показываем: нажатый, иначе мой голос, иначе первый. */
    private JsonObject selected() {
        List<JsonObject> options = options();
        String mine = data == null ? "" : str(data, "mine");
        for (String wanted : new String[] {shown, mine}) {
            for (JsonObject o : options) {
                if (str(o, "id").equals(wanted)) return o;
            }
        }
        return options.isEmpty() ? null : options.get(0);
    }

    private List<InfoBlock.Row> rows(JsonObject o) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (o == null) {
            rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.ui.loading")));
            return rows;
        }
        rows.add(InfoBlock.Row.accent(Component.translatable("pwpwarfare.divisions.division"), name(o)));
        rows.add(InfoBlock.Row.kv(
                Component.translatable("pwpwarfare.divisions.fob_limit"),
                Component.literal(String.valueOf(number(o, "fobLimit")))));
        int bonus = number(o, "supplyBonus");
        rows.add(InfoBlock.Row.kv(
                Component.translatable("pwpwarfare.divisions.supply_bonus"),
                Component.literal(bonus > 0 ? "+" + bonus : "—")));
        if (o.has("vehicles") && o.getAsJsonArray("vehicles").size() > 0) {
            rows.add(InfoBlock.Row.text(Component.translatable("pwpwarfare.divisions.vehicles")));
            for (JsonElement e : o.getAsJsonArray("vehicles")) {
                JsonObject v = e.getAsJsonObject();
                rows.add(InfoBlock.Row.kv(
                        Component.literal(str(v, "name")),
                        Component.translatable("pwpwarfare.divisions.count", number(v, "count"))));
            }
        } else {
            rows.add(InfoBlock.Row.text(Component.translatable("pwpwarfare.divisions.no_vehicles")));
        }
        return rows;
    }

    /** Название варианта на языке игрока. */
    private static Component name(JsonObject o) {
        return DivisionNames.of(data == null ? "" : str(data, "faction"), str(o, "id"), str(o, "name"));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static int number(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0;
    }

    @Override
    public void tick() {
        if (!preview && ++ticks % 20 == 0) request();
        if (laidOutFor == version || data == null) return;
        // голосование кончилось — экран больше не нужен
        if (data.has("active") && !data.get("active").getAsBoolean()) {
            onClose();
            return;
        }
        if (options().size() != optionCount) build();
        else refresh();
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
        return false;
    }

    @Override
    public void onClose() {
        com.pwp.coreclient.ui.UINav.back(this);
    }

    @Override
    public Screen navParent() {
        return parent;
    }
}
