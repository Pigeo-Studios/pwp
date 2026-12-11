package com.pigeostudios.pwp.warfare.client.gui.ui;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.gui.theme.TeamColors;
import com.pwp.coreclient.ui.color.TeamPalette;
import com.pwp.coreclient.ui.hud.HudTheme;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Токены игрового UI pwp-warfare. Это РАСШИРЕНИЕ {@link PWPTheme} (базовые цвета/отступы — оттуда):
 * здесь только то, что специфично для экранов матча (деплой, тактическая карта, радиалки,
 * редакторы). Сам PWPTheme не трогаем — его параллельно меняет владелец pwp-core-client.
 */
@OnlyIn(Dist.CLIENT)
public final class WTheme {
    private WTheme() {}

    /**
     * Цвета смысла (команды, свои/враги, успех/опасность) перечитываются из {@link PWPTheme}/{@link HudTheme} при смене
     * режима цветового зрения ({@code TeamColors.onChange}, docs/COLORBLIND.md) — поэтому поля ниже без {@code final}.
     * Порядок — как в объявлениях (зависимые после исходных).
     */
    public static void refreshPalette() {
        DEPLOY_SPAWN_RING_OFF = PWPTheme.Text.DANGER;
        DEPLOY_STEP_DONE = Colors.SUCCESS_LIGHT;
        STATUS_OK = Colors.SUCCESS_LIGHT;
        STATUS_BAD = PWPTheme.Text.DANGER;
        TEAM_BLUE = Colors.TEAM_BLUE;
        TEAM_RED = Colors.TEAM_RED;
        TEAM_BLUE_TEXT = Colors.TEAM_BLUE_TEXT;
        TEAM_RED_TEXT = Colors.TEAM_RED_TEXT;
        MARKER_TEAM = Colors.SUCCESS_LIGHT;
        MARKER_ENEMY = PWPTheme.Text.DANGER;
        MAP_FOB_SPACING_BLUE = (TEAM_BLUE & 0x00FFFFFF) | 0x80000000;
        MAP_FOB_SPACING_RED = (TEAM_RED & 0x00FFFFFF) | 0x80000000;
        EDITOR_MAIN_BLUE = Colors.TEAM_BLUE;
        EDITOR_MAIN_RED = Colors.TEAM_RED;
        EDITOR_SELECTED = Colors.SUCCESS_LIGHT;
        HUD_DANGER = HudTheme.VALUE_DANGER;
        HUD_POSITIVE = Colors.SUCCESS_LIGHT;
        HUD_MEDIC = Colors.SUCCESS_LIGHT;
        HUD_TEAM_BLUE = Colors.lerp(TEAM_BLUE, 0xFFFFFFFF, 0.22F);
        HUD_TEAM_RED = Colors.lerp(TEAM_RED, 0xFFFFFFFF, 0.18F);
        CENTER_DRONE_RELOAD = HUD_POSITIVE;
        CENTER_HP_FILL = HudTheme.HP_FILL;
        CENTER_HP_LOW = HudTheme.HP_LOW;
        DEATH_VIGNETTE = Colors.withAlpha(Colors.TEAM_RED_DARK, 0x99);
        DEATH_LINE = Colors.DANGER;
        // карта: в обычном режиме — прежние цвета точек и линий, иначе — метки палитры
        TeamPalette p = TeamColors.palette();
        boolean normal = p.equals(TeamPalette.NORMAL);
        MAP_DOT_FRIENDLY = normal ? 0xFF3399FF : p.friendly();
        MAP_DOT_ENEMY = normal ? 0xFFFF4033 : p.enemy();
        MAP_DOT_SQUAD = normal ? 0xFF00FF00 : p.squad();
        MAP_NICK_SQUAD = normal ? 0xFF55FF55 : p.squad();
        MAP_SQUAD_NUM = normal ? 0xFF5555FF : p.friendly();
        MAP_LINE_SQUAD = normal ? 0xFF44FF44 : p.squad();
        MAP_LINE_ENEMY = normal ? 0xFFFF4444 : p.enemy();
        MAP_LINE_TEAM = normal ? 0xFFFFDD00 : p.command();
        MAP_STRIKE_AIM = normal ? 0xFFFF5544 : p.dangerText();
    }

    // ------------------------------------------------------------ карта: точки игроков и линии (по палитре)
    /** Точка своего бойца (белый кружок красится этим цветом). */
    public static int MAP_DOT_FRIENDLY = 0xFF3399FF;
    /** Точка врага, раскрытого разведкой (при формах — ромб). */
    public static int MAP_DOT_ENEMY = 0xFFFF4033;
    /** Точка бойца своего отряда. */
    public static int MAP_DOT_SQUAD = 0xFF00FF00;
    /** Ник бойца своего отряда и номер своего отряда. */
    public static int MAP_NICK_SQUAD = 0xFF55FF55;
    /** Свой ник вне отряда (жёлтый — «это я»; смысл не командный, палитра не меняет). */
    public static final int MAP_NICK_SELF = 0xFFFFFF55;
    /** Номер чужого отряда своей команды у лидера. */
    public static int MAP_SQUAD_NUM = 0xFF5555FF;
    /** Линии маршрутов: свой отряд / враг / команда (командир, запросы). */
    public static int MAP_LINE_SQUAD = 0xFF44FF44;

    public static int MAP_LINE_ENEMY = 0xFFFF4444;
    public static int MAP_LINE_TEAM = 0xFFFFDD00;
    /** Прицел удара командира (линия CAS). */
    public static int MAP_STRIKE_AIM = 0xFFFF5544;

    // ------------------------------------------------------------ текстуры
    public static final ResourceLocation ICONS = new ResourceLocation("pwpwarfare", "textures/gui/ui/icons.png");
    /** Атлас 256x256: ячейки 32x32 текселя (8x8); экранный размер задаёт вызов, ячейка — плотность. */
    public static final int ICONS_W = 256;

    public static final int ICONS_H = 256;
    public static final int ICON_CELL = 32;

