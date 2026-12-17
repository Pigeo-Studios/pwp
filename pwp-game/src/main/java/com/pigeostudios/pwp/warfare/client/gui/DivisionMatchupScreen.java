package com.pigeostudios.pwp.warfare.client.gui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pigeostudios.pwp.warfare.server.DivisionMatchup;
import com.pwp.coreclient.gui.screens.PWPChrome;
import com.pwp.coreclient.gui.screens.PWPPauseScreen;
import com.pwp.coreclient.gui.screens.tabs.LobbyText;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.progress.InfoBlock;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UILayer;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Карточка «Дивизии» в «Меню PWP» (фича 8 AAS): наша дивизия против вражеской — фракции, имена, техника; у своей ещё
 * лимит ФОБов, прибавка к сбросу снабжения и стартовые тикеты. Данные — тип {@link DivisionMatchup#TYPE}; тикеты и
 * параметры врага сервер не присылает. Тест-стенд: {@code /pwpui} → {@code warfare.divisions}.
 */
@OnlyIn(Dist.CLIENT)
public class DivisionMatchupScreen extends Screen implements com.pwp.coreclient.ui.UINav.Child {
    private static final Logger LOG = LoggerFactory.getLogger(DivisionMatchupScreen.class);
    private static JsonObject data;
    private static int version;
    private static boolean listening;

    private final Screen parent;
    private final boolean preview;
    /** Данные запрошены один раз на экземпляр (init() зовётся и при ресайзе, и при возврате из голосования). */
    private boolean requested;

    private final UILayer layer = new UILayer();
    private final List<InfoBlock> blocks = new ArrayList<>();
    private UIScrollArea area;
    private Rect panel = Rect.of(0, 0, 0, 0);
    private int laidOutFor = -1;
    private UIButton vote;

    private static boolean voting() {
        return data != null
                && data.has("mine")
                && data.getAsJsonObject("mine").has("voting")
                && data.getAsJsonObject("mine").get("voting").getAsBoolean();
    }

    public DivisionMatchupScreen(Screen parent) {
        this(parent, false);
    }

    private DivisionMatchupScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.hub.divisions.title"));
        this.parent = parent;
        this.preview = preview;
    }

    /** Ответы сервера — в кэш экрана (один раз за запуск клиента). */
    public static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            if (!DivisionMatchup.TYPE.equals(type)) return;
            try {
                JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                Minecraft.getInstance().execute(() -> {
                    data = o;
                    version++;
                });
            } catch (RuntimeException e) {
                LOG.warn("Дивизии: битый ответ", e);
            }
        });
    }

    /** Превью без сети: пример матча. */
    public static DivisionMatchupScreen preview() {
        data = JsonParser.parseString("{\"team\":\"BLUE\",\"mode\":\"aas\","
                        + "\"mine\":{\"faction\":\"ukraine\",\"division\":\"Тыловая (логистика)\",\"icon\":\"logistics\","
                        + "\"vehicles\":[{\"role\":\"SUPPLY\",\"name\":\"КрАЗ\",\"count\":4},"
                        + "{\"role\":\"APC\",\"name\":\"БТР-4\",\"count\":1}],\"fobLimit\":10,\"supplyBonus\":50,"
                        + "\"startTickets\":800},"
                        + "\"enemy\":{\"faction\":\"russia\",\"division\":\"Танковая\",\"icon\":\"armored\","
                        + "\"vehicles\":[{\"role\":\"TANK\",\"name\":\"Т-90\",\"count\":2}]}}")
                .getAsJsonObject();
        version++;
        return new DivisionMatchupScreen(null, true);
    }

    /** Показ экрана (из setScreen, не при ресайзе): свежие данные — и при возврате из голосования. */
    @Override
    public void added() {
        super.added();
        if (preview) return;
        if (!requested) {
            requested = true;
            listen();
        }
        com.pwp.coreclient.network.PacketHandler.INSTANCE.sendToServer(new DataRequest(DivisionMatchup.TYPE, "{}"));
    }

    @Override
    protected void init() {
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
        blocks.add(new InfoBlock(() -> Component.translatable("pwpwarfare.divisions.mine"), () -> sideRows("mine")));
        blocks.add(new InfoBlock(() -> Component.translatable("pwpwarfare.divisions.enemy"), () -> sideRows("enemy")));
        layoutBlocks();
        int bw = Math.min(Spacing.BUTTON_WIDTH, w / 3);
        Rect[] foot = Flow.row(v[1], Spacing.SM, Flow.Justify.START, Flow.flex(1), bw);
        // своя команда голосует — кнопка перехода к голосованию (появляется с ответом сервера)
        vote = new UIButton(Component.translatable("pwpwarfare.divisions.vote.button"), () -> Minecraft.getInstance()
                        .setScreen(new DivisionVoteScreen(this)))
                .style(UIButton.Style.PRIMARY);
        layer.add(vote).setBounds(Rect.of(foot[1].x() - bw - Spacing.SM, foot[1].y(), bw, foot[1].h()));
        vote.setVisible(voting());
        layer.add(new UIButton(com.pwp.coreclient.ui.UINav.backLabel(parent), this::onClose)
                        .style(UIButton.Style.ACCENT)
                        .icon(UIIcon.CHECK))
                .setBounds(foot[1]);
    }

    /** Две колонки, если влезают (наша слева, вражеская справа), иначе друг под другом. */
    private void layoutBlocks() {
        area.clear();
        int gap = Spacing.SM;
        if (panel.w() >= 2 * 200 + gap) {
            int cw = (panel.w() - gap) / 2;
            int h = Math.max(blocks.get(0).measure(cw), blocks.get(1).measure(cw));
            int full = area.contentWidth(h);
            cw = (full - gap) / 2;
            area.place(blocks.get(0), Rect.of(0, 0, cw, blocks.get(0).measure(cw)));
            area.place(blocks.get(1), Rect.of(cw + gap, 0, cw, blocks.get(1).measure(cw)));
        } else {
            int total = 0;
            for (InfoBlock b : blocks) total += b.measure(panel.w()) + gap;
            int cw = area.contentWidth(total);
            int y = 0;
            for (InfoBlock b : blocks) {
                int h = b.measure(cw);
                area.place(b, Rect.of(0, y, cw, h));
                y += h + gap;
            }
        }
        laidOutFor = version;
    }

    private List<InfoBlock.Row> sideRows(String key) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (data == null || !data.has(key) || !data.get(key).isJsonObject()) {
            rows.add(InfoBlock.Row.text(Component.translatable("pwp_core.ui.loading")));
            return rows;
        }
        JsonObject s = data.getAsJsonObject(key);
        rows.add(InfoBlock.Row.accent(
                Component.translatable("pwpwarfare.divisions.faction"), LobbyText.faction(str(s, "faction"))));
        String div = str(s, "division");
        boolean choosing = s.has("voting") && s.get("voting").getAsBoolean();
        rows.add(InfoBlock.Row.kv(
                Component.translatable("pwpwarfare.divisions.division"),
                choosing
                        ? Component.translatable("pwpwarfare.divisions.vote.running")
                        : div.isEmpty()
                                ? Component.translatable("pwpwarfare.divisions.none")
                                : com.pigeostudios.pwp.warfare.util.DivisionNames.of(
                                        str(s, "faction"), str(s, "id"), div)));
        if (s.has("fobLimit")) {
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwpwarfare.divisions.fob_limit"),
                    Component.literal(String.valueOf(s.get("fobLimit").getAsInt()))));
            int bonus = s.has("supplyBonus") ? s.get("supplyBonus").getAsInt() : 0;
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwpwarfare.divisions.supply_bonus"),
                    Component.literal(bonus > 0 ? "+" + bonus : "—")));
            int tickets = s.has("startTickets") ? s.get("startTickets").getAsInt() : 0;
            rows.add(InfoBlock.Row.kv(
                    Component.translatable("pwpwarfare.divisions.tickets"),
                    Component.literal(
                            tickets <= 0 || tickets >= com.pwp.api.match.GameModes.UNLIMITED_TICKETS
                                    ? "—"
                                    : String.valueOf(tickets))));
        }
        if (choosing) return rows; // дивизия ещё не выбрана — техники пока нет, и это не «техники нет»
        if (s.has("vehicles")
                && s.get("vehicles").isJsonArray()
                && s.getAsJsonArray("vehicles").size() > 0) {
            rows.add(InfoBlock.Row.text(Component.translatable("pwpwarfare.divisions.vehicles")));
            for (JsonElement e : s.getAsJsonArray("vehicles")) {
                JsonObject v = e.getAsJsonObject();
                rows.add(InfoBlock.Row.kv(
                        Component.literal(str(v, "name")),
                        Component.translatable(
                                "pwpwarfare.divisions.count", v.get("count").getAsInt())));
            }
        } else {
            rows.add(InfoBlock.Row.text(Component.translatable("pwpwarfare.divisions.no_vehicles")));
        }
        return rows;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    @Override
    public void tick() {
        if (vote != null) vote.setVisible(voting());
        if (laidOutFor != version && area != null) layoutBlocks();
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
        com.pwp.coreclient.ui.UINav.back(this);
    }

    @Override
    public Screen navParent() {
        return parent;
    }
}
