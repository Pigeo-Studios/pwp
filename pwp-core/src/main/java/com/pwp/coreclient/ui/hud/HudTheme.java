package com.pwp.coreclient.ui.hud;

import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;

/**
 * Токены HUD матча (этап 2 редизайна HUD) поверх {@link PWPTheme}: общие для всех модов, которые
 * рисуют низ экрана (pwp-movement — хотбар, pwp-limits — HP/броня, pwp-warfare — плашки и
 * контекстный ярус). Размеры — в базовых HUD-единицах (при масштабе HUD 1 = GUI-пиксели);
 * масштаб применяется через {@link HudDraw#begin}. Сам PWPTheme правит владелец core-client.
 */
public final class HudTheme {
    /**
     * Перечитать цвета смысла из {@link PWPTheme} после смены режима цветового зрения ({@code TeamColors.apply}):
     * поля ниже без {@code final} по той же причине, что и в теме.
     */
    public static void refreshPalette() {
        VALUE_DANGER = PWPTheme.Text.DANGER;
        HP_FILL = Colors.SUCCESS_LIGHT;
        HP_LOW = Colors.DANGER;
        REQUEST_ACCEPT = PWPTheme.Meaning.ACCEPT;
        REQUEST_DECLINE = PWPTheme.Meaning.DECLINE;
    }

    private HudTheme() {}

    // ------------------------------------------------------------ подложки (тактическое «стекло»)
    /** Подложка плашки: почти чёрное стекло (альфа умножается на настройку «Фон HUD-плашек»). */
    public static final int PLATE_BG = 0xB0050709;
    /** Верхний 1px блик плашки (как у UIDraw.glass). */
    public static final int PLATE_HIGHLIGHT = 0x14FFFFFF;
    /** Тонкая рамка плашки. */
    public static final int PLATE_BORDER = 0x26FFFFFF;
    /** Акцентная полоска слева у плашки. */
    public static final int PLATE_STRIPE = 2;

    public static final int PAD_X = Spacing.XS;
    public static final int PAD_Y = Spacing.XXS;

    // ------------------------------------------------------------ текст
    public static final int LABEL = PWPTheme.Text.MUTED;
    public static final int VALUE = PWPTheme.Text.HEADING;
    public static int VALUE_DANGER = PWPTheme.Text.DANGER;
    public static final int ACCENT = Colors.ACCENT;

    // ------------------------------------------------------------ полосы
    public static final int BAR_TRACK = 0x99101317;
    public static final int BAR_TICK = 0xCC050709;
    public static final int BAR_BORDER = 0x33FFFFFF;
    /** Хвост «отложенного» урона — светлый, поверх трека. */
    public static final int BAR_TRAIL = 0xCCE8D9C0;

    public static int HP_FILL = Colors.SUCCESS_LIGHT;
    public static int HP_LOW = Colors.DANGER;
    /** Доля HP, ниже которой полоса красная. */
    public static final float HP_LOW_FRACTION = 0.3F;

    public static final int ARMOR_FILL = 0xFF8FA3B8;
    public static final int COOLDOWN_FILL = Colors.ACCENT;

    // ------------------------------------------------------------ хотбар
    public static final int SLOT = 20;
    public static final int SLOT_GAP = Spacing.XXS;
    public static final int SLOTS = 9;
    /** Подъём выбранного слота. */
    public static final int SLOT_LIFT = 3;
    /** Отступ иконки предмета (16px) внутри слота. */
    public static final int SLOT_ITEM_INSET = (SLOT - 16) / 2;

    public static final int SLOT_BG = 0x9905070A;
    public static final int SLOT_BG_SELECTED = 0xCC14100A;
    public static final int SLOT_BORDER = 0x22FFFFFF;
    public static final int SLOT_BORDER_SELECTED = 0x99EBCB35;
    /** Мягкая подсветка выбранного слота (градиент от акцентной полосы вниз). */
    public static final int SLOT_GLOW = 0x40EBCB35;

    public static final int SLOT_NUMBER = 0xB07A7D84;
    public static final int SLOT_NUMBER_SELECTED = 0xFFEBCB35;
    public static final int SLOT_COUNT = PWPTheme.Text.HEADING;
    /** Номер слота рисуется вполовину (мелко, как в Squad). */
    public static final float SLOT_NUMBER_SCALE = 0.5F;

    // ------------------------------------------------------------ HP / броня (низ-лево)
    public static final int VITALS_H = 16;
    public static final int VITALS_HP_BAR_H = 5;
    public static final int VITALS_ARMOR_BAR_H = 3;
    public static final int VITALS_BAR_GAP = 2;
    public static final int VITALS_SEGMENTS = 10;
    /** Кулдаун прыжка: линия по низу плашки. */
    public static final int VITALS_COOLDOWN_H = 1;

    // ------------------------------------------------------------ плашки-значения и контекстный ярус
    public static final int ICON = 8;
    public static final int ICON_GAP = Spacing.XXS;
    public static final int VALUE_PLATE_BAR_H = 1;
    public static final int CONTEXT_W = 170;
    public static final int CONTEXT_H = 20;
    public static final int CONTEXT_BAR_H = 3;