    // ------------------------------------------------------------ общие размеры
    /** Внешнее поле экрана (доля ширины, с пределами). */
    public static final float MARGIN_FRACTION = 0.012F;

    public static final int MARGIN_MIN = Spacing.XS;
    public static final int MARGIN_MAX = Spacing.LG;
    /** Зазор между колонками/панелями. */
    public static final int GAP = Spacing.XS;
    /** Строка списка (игрок, правило), высота поля ввода, малая кнопка. */
    public static final int ROW_H = 12;

    public static final int FIELD_H = 14;
    public static final int SMALL_BUTTON_H = 14;
    /** Иконка в строке/ячейке (кратно 16 — чётко только 16; 8/12 допустимы для мелких меток). */
    public static final int ICON_SMALL = 8;

    public static final int ICON_ROW = 12;
    /** Вкладки верхней полосы: поле слева/справа от подписи и толщина подчёркивания. */
    public static final int TAB_PAD = Spacing.MD;

    public static final int TAB_UNDERLINE = 2;
    /** Тонкая полоса прогресса (таймер деплоя, припасы). */
    public static final int BAR_H = 2;
    /** Ширина полосы прокрутки. */
    public static final int SCROLLBAR_W = 2;
    /** Шаг прокрутки колесом, px. */
    public static final int SCROLL_STEP = 18;
    /** Пустое состояние: максимум строк пояснения. */
    public static final int EMPTY_HINT_LINES = 3;

    // ------------------------------------------------------------ деплой
    public static final float DEPLOY_SQUADS_WEIGHT = 22;
    public static final float DEPLOY_CENTER_WEIGHT = 34;
    public static final float DEPLOY_RIGHT_WEIGHT = 44;
    /** Доля центральной колонки под сетку ролей (остальное — точки спавна). */
    public static final float DEPLOY_ROLES_FRACTION = 0.56F;
    /** Нижняя часть колонки отрядов: строка «создать отряд» + чат. */
    public static final int DEPLOY_CHAT_MIN_H = 48;

    public static final float DEPLOY_CHAT_FRACTION = 0.34F;
    public static final int ROLE_CELL_MIN = 30;
    public static final int ROLE_CELL_MAX = 46;
    public static final int ROLE_COLS_MAX = 6;
    public static final int SPAWN_CARD_H = 30;
    public static final int SPAWN_CARD_H_LARGE = 36;
    /** Строки снаряжения: подпись слота, плашка предмета, альтернатива. */
    public static final int SLOT_LABEL_H = 10;

    public static final int SLOT_BAR_H = 20;
    public static final int SLOT_ALT_H = 16;
    public static final int SLOT_GAP = 3;
    public static final int ITEM_SIZE = 16;
    /** Кнопка деплоя: ширина (доля и пределы). */
    public static final float DEPLOY_BUTTON_FRACTION = 0.2F;

    public static final int DEPLOY_BUTTON_MIN_W = 96;
    public static final int DEPLOY_BUTTON_MAX_W = 180;
    /** Флаг фракции 64x36 в шапке. */
    public static final int FLAG_W = 24;

    public static final int FLAG_H = 14;
    /** Портрет: масштаб модели игрока (доля меньшей стороны и пределы). */
    public static final int PORTRAIT_SCALE_MIN = 40;

    public static final int PORTRAIT_SCALE_MAX = 120;

    // ------------------------------------------------------------ деплой «как в Squad» (с 17.11.2026)
    /** Колонки вкладки деплоя: отряды | карта + точки | роли + снаряжение. */
    public static final float DEPLOY_SQ_SQUADS_WEIGHT = 20;

    public static final float DEPLOY_SQ_MAP_WEIGHT = 44;
    public static final float DEPLOY_SQ_RIGHT_WEIGHT = 36;
    /** Доля колонки карты под список точек спавна (под картой). */
    public static final float DEPLOY_SQ_SPAWNS_FRACTION = 0.27F;
    /** Доля правой колонки под сетку ролей (остальное — снаряжение + кукла). */
    public static final float DEPLOY_SQ_ROLES_FRACTION = 0.48F;
    /** Крупная кнопка деплоя справа внизу. */
    public static final float DEPLOY_CTA_FRACTION = 0.24F;

    public static final int DEPLOY_CTA_MIN_W = 130;
    public static final int DEPLOY_CTA_MAX_W = 240;
    /** Ширина контента деплоя, с которой есть колонка отрядов с чатом (иначе — две колонки). */
    public static final int DEPLOY_WIDE_MIN_W = 560;
    /** Ширина ячейки шага внизу деплоя, меньше которой показывается только текущий шаг. */
    public static final int DEPLOY_STEP_CELL_MIN_W = 110;
    /** Высота центральной колонки, с которой под картой есть список точек спавна. */
    public static final int DEPLOY_SPAWNS_MIN_CENTER_H = 170;
    /** Высота правой колонки, с которой под ролями есть панель снаряжения. */
    public static final int DEPLOY_LOADOUT_MIN_RIGHT_H = 180;
    /** Ширина низа правой колонки, с которой рядом со снаряжением есть кукла. */
    public static final int DEPLOY_PORTRAIT_MIN_W = 150;
    /** Точки спавна на карте деплоя: радиус кольца, выбранной, зона клика (px). */
    public static final int DEPLOY_SPAWN_RING_R = 8;

    public static final int DEPLOY_SPAWN_RING_SEL_R = 11;
    public static final int DEPLOY_SPAWN_HIT_R = 15;
    /** Период пульса кольца выбранной точки, мс. */
    public static final long DEPLOY_SPAWN_PULSE_MS = 1400;
    /** Кольцо точки: обычная / под курсором / выбранная / недоступная. */
    public static final int DEPLOY_SPAWN_RING = Colors.multiplyAlpha(PWPTheme.Text.HEADING, 0.55F);

    public static final int DEPLOY_SPAWN_RING_HOVER = PWPTheme.Text.HEADING;
    public static final int DEPLOY_SPAWN_RING_SELECTED = Colors.ACCENT;
    public static int DEPLOY_SPAWN_RING_OFF = PWPTheme.Text.DANGER;
    /** Зум карты деплоя: минимум (блоков/px) и запас отдаления сверх «вся карта». */
    public static final double DEPLOY_MAP_MIN_BPP = 0.25;

