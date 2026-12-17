package com.pigeostudios.pwp.warfare.client.hud;

import com.pigeostudios.pwp.warfare.client.ClientData;
import com.pigeostudios.pwp.warfare.client.gui.SquadUIHelper;
import com.pigeostudios.pwp.warfare.client.gui.deploy.DeployData;
import com.pigeostudios.pwp.warfare.client.gui.ui.WHud;
import com.pigeostudios.pwp.warfare.client.gui.ui.WTheme;
import com.pigeostudios.pwp.warfare.client.gui.ui.WarfareIcon;
import com.pigeostudios.pwp.warfare.hud.SquadListOrder;
import com.pigeostudios.pwp.warfare.world.WarfareWorldData;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.UIAudit;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.hud.Hud;
import com.pwp.coreclient.ui.hud.HudDraw;
import com.pwp.coreclient.ui.hud.HudPrompt;
import com.pwp.coreclient.ui.hud.HudTheme;
import com.pwp.coreclient.ui.hud.HudZones;
import com.pwp.coreclient.ui.hud.SquadListLayout;
import com.pwp.coreclient.ui.layout.LayoutAudit;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Список отряда низ-лево «как в Squad» (UI-32, этап 1.1; кадр {@code A_0450_squad_list_zoom.jpg}): номер и имя отряда
 * зелёным, бойцы по звеньям с цветной чертой слева, значок роли, ник, справа — ранен / говорит. Подложка 0,45 чёрного без
 * рамки. Геометрия — {@link SquadListLayout} (pwp-logic, тест на окнах и GUI 2/3/4), порядок бойцов — {@link
 * SquadListOrder}.
 *
 * <p>Данные — {@link Model} (в матче наполняет {@link #fromClient}, в галерее — фикстура); сеть не трогает. Данные
 * у клиента уже есть: отряды ({@code clientSquads}), киты бойцов ({@code playerKits}), ноки ({@code DOWNED_PLAYERS}),
 * голос ({@code SQUAD_SPEAKERS}/{@code RADIO_SPEAKERS}) — новых пакетов нет.
 */
@OnlyIn(Dist.CLIENT)
public final class SquadListHud {
    private static final String K = "gui.pwpwarfare.hudv2.squad.";
    private static final ResourceLocation VOICE_ICON =
            new ResourceLocation("pwpwarfare", "textures/gui/voice_icon.png");
    private static final ResourceLocation VOICE_ICON_RADIO =
            new ResourceLocation("pwpwarfare", "textures/gui/voice_icon_radio.png");
    /** Подложка списка: 35 % чёрного. */
    private static final int LIST_BG = 0x59000000;
    /** Строк в модели не больше (отряд PWP до 9, запас на битые данные). */
    public static final int MAX_ROWS = 12;

    /** Состояние бойца справа в строке. */
    public static final int STATE_NONE = 0;

    public static final int STATE_DOWNED = 1;
    public static final int STATE_TALKING = 2;
    public static final int STATE_RADIO = 3;

    /** Строка бойца. Переиспользуется. */
    public static final class Row {
        public String name = "";
        public SquadListOrder.Group group = SquadListOrder.Group.SQUAD;
        public boolean lead;
        public boolean self;
        public String kit = "";
        public int state;
    }

    /** Данные списка на кадр. */
    public static final class Model {
        public boolean shown;
        public int number;
        public String squadName = "";
        public final Row[] rows = new Row[MAX_ROWS];
        public int count;

        public Model() {
            for (int i = 0; i < rows.length; i++) rows[i] = new Row();
        }

        public Row add() {
            if (count >= rows.length) return null;
            Row r = rows[count++];
            r.name = "";
            r.group = SquadListOrder.Group.SQUAD;
            r.lead = false;
            r.self = false;
            r.kit = "";
            r.state = STATE_NONE;
            return r;
        }
    }

    // ------------------------------------------------------------ кэш порядка (пересчёт только при смене состава)
    private static int orderSignature;
    private static List<SquadListOrder.Entry> order = List.of();

    // ------------------------------------------------------------ наполнение не чаще раза в тик (50 мс)
    /** Модель наполняется заново не чаще, чем раз в столько мс (тик клиента): голос и нок — с точностью до тика. */
    private static final long FILL_MS = 50;

    private static Model filledModel;
    /** Мир и игрок прошлого наполнения — по identityHashCode: ссылку на старый мир после выхода не держим. */
    private static int filledLevel;

    private static int filledPlayer;
    private static long filledAt;
    /** Ники нокнутых в прорисовке — на одно наполнение (одна проходка вместо поиска по игрокам на каждую строку). */
    private static final java.util.Set<String> DOWNED_NAMES = new java.util.HashSet<>();

    /**
     * Заполнить модель из данных клиента для {@code mc.player}. Вызывается каждый кадр, наполняет не чаще раза в тик:
     * та же модель, тот же мир и игрок и меньше {@link #FILL_MS} — остаётся прошлое наполнение. Смена мира (выход с
     * сервера, переброс) или игрока — наполнение сразу.
     */
    public static void fromClient(Model m, Minecraft mc) {
        long nowMs = net.minecraft.Util.getMillis();
        int level = System.identityHashCode(mc.level), player = System.identityHashCode(mc.player);
        if (m == filledModel
                && level == filledLevel
                && player == filledPlayer
                && nowMs - filledAt < FILL_MS
                && nowMs >= filledAt) return;
        filledModel = m;
        filledLevel = level;
        filledPlayer = player;
        filledAt = nowMs;
        fill(m, mc);
    }

    private static void fill(Model m, Minecraft mc) {
        m.shown = false;
        m.count = 0;
        Player me = mc.player;
        if (me == null || mc.level == null || me.isSpectator()) return;
        String myName = me.getScoreboardName();
        WarfareWorldData.Squad sq = ClientData.mySquad(myName);
        if (sq == null || sq.members.isEmpty()) return;
        int sig = 31
                        * (31
                                        * (31 * (31 * String.valueOf(sq.leader).hashCode() + sq.members.hashCode())
                                                + sq.bravoMembers.hashCode())
                                + sq.charlieMembers.hashCode())
                + 31 * java.util.Objects.hashCode(sq.bravoLeader)
                + java.util.Objects.hashCode(sq.charlieLeader)
                + myName.hashCode();
        if (sig != orderSignature || order.isEmpty()) {
            orderSignature = sig;
            order = SquadListOrder.order(
                    sq.leader,
                    sq.members,
                    sq.bravoLeader,
                    sq.bravoMembers,
                    sq.charlieLeader,
                    sq.charlieMembers,
                    myName);
        }
        m.shown = true;
        m.number = SquadUIHelper.displayNumber(sq);
        m.squadName = sq.name == null ? "" : sq.name;
        long now = System.currentTimeMillis();
        DOWNED_NAMES.clear();
        for (Integer id : ClientData.DOWNED_PLAYERS) {
            if (mc.level.getEntity(id) instanceof Player p) DOWNED_NAMES.add(p.getScoreboardName());
        }
        for (SquadListOrder.Entry e : order) {
            Row r = m.add();
            if (r == null) break;
            r.name = e.name();
            r.group = e.group();
            r.lead = e.lead();
            r.self = e.self();
            String kit = ClientData.playerKits.get(e.name());
            r.kit = kit == null ? "" : kit;
            r.state = state(e.name(), now);
        }
        DOWNED_NAMES.clear();
    }

    private static int state(String name, long now) {
        if (DOWNED_NAMES.contains(name)) return STATE_DOWNED;
        Long radio = ClientData.RADIO_SPEAKERS.get(name);
        if (radio != null && now - radio <= WTheme.SIDE_VOICE_TIMEOUT_MS) return STATE_RADIO;
        Long squad = ClientData.SQUAD_SPEAKERS.get(name);
        if (squad != null && now - squad <= WTheme.SIDE_VOICE_TIMEOUT_MS) return STATE_TALKING;
        return STATE_NONE;
    }

    // ================================================================ отрисовка

    private final WHud.Fit[] nameFit = new WHud.Fit[MAX_ROWS];
    private final WHud.Fit headFit = new WHud.Fit();
    private final WHud.Fmt moreFmt = new WHud.Fmt(K + "more");
    private static final Component HIDE = Component.translatable(K + "hide");
    private static final Map<String, ResourceLocation> KIT_ICONS = new HashMap<>();
    private static final ResourceLocation NO_ICON = new ResourceLocation("pwpwarfare", "textures/gui/none.png");

    /** Верх списка в прошлом кадре (GUI) или {@code Integer.MIN_VALUE} — список не рисовался (для позиции чата). */
    private static int lastTop = Integer.MIN_VALUE;

    public SquadListHud() {
        for (int i = 0; i < nameFit.length; i++) nameFit[i] = new WHud.Fit();
    }

    /** Верх списка прошлого кадра (GUI) или {@code Integer.MIN_VALUE}. */
    public static int lastTop() {
        return lastTop;
    }

    /**
     * Нарисовать список. {@code hintKey} — имя клавиши скрытия (null — не назначена, подсказки нет).
     *
     * @return прямоугольник панели (нулевой — не нарисован)
     */
    public Rect render(GuiGraphics g, Font font, HudZones z, Model m, Component hintKey) {
        if (!m.shown || m.count == 0) {
            lastTop = Integer.MIN_VALUE;
            return Rect.of(0, 0, 0, 0);
        }
        HudZones.Stack left = z.left();
        int occupied = left.isEmpty() ? Integer.MIN_VALUE : left.edge();
        HudZones.Stack bl = z.bottomLeftStack();
        int blTop = bl.isEmpty() ? z.bottomLeft().bottom() : bl.edge();
        // в технике SBW слева внизу свой HUD (места, скорость, полосы) — список отряда над ним (HudZones.sbwVehicleHud)
        int foreign = Minecraft.getInstance().player != null
                        && Minecraft.getInstance().player.getVehicle()
                                instanceof com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity v
                ? z.sbwVehicleHud(v.getMaxPassengers()).y()
                : Integer.MAX_VALUE;
        String title = title(m);
        // на больших окнах список крупнее (строка ≈ 2,1 % высоты, как у Squad); не влез крупным — масштаб HUD
        float ls = SquadListLayout.listScale(
                z.height(),
                z.scale(),
                Minecraft.getInstance().getWindow().getGuiScale(),
                z.leftColumn().w());
        SquadListLayout.Result r =
                SquadListLayout.inZones(z, occupied, blTop, m.count, hintKey != null, 1, ls, foreign);
        if (ls != z.scale() && (!r.shown() || r.hidden() > 0)) {
            SquadListLayout.Result base =
                    SquadListLayout.inZones(z, occupied, blTop, m.count, hintKey != null, 1, z.scale(), foreign);
            if (base.shown() && (!r.shown() || base.visible() > r.visible())) {
                r = base;
                ls = z.scale();
            }
        }
        // длинное имя отряда — перенос во вторую строку шапки (свод, раздел 24 п. 3.1), а не «BACKCAP DEFEN…»
        List<String> titleLines = titleLines(font, title, SquadListLayout.headerTextWidth(r.baseW()));
        if (r.shown() && titleLines.size() > 1) {
            SquadListLayout.Result two =
                    SquadListLayout.inZones(z, occupied, blTop, m.count, hintKey != null, 2, ls, foreign);
            if (two.shown()) {
                r = two;
                titleLines = titleLines(font, title, SquadListLayout.headerTextWidth(r.baseW()));
            } else titleLines = List.of(headFit.of(font, title, SquadListLayout.headerTextWidth(r.baseW())));
        }
        if (!r.shown()) {
            lastTop = Integer.MIN_VALUE;
            return Rect.of(0, 0, 0, 0);
        }
        lastTop = r.panel().y();
        Rect p = r.panel();
        float s = r.scale();
        if (UIAudit.ON) UIAudit.box(g, LayoutAudit.Kind.CONTAINER, p.x(), p.y(), p.w(), p.h());
        // подложка ≈ 35 % чёрного (Squad A_0450_hud: сквозь неё виден пол; было 45 %), настройка «Фон HUD-плашек»
        // ослабляет её не ниже 80 % — список читается на любом фоне
        g.fill(p.x(), p.y(), p.right(), p.bottom(), UIDraw.fade(LIST_BG, Math.max(0.8F, Hud.plateOpacity())));
        int bw = r.baseW();
        int pad = SquadListLayout.PAD;

        // шапка: номер в зелёном квадрате со срезанными углами и имя отряда капсом
        HudDraw.begin(g, r.header().x(), r.header().y(), s);
        int badge = 9;
        int green = PWPTheme.Meaning.SQUAD_OWN;
        g.fill(pad + 1, 0, pad + badge - 1, badge, green);
        g.fill(pad, 1, pad + badge, badge - 1, green);
        if (m.number != numValue || font != numFont) {
            numValue = m.number;
            numFont = font;
            numText = Integer.toString(m.number);
            numWidth = font.width(numText);
        }
        HudDraw.text(g, font, numText, pad + (badge - numWidth + 1) / 2, 1, 0xFF0B0B0B, false);
        int tx = SquadListLayout.HEADER_TEXT_X;
        for (int li = 0; li < titleLines.size(); li++)
            HudDraw.text(g, font, titleLines.get(li), tx, 1 + li * SquadListLayout.HEADER_LINE, green, true);
        HudDraw.end(g);

        // бойцы
        int nameX = pad + SquadListLayout.STRIPE + 2 + SquadListLayout.ICON + SquadListLayout.ROW_GAP;
        int ty = (SquadListLayout.ROW_H - font.lineHeight) / 2 + 1;
        for (int i = 0; i < r.visible(); i++) {
            Row row = m.rows[i];
            Rect rr = r.row(i);
            HudDraw.begin(g, rr.x(), rr.y(), s);
            g.fill(pad, 0, pad + SquadListLayout.STRIPE, SquadListLayout.ROW_H, stripe(row.group));
            ResourceLocation icon = kitIcon(row.kit);
            int ix = pad + SquadListLayout.STRIPE + 2;
            int iy = (SquadListLayout.ROW_H - SquadListLayout.ICON) / 2;
            if (icon != null) HudDraw.icon(g, icon, 0, 0, 1, 1, 1, ix, iy, SquadListLayout.ICON, 0xFFFFFFFF);
            else if (!row.kit.isEmpty() && !"Unassigned".equals(row.kit))
                // файла значка у кита нет — общий силуэт бойца (роль есть, строка не пустая слева, как у Squad)
                WHud.icon(g, WarfareIcon.PERSON, ix, iy, SquadListLayout.ICON, PWPTheme.Text.BODY);
            int color = row.state == STATE_DOWNED
                    ? WTheme.HUD_DANGER
                    : row.self ? PWPTheme.Colors.TEXT_ACCENT : PWPTheme.Text.BODY;
            HudDraw.text(g, font, nameFit[i].of(font, row.name, r.nameW()), nameX, ty, color, true);
            int sx = bw - pad - SquadListLayout.STATE;
            int sy = (SquadListLayout.ROW_H - SquadListLayout.STATE) / 2;
            switch (row.state) {
                case STATE_DOWNED -> WHud.icon(g, WarfareIcon.PLUS, sx, sy, SquadListLayout.STATE, WTheme.HUD_DANGER);
                case STATE_TALKING -> HudDraw.icon(
                        g, VOICE_ICON, 0, 0, 1, 1, 1, sx, sy, SquadListLayout.STATE, PWPTheme.Meaning.SQUAD_OWN);
                case STATE_RADIO -> HudDraw.icon(
                        g, VOICE_ICON_RADIO, 0, 0, 1, 1, 1, sx, sy, SquadListLayout.STATE, PWPTheme.Colors.ACCENT);
                default -> {}
            }
            HudDraw.end(g);
        }
        if (r.hidden() > 0) {
            HudDraw.begin(g, r.more().x(), r.more().y(), s);
            moreFmt.of(r.hidden());
            HudDraw.text(g, font, moreFmt.string(), nameX, ty, PWPTheme.Text.MUTED, true);
            HudDraw.end(g);
        }
        if (r.hint().h() > 0 && hintKey != null) {
            HudDraw.begin(g, r.hint().x(), r.hint().y(), s);
            int kw = HudPrompt.key(g, font, pad, 1, hintKey, true, 1F);
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, HIDE, bw - pad - kw - HudTheme.PROMPT_GAP - pad),
                    pad + kw + HudTheme.PROMPT_GAP,
                    1 + (HudTheme.PROMPT_KEY - font.lineHeight) / 2 + 1,
                    PWPTheme.Text.MUTED,
                    true);
            HudDraw.end(g);
        }
        return p;
    }

    private String titleKey = "";
    private int titleWidth = -1;
    private List<String> titleCache = List.of();

    // кэш шапки: строка имени отряда (перевод «без имени» и капс) и номер с шириной — пересборка при смене входа
    private String titleSrc;
    private int titleNumber;
    private String titleLang;
    private String titleText = "";
    private int numValue = Integer.MIN_VALUE;
    private Font numFont;
    private String numText = "";
    private int numWidth;

    /** Имя отряда для шапки: перевод и капс — только при смене имени, номера или языка. */
    private String title(Model m) {
        String lang = Minecraft.getInstance().getLanguageManager().getSelected();
        if (!m.squadName.equals(titleSrc) || m.number != titleNumber || !lang.equals(titleLang)) {
            titleSrc = m.squadName;
            titleNumber = m.number;
            titleLang = lang;
            titleText = m.squadName.isEmpty()
                    ? Component.translatable(K + "unnamed", m.number).getString()
                    : m.squadName.toUpperCase(java.util.Locale.ROOT);
        }
        return titleText;
    }

    /** Имя отряда в шапку: одна строка, не влезло — две по словам (вторая — с «…», только если не влезло и так). */
    private List<String> titleLines(Font font, String title, int width) {
        if (!title.equals(titleKey) || width != titleWidth) {
            titleKey = title;
            titleWidth = width;
            titleCache = font.width(title) <= width
                    ? List.of(title)
                    : com.pwp.coreclient.ui.layout.TextFit.wrap(title, width, 2, font::width);
            if (titleCache.isEmpty()) titleCache = List.of(title);
        }
        return titleCache;
    }

    private static int stripe(SquadListOrder.Group g) {
        return switch (g) {
            case BRAVO -> PWPTheme.Meaning.FIRETEAM_B;
            case CHARLIE -> PWPTheme.Meaning.FIRETEAM_C;
            default -> PWPTheme.Meaning.SQUAD_OWN;
        };
    }

    /** Значок роли: файл кита (как в K, {@code DeployData.kitIconFileName}); нет файла — без значка. */
    static ResourceLocation kitIcon(String kit) {
        if (kit == null || kit.isEmpty() || "Unassigned".equals(kit)) return null;
        ResourceLocation rl = KIT_ICONS.computeIfAbsent(kit, k -> {
            ResourceLocation r = ResourceLocation.tryBuild(
                    "pwpwarfare", "textures/gui/kits/" + DeployData.kitIconFileName(k) + ".png");
            if (r == null) return NO_ICON;
            return Minecraft.getInstance().getResourceManager().getResource(r).isPresent() ? r : NO_ICON;
        });
        return rl == NO_ICON ? null : rl;
    }
}