    // ------------------------------------------------------------ кольца у прицела (этап 5)
    /** Трек сегментного кольца (незалитые сегменты). */
    public static final int RING_TRACK = 0x8C101317;
    /** Подложка-тень под штрихом (читается на светлом небе). */
    public static final int RING_SHADOW = 0x66000000;
    /** Толщина штриха кольца и зазор между сегментами по дуге. */
    public static final int RING_THICK = 2;

    public static final int RING_GAP = 2;

    // ------------------------------------------------------------ подсказка действия и карточка запроса (этап 0.7)
    /** Вертикальная жёлтая черта слева у подсказки действия (Squad: «To Build / To Unbuild»). */
    public static final int PROMPT_BAR = Colors.ACCENT;

    public static final int PROMPT_BAR_W = 2;
    /** Квадрат клавиши: сторона, рамка, подложка, текст клавиши. */
    public static final int PROMPT_KEY = 12;

    public static final int PROMPT_KEY_BORDER = 0xE6FFFFFF;
    public static final int PROMPT_KEY_BG = 0x8C000000;
    public static final int PROMPT_KEY_TEXT = PWPTheme.Text.PRIMARY;
    /** Глагол действия и заголовок подсказки (заголовок — над чертой, второстепенный). */
    public static final int PROMPT_VERB = PWPTheme.Text.PRIMARY;

    public static final int PROMPT_TITLE = PWPTheme.Text.SECONDARY;
    public static final int PROMPT_DISABLED = 0x99A8A6A0;
    /** Зазоры: черта → клавиша, клавиша → глагол, между строками. */
    public static final int PROMPT_GAP = 4;

    public static final int PROMPT_ROW_GAP = 3;
    /** Полоса прогресса удержания под строками. */
    public static final int PROMPT_PROGRESS_H = 3;

    public static final int PROMPT_PROGRESS_W = 64;
    public static final int PROMPT_PROGRESS_FILL = Colors.ACCENT;
    public static final int PROMPT_PROGRESS_TRACK = 0x66FFFFFF;
    /** Карточка запроса (Squad: «Request For Vehicle», ✓ Page Up / ✗ Page Down): плотная тёмная плашка. */
    public static final int REQUEST_BG = 0xD91A1916;

    public static final int REQUEST_W = 150;
    public static final int REQUEST_PAD = 4;
    public static final int REQUEST_TITLE = PWPTheme.Text.PRIMARY;
    public static final int REQUEST_SUB = PWPTheme.Text.SECONDARY;
    public static int REQUEST_ACCEPT = PWPTheme.Meaning.ACCEPT;
    public static int REQUEST_DECLINE = PWPTheme.Meaning.DECLINE;

    // ------------------------------------------------------------ фишки и список в HUD (свод, раздел 6)
    /** Фишка с числом 40 × 10 (ФОБ: патроны — красная, стройка — жёлтая). */
    public static final int CHIP_W = 40;

    public static final int CHIP_H = 10;
    public static final int CHIP_AMMO = 0xFFEA553F;
    public static final int CHIP_BUILD = 0xFFF8D227;
    public static final int CHIP_TEXT_DARK = 0xFF14120A;
    public static final int CHIP_TEXT_LIGHT = PWPTheme.Text.PRIMARY;
    /** Подложка HUD-списка: чёрный 0,45 (свод, раздел 5); строка 10. */
    public static final int LIST_BG = 0x73000000;

    public static final int LIST_ROW_H = 10;
    /** Подсказка-срочное (перевязка) — оранжевый #E37520. */
    public static final int URGENT_HINT = 0xFFE37520;

    // ------------------------------------------------------------ инвентарь (этап 6)
    /** Размер иконки предмета в слоте контейнера (ваниль). */
    public static final int INV_ITEM = 16;
    /** Плашка слота выступает на 1px за иконку (как ванильная рамка 18x18). */
    public static final int INV_SLOT_OUTSET = 1;
    /** Рамка слота результата крафта (ванильная «большая» рамка 26x26). */
    public static final int INV_RESULT_OUTSET = 5;
    /** Шапка «Инвентарь» над панелью InventoryScreen (внутри места нет: броня с y=8). */
    public static final int INV_HEADER_H = 14;
    /** Зазор между элементами панели (подпись/разделитель/рамка куклы). */
    public static final int INV_GAP = 2;
    /** Стрелка крафта: длина «наконечника» и толщина древка. */
    public static final int INV_ARROW_HEAD = 3;

    public static final int INV_ARROW_THICK = 2;
    /** Кукла игрока — ванильные параметры InventoryScreen.renderBg: масштаб, подъём взгляда, отступ ног. */
    public static final int INV_DOLL_SCALE = 30;

    public static final int INV_DOLL_EYE = 50;
    public static final int INV_DOLL_FOOT_INSET = 3;

    public static final int INV_SLOT_BG = 0xCC07090C;
    public static final int INV_SLOT_BORDER = 0x2EFFFFFF;
    public static final int INV_SLOT_HIGHLIGHT = 0x0FFFFFFF;
    public static final int INV_RESULT_BORDER = SLOT_BORDER_SELECTED;
    public static final int INV_DOLL_BG = 0x99030405;
    public static final int INV_DOLL_BORDER = PLATE_BORDER;
    public static final int INV_DIVIDER = 0x22FFFFFF;
    public static final int INV_LABEL = PWPTheme.Text.CAPTION;
    public static final int INV_TITLE = PWPTheme.Text.HEADING;
    public static final int INV_ARROW = 0x66C8CBCE;
}