    public static final double DEPLOY_MAP_FIT_SLACK = 1.5;
    /** Кукла: начальный поворот (градусы) и чувствительность перетаскивания (градусов на px). */
    public static final float PORTRAIT_DEFAULT_YAW = 25F;

    public static final float PORTRAIT_DRAG_DEG_PER_PX = 1.4F;
    /** Шаги потока деплоя внизу: кружок номера шага. */
    public static final int DEPLOY_STEP_DOT = 10;

    public static int DEPLOY_STEP_DONE = Colors.SUCCESS_LIGHT;
    public static final int DEPLOY_STEP_TODO = Colors.WARNING;
    public static final int DEPLOY_STEP_IDLE = PWPTheme.Text.MUTED;

    // ------------------------------------------------------------ цвета
    public static int STATUS_OK = Colors.SUCCESS_LIGHT;
    public static final int STATUS_WARN = Colors.WARNING;
    /** Плашка стейджинга/голосового канала (ClientStaging): верх — ниже тикетов. */
    public static final int STAGING_BAR_Y = 28;

    public static int STATUS_BAD = PWPTheme.Text.DANGER;
    public static int TEAM_BLUE = Colors.TEAM_BLUE;
    public static int TEAM_RED = Colors.TEAM_RED;
    /** Цвет команды для текста на тёмной панели (подписи колонок экрана команды, табло) — светлее заливки. */
    public static int TEAM_BLUE_TEXT = Colors.TEAM_BLUE_TEXT;

    public static int TEAM_RED_TEXT = Colors.TEAM_RED_TEXT;
    /** Подложка «ячейки-слота» (иконка в квадрате, поле ввода). */
    public static final int WELL = 0x80050709;

    public static final int WELL_BORDER = 0x26FFFFFF;
    /** Затемнение недоступного элемента поверх него. */
    public static final int DISABLED_VEIL = 0x66000000;
    /** Подложка «пилюли» статуса (цвет статуса с этой альфой). */
    public static final int PILL_ALPHA = 0x33;
    /** Ряд-«зебра» в списках. */
    public static final int ROW_STRIPE = 0x0AFFFFFF;

    public static final int ROW_HOVER = 0x14FFFFFF;
    public static final int SCROLL_TRACK = 0x1AFFFFFF;
    public static final int SCROLL_THUMB = Colors.ACCENT_DIM;
    /** Цвет «чужой» (вражеской) строки игрока. */
    public static final int ENEMY_TEXT = 0xFFD2A0A0;

    public static final int ALLY_TEXT = Styles.Control.TEXT;
    /** Полоса таймера деплоя. */
    public static final int TIMER_TRACK = Styles.Loader.TRACK;

    public static final int TIMER_FILL = Colors.ACCENT;

    // ------------------------------------------------------------ радиалки
    /** Внешний радиус: доля меньшей стороны экрана с пределами. */
    public static final float RADIAL_OUTER_FRACTION = 0.3F;

    public static final int RADIAL_OUTER_MIN = 64;
    public static final int RADIAL_OUTER_MAX = 150;
    /** Внутренний радиус = внешний × доля. */
    public static final float RADIAL_INNER_RATIO = 0.38F;
    /** Мёртвая зона в центре (px), как у прежних радиалок. */
    public static final int RADIAL_DEADZONE = 10;
    /** Зазор между секторами (градусы), рост наведённого сектора, толщина акцентной кромки. */
    public static final double RADIAL_GAP_DEG = 1.5;

    public static final int RADIAL_GROW = 4;
    public static final int RADIAL_EDGE = 2;
    public static final int RADIAL_CENTER_INSET = 3;
    /** Ширина кольца, с которой иконки пунктов рисуются 24px. */
    public static final int RADIAL_BIG_ICON_MIN = 52;

    // ---- радиальное меню 2 «как Squad» (этап 0.6; диаметры — PWPTheme.Styles.Radial.DIAMETER_H/INNER_DIAMETER_H)
    /** Наименьший внешний радиус (тесное окно) и поле до края экрана. */
    public static final int RADIAL2_OUTER_MIN = 56;

    public static final int RADIAL2_EDGE = Spacing.SM;
    /** Значок в секторе: крупный при толщине кольца не меньше {@link #RADIAL2_BIG_RING}. */
    public static final int RADIAL2_ICON = 16;

    public static final int RADIAL2_ICON_BIG = 24;
    public static final int RADIAL2_BIG_RING = 32;
    /** Белое кольцо по внутреннему краю: толщина и разрыв на границе секторов (градусы). */
    public static final int RADIAL2_RING_W = 2;

    public static final double RADIAL2_RING_GAP_DEG = 3.0;
    /** Подсказка сбоку: ширина, зазор от кольца, строк описания. */
    public static final int RADIAL2_HINT_W = 150;

    public static final int RADIAL2_HINT_GAP = Spacing.MD;
    public static final int RADIAL2_HINT_LINES = 6;
    /** Строк подписи в центре. */
    public static final int RADIAL2_CENTER_LINES = 3;
    /** Бейдж «папка» на значке подуровня: ширина/высота. */
    public static final int RADIAL2_FOLDER_W = 7;

    public static final int RADIAL2_FOLDER_H = 5;
    /** Кнопка «назад» на диске: угол на внутреннем кольце (слева сверху), радиус круга и размер стрелки. */
    public static final double RADIAL2_BACK_DEG = -45.0;

    public static final int RADIAL2_BACK_R = 8;
    public static final int RADIAL2_BACK_ICON = 12;

    public static final int RADIAL_SCRIM_TOP = 0x5005070A;
    public static final int RADIAL_SCRIM_BOTTOM = 0x8005070A;
    public static final int RADIAL_RING_SHADOW = 0x66000000;
    /** Цвета категорий тактических маркеров/приказов. */
    /** Толщина полосы прогресса удержания пункта радиалки (запуск мотора). */
    public static final int RADIAL_HOLD_W = 3;

    public static int MARKER_TEAM = Colors.SUCCESS_LIGHT;

    public static int MARKER_ENEMY = PWPTheme.Text.DANGER;
    public static final int MARKER_SQUAD = 0xFFE8D25A;
    /**
     * Приказы: цвет — чей приказ, тип — форма значка (вариант A макетов меток 03.12). Прежняя тёплая гамма на тип
     * сливалась: атака почти совпадала с Bravo, при дальтонизме лидер и Bravo были одним цветом. Совпадает с
     * {@code tools/generate_map_icons.py} (значки marker_*), линия и дальномер — в тон. Радиалка Y и карта.
     */
    public static final int ORDER_SQUAD = 0xFFF2D24E;

    public static final int ORDER_MOVE = ORDER_SQUAD;
    public static final int ORDER_ATTACK = ORDER_SQUAD;
    public static final int ORDER_DEFEND = ORDER_SQUAD;
    public static final int ORDER_BUILD = ORDER_SQUAD;
    /** Приказы звеньев Bravo/Charlie — цвет значков marker_*_bravo/_charlie (линия и дистанция в тон). */
    public static final int ORDER_BRAVO = 0xFFFF7AB6;

    public static final int ORDER_CHARLIE = 0xFFA68CFF;

    /**
     * Зона своего артналёта на карте и прицел командира — оранжевый «огонь своих» (красный на карте — враг). Тот же
     * цвет у прицела, чтобы выбранная зона и идущий удар читались одной вещью.
     */
    public static final int MAP_ART_ZONE = 0xFFFFAA33;
    /** Штриховка зоны удара: прозрачность (старший байт) и шаг линий, GUI px. */
    public static final int MAP_ART_HATCH_ALPHA = 0x40000000;

    public static final int MAP_ART_HATCH_STEP = 5;
    /** Ралли чужого отряда на карте — приглушено, своё — полной яркостью. */
    public static final float MAP_RALLY_OTHER_ALPHA = 0.55F;
    /** Толщина контура зон и колец карты, GUI px (1 физический пиксель при GUI 3 не виден на рельефе). */
    public static final float MAP_ZONE_LINE = 1.5F;
    /** Кольцо «здесь строят» ФОБа (радиус постройки). */
    public static final int MAP_FOB_BUILD_RING = 0x99FFFFFF;
    /** Кольцо «другой ФОБ ближе нельзя» — цвет команды ФОБа, полупрозрачный. */
    public static int MAP_FOB_SPACING_BLUE = (TEAM_BLUE & 0x00FFFFFF) | 0x80000000;

    public static int MAP_FOB_SPACING_RED = (TEAM_RED & 0x00FFFFFF) | 0x80000000;

    // ------------------------------------------------------------ тактическая карта
    public static final int MAP_BG = 0xFF101411;
    public static final int MAP_BG_NOISE = 0x40FFFFFF;
    /** Сетка: квадраты 300 (сплошные) и 100 (пунктир, появляется при приближении). */
    public static final int MAP_GRID_MAJOR = 0x38FFFFFF;

    public static final int MAP_GRID_MINOR = 0x1CFFFFFF;
    public static final double MAP_SUBGRID_MAX_BPP = 2.2;
    public static final double MAP_SUBGRID_FADE = 0.4;
    public static final int MAP_DASH = 2;
    /** Вне играбельной зоны: маска, цвет у самого края, ширина градиентной полосы. */
    public static final int MAP_OUT_MASK = 0xC8050608;

    public static final int MAP_OUT_EDGE = 0x5A050608;
    public static final int MAP_EDGE_BAND = 14;
    /** Линия границы зоны: свечение, линия, бегущий пунктир (длина штриха и период шага). */
    public static final int MAP_BORDER_GLOW = 0x55EBCB35;

    public static final int MAP_BORDER_LINE = 0xCCEBCB35;
    public static final int MAP_BORDER_DASH_COLOR = 0xFFF0C070;
    public static final int MAP_BORDER_DASH = 6;
    public static final long MAP_BORDER_DASH_MS = 120L;
    /** Подписи сетки и плашки HUD карты. */
    public static final int MAP_LABEL_BG = 0xB0060809;

    public static final int MAP_LABEL_BORDER = 0x26FFFFFF;
    public static final int MAP_LABEL_TEXT = 0xFFE2E4E6;
    /**
     * Нейтральная точка на карте — тёмная плашка с белым флажком (светло-серое полотно читалось как пустой белый
     * прямоугольник): фон, светлая полоса сверху, флажок.
     */
    public static final int MAP_FLAG_NEUTRAL = 0xFF3A3E44;

    public static final int MAP_FLAG_NEUTRAL_TOP = 0xFF5C6168;
    public static final int MAP_FLAG_NEUTRAL_ICON = 0xFFF0F0F0;
    /** Рамка любого флага точки. */
    public static final int MAP_FLAG_BORDER = 0xFF1C1E21;
    /** Площадка техники без машины на карте (этап 16b): размер значка и тусклость. */
    public static final int MAP_PAD_ICON = 10;

    public static final int MAP_PAD_TINT = 0x99FFFFFF;
    /** Закреплённая за отрядом техника / резерв слота (как в Squad): кольцо вокруг силуэта и бейдж номера отряда. */
    public static final int MAP_CLAIM_RING = 0xFFF2C14E;

    public static final int MAP_CLAIM_RING_MINE = 0xFF7CD67C;
    public static final int MAP_CLAIM_BACKDROP = 0x99060809;
    public static final float MAP_CLAIM_BADGE_SCALE = 0.75F;
    /** Карта грузится (MapLayers.placeholder/loading): тёмно-зелёный топо-фон, шум, шиммер, полоса. */
    public static final int MAP_LOADING_BG = 0xFF17221B;

    public static final int MAP_LOADING_NOISE = 0x30A8C8A0;
    public static final int MAP_LOADING_SHIMMER = 0x18E8F4E0;
    public static final int MAP_LOADING_SHIMMER_MIN_W = 40;
    public static final long MAP_LOADING_SHIMMER_MS = 1800L;
    public static final int MAP_LOADING_BAR = 0xFFEBCB35;
    public static final int MAP_LOADING_BAR_TRACK = 0x66000000;
    /** Место под колонку подписей строк слева (плашка координат не наезжает). */
    public static final int MAP_LABEL_COL_W = 18;
    /** Шкала масштаба: целевой диапазон длины, px. */
    public static final int MAP_SCALE_MIN_PX = 24;

    public static final int MAP_SCALE_MAX_PX = 110;
    /** Внутренняя тень по верхнему/нижнему краю карты. */
    public static final int MAP_INNER_SHADE = 18;

    public static final int MAP_INNER_SHADE_COLOR = 0x50000000;
    /** Экран карты (M): ширины боковых панелей (доля и пределы). */
    public static final float MAP_LEFT_FRACTION = 0.2F;

    public static final float MAP_RIGHT_FRACTION = 0.17F;
    public static final int MAP_SIDE_MIN_W = 96;
    public static final int MAP_LEFT_MAX_W = 220;
    public static final int MAP_RIGHT_MAX_W = 190;
    /** Сетка тактических маркеров. */
    public static final float MARKER_PANEL_FRACTION = 0.6F;

    public static final int MARKER_PANEL_MIN_W = 200;
    public static final int MARKER_PANEL_MAX_W = 460;
    public static final int MARKER_CARD_MIN_W = 72;
    public static final int MARKER_CARD_H = 56;
    public static final int MARKER_COLS_MAX = 5;

    // ------------------------------------------------------------ сетки карточек
    public static final int CARD_MIN_W = 92;
    public static final int CARD_MAX_W = 130;
    public static final int CARD_H = 64;
    public static final int CARD_COLS_MAX = 5;
    public static final int CARD_PANEL_MIN_W = 200;
    public static final int CARD_PANEL_MAX_W = 660;
    /** Высота области под заглушку «пусто/загрузка». */
    public static final int CARD_EMPTY_H = 80;
    /** Кнопка-действие в углу карточки. */
    public static final int CARD_ACTION = 12;

    // ------------------------------------------------------------ отряды
    public static final int SQUAD_ROW_H = 14;
    /** Цвета звеньев (Браво/Чарли) в списке отряда. */
    public static final int FT_BRAVO_LEAD = Colors.INFO;

    public static final int FT_BRAVO = 0xFFAAD4AA;
    public static final int FT_CHARLIE_LEAD = Colors.TEXT_ACCENT;
    public static final int FT_CHARLIE = 0xFF88BBFF;
    /** Тултип легенды техники: максимум строк таймеров. */
    public static final int LEGEND_TIMER_LINES = 8;
    /** Объекты карты: кольцо захвата, линия порядка точек, материалы FOB. */
    public static final int MAP_OBJECTIVE_R = 11;

    public static final int MAP_RING_W = 2;
    public static final int MAP_RING_TRACK = 0x66000000;
    public static final int MAP_RING_NEUTRAL = 0xFFB0B4B8;
    public static final int MAP_LATTICE = 0x80E2E4E6;
    public static final int MAP_MATS_TEXT = 0xFFFFAA00;
    /** Контекстное меню карты (маркеры/пути). */
    public static final int CTX_BG = 0xE00A0C10;

    public static final int CTX_CMD = 0xFFFFCC00;
    /** Слот предпросмотра кита (16 + рамка). */
    public static final int PREVIEW_SLOT = 18;
    /** Редкость скинов (как в прежнем списке скинов). */
    public static final int RARITY_COMMON = 0xFF6A6D73;

    public static final int RARITY_UNCOMMON = 0xFF3D6FA5;
    public static final int RARITY_RARE = 0xFF7A4A8A;
    public static final int RARITY_EPIC = 0xFFEBCB35;
    public static final int RARITY_LEGENDARY = 0xFFA53D3D;
    public static final int RARITY_MYTHIC = 0xFFFFD700;

    // ------------------------------------------------------------ контейнерные экраны (редактор кита, спавнер)
    /**
     * Размеры панелей контейнеров. Слоты ставит меню в координатах относительно угла панели —
     * менять размер можно, но геометрия меню (KitEditorMenu/VehicleSpawnerMenu) должна влезать.
     */
    public static final int KIT_EDITOR_W = 256;

    public static final int KIT_EDITOR_H = 286;
    public static final int SPAWNER_W = 196;
    public static final int SPAWNER_H = 245;
    /** Шапка контейнерного экрана (над первыми полями). */
    public static final int CONTAINER_HEADER_H = 16;
    /** Подложка слота: 16 + рамка 1px. */
    public static final int SLOT_WELL = 18;
    /** Метка категории над слотом кита. */
    public static final int SLOT_TAG_H = 8;

    public static final int SLOT_TAG_BG = 0xC0060809;
    /** Цвета категорий слотов кита: основное, вторичка, граната, спец, рюкзак. */
    public static final int KIT_TAG_PRIMARY = Colors.ACCENT;

    public static final int KIT_TAG_SECONDARY = Colors.INFO;
    public static final int KIT_TAG_THROWABLE = Colors.WARNING;
    public static final int KIT_TAG_SPECIAL = 0xFFFF8800;
    public static final int KIT_TAG_BACKPACK = PWPTheme.Text.MUTED;
    /** Пометки слота кита поверх предмета: пополнение (СКМ) и сохранение NBT (Shift+СКМ). */
    public static final int KIT_RESUPPLY_VEIL = 0x6000FF40;

    public static final int KIT_SAVE_NBT_VEIL = 0x6000C8FF;
    public static final int KIT_LEGEND_SWATCH = 6;
    /** Узкое числовое поле (лимиты кита). */
    public static final int NUMBER_FIELD_W = 24;
    /** Кнопки «−/+» и поворота у числового поля спавнера. */
    public static final int STEP_BUTTON_W = 14;

    // ------------------------------------------------------------ скины кита по слотам
    public static final int SKIN_SELECT_MAX_W = 560;

    public static final int SKIN_SELECT_MAX_H = 360;
    /** Доля ширины под колонку слотов (остальное — категории и скины выбранного слота). */
    public static final float SKIN_SLOTS_FRACTION = 0.42F;

    public static final int SKIN_SLOT_ROW_H = 22;
    /** Минимальная ширина плитки слота, при которой слоты идут в две колонки. */
    public static final int SKIN_SLOT_MIN_W = 96;

    public static final int SKIN_CAT_H = 16;
    public static final int SKIN_ROW_H = 16;

    // ---- редактор карты (этап 3): контуры в мире и на карте ----
    public static int EDITOR_MAIN_BLUE = Colors.TEAM_BLUE;
    public static int EDITOR_MAIN_RED = Colors.TEAM_RED;
    public static final int EDITOR_POINT = Colors.ACCENT;
    public static int EDITOR_SELECTED = Colors.SUCCESS_LIGHT;
    public static final int EDITOR_BORDER = 0xFFE2E4E6;
    public static final int EDITOR_HIGHLIGHT = 0xFFF0C070;
    public static final int EDITOR_CHAIN = 0xCCF0C070;
    /** Заливка зоны на карте — цвет объекта с этой прозрачностью. */
    public static final float EDITOR_FILL_ALPHA = 0.18F;
    /** Ширина колонок экрана редактора (список / свойства). */
    public static final int EDITOR_LIST_W = 150;

    public static final int EDITOR_SIDE_W = 170;
    /** Радиус «попадания» по маркеру на карте, px. */
    public static final int EDITOR_HIT_R = 6;
    /** Маркер спавна/слота на карте, px. */
    public static final int EDITOR_MARK = 3;
    /** Высота контуров в мире вокруг игрока (блоки вниз/вверх) — зоны часто от -64 до 320. */
    public static final int EDITOR_WORLD_BELOW = 6;

    public static final int EDITOR_WORLD_ABOVE = 24;
    /** «Показать где» в мире — сколько мс светится столб. */
    public static final long EDITOR_HIGHLIGHT_MS = 15_000L;
    // ------------------------------------------------------------ HUD матча (кит WHud поверх HudTheme core-client)
    // Масштаб HUD — настройка CoreUiSettings.HUD_SCALE (Hud.zones()); общие токены — HudTheme.
    public static final int HUD_PLATE_BG = HudTheme.PLATE_BG;

    public static final int HUD_PLATE_BORDER = HudTheme.PLATE_BORDER;
    public static final int HUD_PLATE_STRIPE = HudTheme.PLATE_STRIPE;
    public static final int HUD_PLATE_PAD_X = HudTheme.PAD_X;
    public static final int HUD_PLATE_PAD_Y = HudTheme.PAD_Y;
    public static final int HUD_LABEL = HudTheme.LABEL;
    public static final int HUD_VALUE = HudTheme.VALUE;
    public static final int HUD_BAR_TRACK = HudTheme.BAR_TRACK;
    public static final int HUD_BAR_FILL = Colors.ACCENT;
    public static final int HUD_BAR_TICK = HudTheme.BAR_TICK;
    public static final int HUD_BAR_BORDER = HudTheme.BAR_BORDER;
    /** Обводка текста поверх мира (компас, подписи у прицела). */
    public static final int HUD_TEXT_OUTLINE = 0xFF000000;
    /** Иконка в счётчике/плашке HUD и зазор до текста. */
    public static final int HUD_ICON = HudTheme.ICON;

    public static final int HUD_ICON_GAP = HudTheme.ICON_GAP;
    /** Значение «опасно» (0 патронов, пустой грузовик, вражеская постройка). */
    public static int HUD_DANGER = HudTheme.VALUE_DANGER;
    /** «Идёт загрузка/пополнение» (грузовик у снабжения). */
    public static int HUD_POSITIVE = Colors.SUCCESS_LIGHT;
    /** Пациент: «вас лечат». */
    public static int HUD_MEDIC = Colors.SUCCESS_LIGHT;

    // ------------------------------------------------------------ HUD верх (этап 3: client/hud/TopHud)
    // Размеры — базовые HUD-единицы внутри HudZones.topBand()/top() (масштаб HUD применяет HudDraw.begin).
    /** Цвета команд на HUD: светлее токенов меню — читаются поверх мира. */
    public static int HUD_TEAM_BLUE = Colors.lerp(TEAM_BLUE, 0xFFFFFFFF, 0.22F);

    public static int HUD_TEAM_RED = Colors.lerp(TEAM_RED, 0xFFFFFFFF, 0.18F);
    public static final int HUD_TEAM_NEUTRAL = HudTheme.LABEL;
    /** Подкраска половин полосы захвата (BLUE слева, RED справа). */
    public static final float HUD_TEAM_TINT = 0.28F;

    /** Лента компаса: ширина, высота, видимый сектор (градусы). */
    public static final int TOP_COMPASS_W = 200;

    public static final int TOP_COMPASS_H = 24;
    public static final float TOP_COMPASS_RANGE = 90F;
    /** Подложка ленты режется на столько вертикальных полос с фейдом к краям. */
    public static final int TOP_COMPASS_SLICES = 20;

    public static final int TOP_COMPASS_BG = 0x9A050709;
    public static final int TOP_COMPASS_LINE = 0x40FFFFFF;
    public static final int TOP_TICK = 0xE6E8E9EB;
    public static final int TOP_TICK_MINOR = 0x8CE8E9EB;
    public static final int TOP_TICK_MAJOR_H = 5;
    public static final int TOP_TICK_MINOR_H = 2;
    /** Подписи: Y строки, масштаб чисел градусов (стороны света — в полный размер). */
    public static final int TOP_LABEL_Y = 6;

    public static final float TOP_NUMBER_SCALE = 0.6667F;
    public static final int TOP_CARDINAL = Colors.ACCENT;
    public static final int TOP_NUMBER = 0xD0B8BCC2;
    /** Метки на ленте (точки, приказы, пинги, ноки): Y и размер иконки. */
    public static final int TOP_MARK_Y = 15;

    public static final int TOP_MARK = 9;
    public static final int TOP_MARK_SMALL = 7;
    /** Центральный маркер (треугольник сверху) и плашка азимута под ним. */
    public static final int TOP_CENTER = Colors.ACCENT;

    public static final int TOP_CENTER_TRI = 3;
    public static final int TOP_BEARING_W = 24;
    public static final int TOP_BEARING_H = 11;
    public static final int TOP_BEARING_Y = 3;
    /** Зазор между лентой компаса и полосой тикетов. */
    public static final int TOP_ROW_GAP = 2;

    /** Полоса тикетов: плашка команды (флаг + число), таймер матча между ними. */
    public static final int TOP_TICKET_W = 46;

    public static final int TOP_TIMER_W = 40;
    public static final int TOP_SCORE_H = 13;
    public static final int TOP_SCORE_GAP = 2;
    public static final int TOP_FLAG_W = 12;
    public static final int TOP_FLAG_H = 7;
    /** Плавное изменение числа тикетов (доля пути за кадр при 60 FPS) и скачок без анимации. */
    public static final float TOP_TICKET_RATE = 0.12F;

    public static final int TOP_TICKET_SNAP = 300;
    /** Мигание числа при «кровотечении» тикетов. */
    public static final long TOP_BLEED_PULSE_MS = 900L;

    /** Стек верх-центра: таймер Invasion, точка захвата, баннер события. */
    public static final int TOP_PHASE_W = 150;

    public static final int TOP_POINT_W = 180;
    public static final int TOP_POINT_H = 24;
    public static final int TOP_POINT_BAR_H = 4;
    public static final int TOP_POINT_CHEVRONS = 3;
    public static final int TOP_POINT_CHEVRON_STEP = 4;
    public static final int TOP_BANNER_W = 210;
    public static final int TOP_BANNER_H = 22;
    public static final int TOP_BANNER_BAR_H = 2;
    /** Баннер: держится duration + HOLD, затем гаснет за FADE. */
    public static final long TOP_BANNER_HOLD_MS = 2000L;

    public static final long TOP_BANNER_FADE_MS = 1000L;
    /** Мигание метки нока на компасе. */
    public static final long TOP_BLINK_MS = 1200L;

    // ------------------------------------------------------------ HUD боковые стеки (этап 4: client/hud/SideHud)
    // Размеры — базовые HUD-единицы внутри HudZones.left()/right() (масштаб HUD применяет HudDraw.begin).
    /** Ёмкость списков панелей (голосующие, раненые, говорящие); лишние строки — «+N». */
    public static final int SIDE_MAX_ROWS = 48;
    /** Ширина панелей голосований и арты (не шире колонки). */
    public static final int SIDE_PANEL_W = 165;
    /** Ширина списка раненых у медика. */
    public static final int SIDE_LIST_W = 130;
    /** Максимальная ширина плашки говорящего. */
    public static final int SIDE_VOICE_W = 130;
    /** Зазор между строками панели и между плашками голоса. */
    public static final int SIDE_LINE_GAP = 1;

    public static final int SIDE_VOICE_GAP = 1;
    /** Полоса прогресса панели (голоса, окно ответа на арту). */
    public static final int SIDE_BAR_H = 3;
    /** Деления полосы голосования — по голосу, пока голосующих не больше. */
    public static final int SIDE_BAR_MAX_SEGMENTS = 12;
    /** Метка голоса (квадрат) и точка команды. */
    public static final int SIDE_VOTE_MARK = 5;
    /** Порог голосования за командира: 50% голосов лидеров отрядов (как в правиле). */
    public static final float SIDE_CMD_PASS = 0.5F;
    /** Окно ответа на запрос арты, тики (полоса = остаток; прежнее значение HUD). */
    public static final int SIDE_ART_WINDOW_TICKS = com.pigeostudios.pwp.warfare.match.SupportRequests.LIFE_TICKS;
    /** Раненые дальше — не в списке медика (блоки). */
    public static final int SIDE_MEDIC_RANGE = 100;
    /** Говорящий пропадает, если пакета голоса нет дольше (мс). */
    public static final long SIDE_VOICE_TIMEOUT_MS = 1000L;
    /** Выезд панелей: доля пути за кадр при 60 FPS (реальное время); порог «доехала». */
    public static final float SIDE_SLIDE_RATE = 0.18F;

    public static final float SIDE_SLIDE_EPS = 0.001F;
    /** «Эквалайзер» говорящего: столбики, период, сдвиг фазы столбика и строки. */
    public static final int SIDE_EQ_BARS = 3;

    public static final long SIDE_EQ_PERIOD_MS = 520L;
    public static final long SIDE_EQ_PHASE_MS = 170L;
    public static final long SIDE_EQ_ROW_MS = 90L;
    /** Плашка-тревога (кровотечение): добавка к высоте плашки, иконка, сила и период пульса. */
    public static final int SIDE_ALERT_EXTRA_H = 6;

    public static final int SIDE_ALERT_ICON = 12;
    public static final float SIDE_ALERT_PULSE = 0.18F;
    public static final long SIDE_ALERT_PULSE_MS = 1200L;

    // ------------------------------------------------------------ HUD центр (этап 5: client/hud/CenterHud,
    // pwp-medicine)
    // Базовые HUD-единицы от центра экрана (масштаб HUD применяет HudDraw.begin); радиусы ≤ HudZones.CROSSHAIR / 2.
    /** Кольцо канала дрона: внешний радиус и число сегментов (было 12 точек на r=21). */
    public static final int CENTER_DRONE_R = 21;

    public static final int CENTER_DRONE_SEGMENTS = 16;
    /** Лопасти дрона (только установка): три по 120°, оборот за 90 тиков мира (4.5 с, как раньше). */
    public static final int CENTER_BLADES = 3;

    public static final float CENTER_BLADE_SPIN_TICKS = 90F;
    /** Лопасть — от радиуса INNER на длину LEN, ширина W; кончик-акцент длиной TIP, ширина TIP_W. */
    public static final int CENTER_BLADE_INNER = 5;

    public static final int CENTER_BLADE_LEN = 10;
    public static final int CENTER_BLADE_W = 4;
    public static final int CENTER_BLADE_TIP = 3;
    public static final int CENTER_BLADE_TIP_W = 2;
    public static final int CENTER_BLADE = Colors.multiplyAlpha(PWPTheme.Text.HEADING, 0.8F);
    public static final int CENTER_BLADE_SHADOW = HudTheme.RING_SHADOW;
    /** Акцент канала: установка — фирменный, перезарядка мавика — «пополнение». */
    public static final int CENTER_DRONE_DEPLOY = Colors.ACCENT;

    public static int CENTER_DRONE_RELOAD = HUD_POSITIVE;
    /** Маркер над дроном: квадрат-плашка SIZE с ядром CORE, плашка секунд справа через GAP. */
    public static final int CENTER_MARKER = 9;

    public static final int CENTER_MARKER_CORE = 5;
    public static final int CENTER_MARKER_GAP = 3;
    /** Рамка маркера — цвет канала с этой прозрачностью (ядро — полный цвет). */
    public static final float CENTER_MARKER_FRAME = 0.6F;
    /** Высота маркера над точкой дрона (блоки): на высоте корпуса, а не на земле (как раньше). */
    public static final double CENTER_MARKER_LIFT = 1.3;
    /** Кольцо HP цели (медик с аптечкой): радиус, сегменты как у полосы HP, иконка в центре. */
    public static final int CENTER_HP_R = 17;

    public static final int CENTER_HP_SEGMENTS = HudTheme.VITALS_SEGMENTS;
    public static final int CENTER_HP_ICON = 16;
    /** Плашка значения справа от кольца (зазор от внешнего края кольца). */
    public static final int CENTER_VALUE_GAP = 4;
    /** HP цели: цвет полосы выше/ниже порога, как у своей полосы HP. */
    public static int CENTER_HP_FILL = HudTheme.HP_FILL;

    public static int CENTER_HP_LOW = HudTheme.HP_LOW;
    public static final float CENTER_HP_LOW_FRACTION = HudTheme.HP_LOW_FRACTION;

    // ------------------------------------------------------------ экран смерти (WarfareDeathScreen)
    /** Затемнение под заголовком (мир за экраном не виден — как раньше, чёрный). */
    public static final int DEATH_BG = PWPTheme.Colors.BACKGROUND;

    /** Виньетка — почти чёрно-красная и мягкая (UI_STYLE раздел 1): заголовок белый, а не красный по красному. */
    public static int DEATH_VIGNETTE = Colors.withAlpha(Colors.TEAM_RED_DARK, 0x99);
    /** Доля полуосей экрана, внутри которой виньетка прозрачна. */
    public static final float DEATH_VIGNETTE_CLEAR = 0.35F;
    /** Дымка поверх размытого мира (без блюра — {@link #DEATH_BG}). */
    public static final int DEATH_BG_BLURRED = Colors.withAlpha(PWPTheme.Colors.BACKGROUND, 0x99);

    /**
     * Заголовок «ВЫ МЕРТВЫ» — белый (было красным по красной виньетке — нечитаемо, галерея 01.12); красная — только линия
     * под ним. Причина смерти — в деплое (решение владельца №6), здесь её нет.
     */
    public static final int DEATH_TITLE = PWPTheme.Text.PRIMARY;

    public static int DEATH_LINE = Colors.DANGER;
    public static final int DEATH_SUB = PWPTheme.Text.MUTED;
    /** Заголовок — роль «событие» (UIType), прежний масштаб оставлен для совместимости. */
    public static final int DEATH_TITLE_SCALE = 2;
    /** Акцентная линия под заголовком: ширина и толщина. */
    public static final int DEATH_LINE_W = 120;

    public static final int DEATH_LINE_H = 2;
    /** Экран сокращён (решение владельца №6): 0,7 с заголовок, 0,5 с фейд, затем меню деплоя с причиной смерти. */
    public static final long DEATH_HOLD_MS = 700L;

    public static final long DEATH_FADE_MS = 500L;

    // ------------------------------------------------------------ табло Tab «как Squad» (ScoreboardOverlay, шаблон Д)
    /** Затемнение мира под табло вместо сплошной панели (F_0655_tab_scoreboard.jpg). */
    public static final int SCOREBOARD_SCRIM = 0xB3050505;
    /** Полоса команды: непрозрачность цвета команды у левого края (к правому гаснет до 0x26). */
    public static final int SCOREBOARD_BAND_ALPHA = 0xCC;
    /** Подложка строки основателя в креативе (тлеющий уголь). */
    public static final int SCOREBOARD_FOUNDER_BG = 0x2AD8180E;
    /** Дополнительный шаг после строки со значками второй строкой (нашивка/титул под ником). */
    public static final int SCOREBOARD_BADGE_STEP = 4;

    // ------------------------------------------------------------ места в технике у HUD SBW (низ-лево, рисует SBW)
    /** Оценка высоты блока мест SBW для подъёма чата: строка, лишние строки (полосы скорости), поле, предел мест. */
    public static final int SBW_SEATS_ROW_H = 9;

    public static final int SBW_SEATS_EXTRA_ROWS = 2;
    public static final int SBW_SEATS_PAD = 8;
    public static final int SBW_SEATS_MAX_ROWS = 10;

    // ------------------------------------------------------------ итоги матча (VictoryScreen — для перехода на токены)
    /**
     * Строка степени при поражении («Почётное поражение») — светлая, на тёмно-красной ленте. В VictoryScreen сейчас
     * литерал 0xFFD08A7A (красное по красному, галерея 01.12); файл правит другая сессия — перевести на этот токен.
     */
    public static final int VICTORY_LOSE_DEGREE = 0xFFF2D6CE;
    /** Лента и подсветка поражения (сейчас литерал LOSE_COLOR в VictoryScreen). */
    public static final int VICTORY_LOSE_BAND = 0xFF5A1D17;
    /** Превью тест-стенда: цикл (заголовок → фейд → пауза), деплой не открывается. */
    public static final long DEATH_PREVIEW_CYCLE_MS = 3500L;
}
