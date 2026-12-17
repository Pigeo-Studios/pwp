package com.pwp.coreclient.gui.theme;

import com.pwp.coreclient.ui.color.TeamPalette;

public class PWPTheme {
    private static final org.slf4j.Logger PWP_LOG = org.slf4j.LoggerFactory.getLogger(PWPTheme.class);

    /**
     * Цвета смысла (команды, свои/враги, успех/опасность) — не константы: их ставит режим цветового зрения
     * ({@link TeamColors#apply}, docs/COLORBLIND.md). Поля без {@code final} читаются при каждом кадре; писать в них
     * можно только отсюда. Значения по умолчанию — {@link TeamPalette#NORMAL}, прежние цвета темы.
     */
    static void applyPalette(TeamPalette p) {
        Colors.TEAM_BLUE = p.teamBlue();
        Colors.TEAM_BLUE_DIM = Colors.withAlpha(p.teamBlue(), 0x55);
        Colors.TEAM_BLUE_DARK = p.teamBlueDark();
        Colors.TEAM_BLUE_TEXT = p.teamBlueText();
        Colors.TEAM_RED = p.teamRed();
        Colors.TEAM_RED_DIM = Colors.withAlpha(p.teamRed(), 0x55);
        Colors.TEAM_RED_DARK = p.teamRedDark();
        Colors.TEAM_RED_TEXT = p.teamRedText();
        Colors.SUCCESS = p.success();
        Colors.SUCCESS_DIM = Colors.withAlpha(p.success(), 0x55);
        Colors.SUCCESS_LIGHT = p.successLight();
        Colors.DANGER = p.danger();
        Colors.DANGER_DIM = Colors.withAlpha(p.danger(), 0x55);
        Text.DANGER = p.dangerText();
        Meaning.SQUAD_OWN = p.squad();
        Meaning.TEAM = p.teamBlue();
        Meaning.TEAM_TEXT = p.teamBlueText();
        Meaning.ENEMY = p.teamRed();
        Meaning.ENEMY_TEXT = p.teamRedText();
        Meaning.FORBIDDEN = p.danger();
        Meaning.ORDER = p.squad();
        Meaning.ACCEPT = p.successLight();
        Meaning.DECLINE = p.dangerText();
        Styles.Progress.FILL_HEALTH = p.success();
        Styles.Progress.FILL_TICKET_BLUE = p.teamBlue();
        Styles.Progress.FILL_TICKET_RED = p.teamRed();
    }

    // ============================================================
    //  ЦВЕТА
    // ============================================================

    public static class Colors {

        // ============================================================
        //  Dark Ember — минималистичная тёмная тема с приглушённым
        //  оранжевым акцентом в стиле "теневой обводки"
        // ============================================================

        // --- Фоны ---
        public static final int BACKGROUND = 0xFF0D0C0B; // Самый тёмный (основной фон)
        public static final int BACKGROUND_DIM = 0xCC080706; // Затемнение/оверлей
        public static final int BACKGROUND_GRADIENT_START = 0xFF0A0908;
        public static final int BACKGROUND_GRADIENT_END = 0xFF11100E;

        public static final int SURFACE = 0xD92B2925; // Карточки / панели
        public static final int SURFACE_LIGHT = 0xE63A3733; // При наведении
        public static final int SURFACE_DIM = 0x662B2925; // Полупрозрачная
        public static final int SURFACE_TOP = 0xCC1F1E1B; // Верхняя панель/хедер

        // --- Акцент "теневая обводка" (приглушённый оранжевый) ---
        public static final int ACCENT = 0xFFEBCB35; // Основной оранжевый
        public static final int ACCENT_DIM = 0xFFB89A26; // Тёмный (для обводок)
        public static final int ACCENT_GLOW = 0x18EBCB35; // Очень прозрачное свечение
        public static final int ACCENT_BORDER = 0xFF8A7620; // Тень-граница
        public static final int ACCENT_SHADOW = 0xFF3F3610; // Глубокая тень
        public static final int ACCENT_SOFT = 0xFFD4B52F; // Мягкий

        // --- Команды (приглушённые) ---
        public static int TEAM_BLUE = TeamPalette.NORMAL.teamBlue();
        public static int TEAM_BLUE_DIM = Colors.withAlpha(TEAM_BLUE, 0x55);
        public static int TEAM_BLUE_DARK = TeamPalette.NORMAL.teamBlueDark();
        public static int TEAM_RED = TeamPalette.NORMAL.teamRed();
        public static int TEAM_RED_DIM = Colors.withAlpha(TEAM_RED, 0x55);
        public static int TEAM_RED_DARK = TeamPalette.NORMAL.teamRedDark();
        /**
         * Цвет команды для ТЕКСТА на тёмной панели (подписи колонок, названия сторон): заливки остаются {@link
         * #TEAM_BLUE}/{@link #TEAM_RED}, а мелкий текст тех же тонов на тёмном не читался (галерея 01.12:
         * vote_faction, team_select). У Squad текст своей команды тоже светлее заливки.
         */
        public static int TEAM_BLUE_TEXT = TeamPalette.NORMAL.teamBlueText();

        public static int TEAM_RED_TEXT = TeamPalette.NORMAL.teamRedText();
        /** Тинт картинки «как есть» (флаги, значки режимов): белый без прозрачности. */
        public static final int IMAGE_TINT = 0xFFFFFFFF;

        // --- Состояния (приглушённые) ---
        public static int SUCCESS = TeamPalette.NORMAL.success(); // Зелёный
        public static int SUCCESS_DIM = Colors.withAlpha(SUCCESS, 0x55);
        public static int SUCCESS_LIGHT = TeamPalette.NORMAL.successLight();
        public static final int WARNING = 0xFFEBCB35; // Акцент (золото Squad)
        public static int DANGER = TeamPalette.NORMAL.danger(); // Красный
        public static int DANGER_DIM = Colors.withAlpha(DANGER, 0x55);
        public static final int INFO = 0xFF2E87C1; // Синий

        // --- Текст ---
        public static final int TEXT_PRIMARY = 0xFFF5F5F0; // Мягкий светло-серый
        public static final int TEXT_SECONDARY = 0xFFA8A6A0; // Серый
        public static final int TEXT_DIM = 0xFF6B6965; // Тёмно-серый (неактив)
        public static final int TEXT_ACCENT = 0xFFEBCB35; // Акцент (важные цифры)

        // --- Границы ---
        public static final int BORDER = 0x26FFFFFF; // Едва заметная
        public static final int BORDER_LIGHT = 0x40FFFFFF; // Светлая
        public static final int BORDER_ACCENT = 0xFF8A7620; // Оранжевая тень-граница
        public static final int BORDER_FOCUS = 0xFFEBCB35; // Оранжевый фокус

        // --- Редкость предметов (приглушённая) ---
        public static final int RARITY_COMMON = 0xFF6A6D73;
        public static final int RARITY_RARE = 0xFF2E87C1;
        public static final int RARITY_EPIC = 0xFF7A4A8A;
        public static final int RARITY_LEGENDARY = 0xFFEBCB35;
        public static final int RARITY_MYTHIC = 0xFFA23124;
        /** Ступени контракта клана и приказов: бронза, серебро, золото. */
        public static final int TIER_BRONZE = 0xFFC0803F;

        public static final int TIER_SILVER = 0xFFC8CDD2;
        public static final int TIER_GOLD = 0xFFFFC83D;

        // --- Градиенты ---
        public static final int GRADIENT_BG_START = BACKGROUND_GRADIENT_START;
        public static final int GRADIENT_BG_END = BACKGROUND_GRADIENT_END;
        public static final int GRADIENT_ACCENT_START = 0xFFEBCB35;
        public static final int GRADIENT_ACCENT_END = 0xFF8A7620;

        private Colors() {}

        public static int alpha(int argb) {
            return (argb >>> 24) & 0xFF;
        }

        public static int red(int argb) {
            return (argb >>> 16) & 0xFF;
        }

        public static int green(int argb) {
            return (argb >>> 8) & 0xFF;
        }

        public static int blue(int argb) {
            return argb & 0xFF;
        }

        public static int argb(int a, int r, int g, int b) {
            return ((a & 0xFF) << 24) | ((r & 0xFF) << 16) | ((g & 0xFF) << 8) | (b & 0xFF);
        }

        public static int withAlpha(int color, int alpha) {
            return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
        }

        public static int multiplyAlpha(int color, float factor) {
            int a = alpha(color);
            int newA = Math.max(0, Math.min(255, Math.round(a * factor)));
            return (newA << 24) | (color & 0x00FFFFFF);
        }

        public static int lerp(int from, int to, float t) {
            if (t <= 0) return from;
            if (t >= 1) return to;
            int a = (int) (alpha(from) + (alpha(to) - alpha(from)) * t);
            int r = (int) (red(from) + (red(to) - red(from)) * t);
            int g = (int) (green(from) + (green(to) - green(from)) * t);
            int b = (int) (blue(from) + (blue(to) - blue(from)) * t);
            return argb(a, r, g, b);
        }
    }

    // ============================================================
    //  ШРИФТЫ
    // ============================================================

    public static class Fonts {

        public static final int SIZE_TINY = 8;
        public static final int SIZE_SMALL = 10;
        public static final int SIZE_NORMAL = 12;
        public static final int SIZE_MEDIUM = 14;
        public static final int SIZE_LARGE = 16;
        public static final int SIZE_XLARGE = 20;
        public static final int SIZE_HUGE = 24;
        public static final int SIZE_TITLE = 32;

        /**
         * Шрифт заголовков/HUD — ванильный mc.font. TTF-шрифт Inter 9px (удалён 27.11.2026: битый путь в
         * font/display.json давал ошибку загрузки ресурсов) в игре нечитаем; в проде его и раньше никто не видел: старый код искал
         * {@code Minecraft.fontManager} рефлексией по mojmap-имени, в SRG поля нет —
         * всегда срабатывал фолбэк на mc.font, а исключение каждый кадр забивало лог
         * (инцидент 16.11.2026). Точка оставлена, чтобы 350 вызовов не трогать.
         */
        public static net.minecraft.client.gui.Font display() {
            return net.minecraft.client.Minecraft.getInstance().font;
        }

        private Fonts() {}
    }

    // ============================================================
    //  РАЗМЕРЫ И ОТСТУПЫ
    // ============================================================

    public static class Spacing {

        public static final int XXS = 2;
        public static final int XS = 4;
        public static final int SM = 8;
        public static final int MD = 12;
        public static final int LG = 16;
        public static final int XL = 24;
        public static final int XXL = 32;
        public static final int HUGE = 48;

        // Скругление углов
        public static final int RADIUS_NONE = 0;
        public static final int RADIUS_SMALL = 3;
        public static final int RADIUS_MEDIUM = 6;
        public static final int RADIUS_ROUND = 999;

        // Размеры компонентов
        public static final int BUTTON_HEIGHT = 24;
        public static final int BUTTON_WIDTH = 120;
        public static final int BUTTON_SMALL_HEIGHT = 18;
        public static final int BUTTON_TAB_HEIGHT = 22;
        public static final int ICON_SIZE = 16;
        public static final int ICON_SIZE_MED = 24;
        public static final int ICON_SIZE_LG = 32;
        public static final int AVATAR_SIZE = 32;
        public static final int ITEM_PREVIEW = 80;
        public static final int SCROLLBAR_WIDTH = 5;
        public static final int PANEL_PADDING = 12;
        public static final int CARD_PADDING = 10;
        public static final int SECTION_GAP = 24;
        public static final int ELEMENT_GAP = 6;
        public static final int GRID_GAP = 8;

        public static final int TOGGLE_WIDTH = 36;
        public static final int TOGGLE_HEIGHT = 16;
        /** Ползунок настроек: толщина трека и размер ручки. */
        public static final int SLIDER_TRACK_H = 3;

        public static final int SLIDER_KNOB_W = 6;
        public static final int SLIDER_KNOB_H = 12;
        /** Тумблер настроек (компактный): ширина/высота. */
        public static final int SWITCH_W = 26;

        public static final int SWITCH_H = 12;
        /** Ширина стрелки у выбора «‹ значение ›». */
        public static final int CHOICE_ARROW_W = 12;
        /** Экран настроек интерфейса: ряд, колонки и пределы. */
        public static final int SETTING_ROW_H = 20;

        public static final int SETTING_ROW_H_COMPACT = 16;
        public static final int SETTING_CONTROL_MIN_W = 80;
        public static final int SETTING_CONTROL_MAX_W = 190;
        public static final int SETTING_VALUE_W = 40;
        public static final int SETTING_LABEL_MIN_W = 60;
        public static final int SETTING_CAT_MIN_W = 80;
        public static final int SETTING_CAT_MAX_W = 160;
        public static final int SETTINGS_MAX_W = 680;
        /** Подсказки «что дальше» (hints.Hints): макс. ширина плашки и отступ сверху (ниже верхних полос). */
        public static final int HINT_MAX_W = 200;

        public static final int HINT_TOP = 34;
        /** Экран «Как играть»: ширина колонки клавиш и высота карточки цикла матча. */
        public static final int HOWTO_KEYS_W = 230;

        public static final int HOWTO_CARD_H = 52;
        public static final int SETTING_ACTION_MAX_W = 150;

        // --- Редизайн 2026-11 (тактический стиль: строгая сетка, 1px линии) ---
        /** Тонкая линия обводки/разделителя. */
        public static final int HAIRLINE = 1;
        /** Акцентная полоса у активного элемента (hover / selected). */
        public static final int ACCENT_BAR = 2;

        public static final int ACCENT_BAR_SELECTED = 3;
        /** Сдвиг контента нажатой кнопки вниз. */
        public static final int PRESS_SHIFT = 1;
        /** Высота шапки стеклянной панели (COMPACT / обычная). */
        public static final int PANEL_HEADER_COMPACT = 18;

        public static final int PANEL_HEADER = 20;
        /** Поле экрана: доля ширины, пределы. */
        public static final float SCREEN_MARGIN_FRACTION = 0.06F;

        public static final int SCREEN_MARGIN_MIN = 12;
        public static final int SCREEN_MARGIN_MAX = 96;
        /** Колонка главного меню: доля ширины экрана, пределы. */
        public static final float MENU_WIDTH_FRACTION = 0.26F;

        public static final int MENU_WIDTH_MIN = 150;
        public static final int MENU_WIDTH_MAX = 300;
        /** Кнопки меню по плотности (COMPACT / NORMAL / LARGE). */
        public static final int MENU_PRIMARY_H_COMPACT = 22;

        public static final int MENU_PRIMARY_H = 30;
        public static final int MENU_PRIMARY_H_LARGE = 34;
        public static final int MENU_BUTTON_H_COMPACT = 20;
        public static final int MENU_BUTTON_H = 22;
        public static final int MENU_BUTTON_H_LARGE = 24;
        public static final int MENU_GAP_COMPACT = 2;
        public static final int MENU_GAP = 4;
        /** Центральная панель (загрузка/дисконнект): доля ширины, пределы. */
        public static final float DIALOG_WIDTH_FRACTION = 0.42F;

        public static final int DIALOG_WIDTH_MIN = 220;
        public static final int DIALOG_WIDTH_MAX = 420;
        /** Индикатор загрузки (неопределённый прогресс): высота и доля бегущего блока. */
        public static final int LOADER_BAR_H = 3;

        public static final int LOADER_BLOCK_DIV = 4;
        /** Размер угла 9-slice текстур (совпадает с tools/generate_ui_textures.py). */
        public static final int FRAME_CORNER = 6;

        public static final int SHADOW_CORNER = 12;
        /** На сколько тень выходит за панель и насколько сдвинута вниз. */
        public static final int SHADOW_SPREAD = 8;

        public static final int SHADOW_DROP = 3;
        /** Верхняя полоса экрана с логотипом (COMPACT / NORMAL / LARGE). */
        public static final int TOP_BAR_H_COMPACT = 18;

        public static final int TOP_BAR_H = 24;
        public static final int TOP_BAR_H_LARGE = 28;
        /** Нижняя полоса экрана (статус/подписи). */
        public static final int FOOTER_H_COMPACT = 14;

        public static final int FOOTER_H = 18;
        /** Строк совета на экране загрузки (COMPACT / прочие). */
        public static final int TIP_LINES_COMPACT = 2;

        public static final int TIP_LINES = 3;
        /** Максимум строк причины дисконнекта. */
        public static final int REASON_LINES_MAX = 8;
        /** Пустое состояние: ширина текста и строк пояснения. */
        public static final int EMPTY_TEXT_MAX_W = 260;

        public static final int EMPTY_HINT_LINES = 3;
        /** Полоса доли голосов у карточки. */
        public static final int SHARE_BAR_H = 2;
        /** Лобби: вкладки, карточки голосования/матчей, таблица лидеров. */
        public static final int LOBBY_TAB_H = 18;

        public static final int LOBBY_TAB_H_LARGE = 22;
        public static final int LOBBY_TAB_PAD = 12;
        public static final int VOTE_CARD_MIN_W = 150;
        public static final int VOTE_CARD_MAX_W = 260;
        public static final int FACTION_COL_MAX_W = 240;
        public static final int RESULT_CARD_MAX_W = 220;
        public static final int MATCH_CARD_MAX_W = 420;
        public static final int INFO_PANEL_MAX_W = 340;
        /** Высота области вкладки, ниже которой лобби ужимается (карточки ниже, без лишнего). */
        public static final int LOBBY_COMPACT_H = 150;

        public static final int VOTE_CARD_MAX_COLS = 4;
        public static final int VOTE_CARD_H = 34;
        public static final int VOTE_CARD_H_LARGE = 40;
        public static final int FACTION_CARD_H = 28;
        public static final int MATCH_CARD_MIN_W = 240;
        public static final int MATCH_CARD_MAX_COLS = 2;
        public static final int RESULT_CARD_MIN_W = 120;
        public static final int RESULT_CARD_H = 56;
        public static final int PROFILE_PANEL_MIN_W = 200;
        /** Минимальная ширина пары «ключ … значение» (две пары в ряд, если влезают). */
        public static final int PROFILE_PAIR_MIN_W = 110;

        public static final int LEADER_ROW_H = 14;
        public static final int LEADER_PILL_H = 16;
        public static final int LEADER_TOP_H = 40;
        /** Ширина таблицы лидеров, с которой показываются колонки K/D и Win%. */
        public static final int LEADER_WIDE_MIN_W = 300;
        /** Колонка таймера голосования (под «00:00»). */
        public static final int VOTE_BAR_H = 4;
        /** Карточки экрана выбора (PWPSelectionScreen): зазор и поле. */
        public static final int SELECTION_MAX_COLS = 6;
        /** Кнопка экрана в галерее тест-стенда UI. */
        public static final int GALLERY_ITEM_MIN_W = 150;
        /** Тосты: максимальная ширина и отступ сверху (ниже верхней полосы экрана). */
        public static final int TOAST_MAX_W = 220;

        public static final int TOAST_TOP = 36;
        /** Плитка скина (иконка предмета 16 + поля) и максимум колонок. */
        public static final int SKIN_TILE = 28;

        public static final int SKIN_MAX_COLS = 12;
        /** Админ-формы (pwp-warfare AdminFormScreen): строка, секция, колонки, подписи, кнопки. */
        public static final int FORM_ROW_H = 18;

        public static final int FORM_SECTION_H = 16;
        public static final int FORM_TOGGLE_W = 64;
        public static final int FORM_COL_MIN_W = 220;
        public static final int FORM_MAX_W = 380;
        public static final int FORM_MAX_W_TWO = 620;
        public static final float FORM_LABEL_FRACTION = 0.45F;
        public static final int FORM_ACTION_MAX_W = 140;
        /** Экран итогов матча (VictoryScreen) и нока (DownedScreen). */
        public static final int VICTORY_PANEL_MAX_W = 420;

        public static final int VICTORY_STAT_MIN_W = 80;
        public static final int VICTORY_STAT_H = 24;
        public static final int DOWNED_PANEL_W = 320;
        public static final float DOWNED_VIGNETTE = 0.35F;

        private Spacing() {}
    }

    // ============================================================
    //  АНИМАЦИИ
    // ============================================================

    public static class Animations {
        /** Перемещение ручки тумблера/ползунка. */
        public static final int DURATION_KNOB = 140;

        public static final int DURATION_INSTANT = 50;
        public static final int DURATION_FAST = 100;
        public static final int DURATION_NORMAL = 200;
        public static final int DURATION_SLOW = 400;
        public static final int DURATION_GLACIAL = 800;

        public static final int STAGGER_FAST = 30;
        public static final int STAGGER_NORMAL = 60;
        public static final int STAGGER_SLOW = 100;

        /** Нажатие кнопки (реакция на mouse down). */
        public static final int DURATION_PRESS = 60;
        /** Вход экрана: длительность появления элемента и сдвиг снизу (px). */
        public static final int ENTER = 260;

        public static final int ENTER_SLIDE = 10;
        /** Период бегущего индикатора загрузки (мс). */
        public static final int LOADER_PERIOD = 1400;

        public static final int FADE_IN = 0;
        public static final int FADE_OUT = 1;
        public static final int SLIDE_UP = 2;
        public static final int SLIDE_DOWN = 3;
        public static final int SLIDE_LEFT = 4;
        public static final int SLIDE_RIGHT = 5;
        public static final int SCALE_IN = 6;
        public static final int SCALE_OUT = 7;
        public static final int BOUNCE = 8;
        public static final int PULSE = 9;
        public static final int SHAKE = 10;

        private Animations() {}
    }

    // ============================================================
    //  ТЕНИ
    // ============================================================

    public static class Shadows {

        public static final int LEVEL_0 = 0x00000000;
        public static final int LEVEL_1 = 0x22000000;
        public static final int LEVEL_2 = 0x44000000;
        public static final int LEVEL_3 = 0x66000000;

        public static final int ACCENT_GLOW_SMALL = 0x22EBCB35;
        public static final int ACCENT_GLOW_MEDIUM = 0x44EBCB35;
        public static final int ACCENT_GLOW_LARGE = 0x66EBCB35;

        private Shadows() {}
    }

    private PWPTheme() {}

    // ============================================================
    //  ТИПОГРАФИКА (ванильный шрифт: строка 9px, масштаб — только целый)
    // ============================================================

    public static class Text {
        /** Межстрочный интервал поверх font.lineHeight. */
        public static final int LINE_GAP = 2;
        /** Целочисленный масштаб логотипа по плотности (COMPACT / NORMAL / LARGE). */
        public static final int LOGO_SCALE_COMPACT = 2;

        public static final int LOGO_SCALE = 4;
        public static final int LOGO_SCALE_LARGE = 5;

        public static final int HEADING = Colors.TEXT_PRIMARY;
        public static final int BODY = Colors.TEXT_PRIMARY;
        public static final int MUTED = Colors.TEXT_SECONDARY;
        public static final int CAPTION = 0xFF8E8C87;
        public static final int ACCENT = Colors.TEXT_ACCENT;
        public static int DANGER = TeamPalette.NORMAL.dangerText();
        public static final int LOGO = Colors.ACCENT;

        // ---- Роли текста (этап 0.1 «как Squad»): не больше трёх размеров на экран, масштаб только целый ----
        /** «Событие»: победа/поражение, имя карты на загрузке, «ВЫ МЕРТВЫ» — ×4 (Squad 65–86 px при 1080p). */
        public static final int SCALE_EVENT = 4;
        /** «Событие» на тесном экране (меньше {@link #EVENT_MIN_H} единиц GUI по высоте) — ×3. */
        public static final int SCALE_EVENT_COMPACT = 3;

        public static final int EVENT_MIN_H = 300;
        /** Название: заголовок экрана, имя роли, имя карты в карточке — ×2 (Squad 24–32 px). */
        public static final int SCALE_TITLE = 2;
        /** Основной текст, подписи, цифры, подсказки — ×1 (Squad 12–13 px при GUI 2). */
        public static final int SCALE_BODY = 1;
        /** Цвет «событие»/«название»/«основной» — почти белый, второстепенный — тёплый серый. */
        public static final int PRIMARY = Colors.TEXT_PRIMARY;

        public static final int SECONDARY = Colors.TEXT_SECONDARY;

        private Text() {}
    }

    // ============================================================
    //  ЦВЕТА ПО СМЫСЛУ (этап 0.4) — одна таблица на весь UI
    // ============================================================

    /**
     * Цвета по смыслу, как у Squad: что значит цвет, а не где он стоит. Экраны и HUD берут цвет отсюда (warfare — через
     * {@code WTheme}), новых «зелёных/красных» литералов не заводить.
     *
     * <ul>
     *   <li>свой отряд — зелёный #5DAA35;
     *   <li>своя команда, чужие отряды, голос — синий #2E87C1 (текст — светлее, {@code TEAM_TEXT});
     *   <li>враг, запрет, опасное действие — красный #A23124 (текст — {@code ENEMY_TEXT});
     *   <li>звено B / звено C — фиолетовый #926B99 / бирюзовый #3FA7A0;
     *   <li>приказ (лидер → отряд) — зелёный;
     *   <li>запрос (боец → лидер, лидер → командир) — жёлтый #EBCB35;
     *   <li>выбор, главное, акцент — жёлтый #EBCB35.
     * </ul>
     */
    public static class Meaning {
        public static int SQUAD_OWN = Colors.SUCCESS_LIGHT;
        public static int TEAM = Colors.TEAM_BLUE;
        public static int TEAM_TEXT = Colors.TEAM_BLUE_TEXT;
        public static int ENEMY = Colors.TEAM_RED;
        public static int ENEMY_TEXT = Colors.TEAM_RED_TEXT;
        public static int FORBIDDEN = Colors.DANGER;
        public static final int FIRETEAM_B = 0xFF926B99;
        public static final int FIRETEAM_C = 0xFF3FA7A0;
        public static int ORDER = Colors.SUCCESS_LIGHT;
        public static final int REQUEST = Colors.ACCENT;
        public static final int SELECTED = Colors.ACCENT;
        /** Подтвердить / отказать в карточке запроса (галочка и крест у Squad). */
        public static int ACCEPT = Colors.SUCCESS_LIGHT;

        public static int DECLINE = Text.DANGER;

        private Meaning() {}
    }

    // ============================================================
    //  ТЕКСТУРЫ UI-кита (генератор tools/generate_ui_textures.py)
    // ============================================================

    public static class Textures {
        private static net.minecraft.resources.ResourceLocation ui(String name) {
            return new net.minecraft.resources.ResourceLocation("pwp_core_client", "textures/gui/ui/" + name + ".png");
        }

        /** Тайл шума 64x64 (повтор через GL_REPEAT, без растяжения). */
        public static final net.minecraft.resources.ResourceLocation NOISE = ui("noise");
        /** Тайл скан-лайнов 64x64 (каждая вторая строка). */
        public static final net.minecraft.resources.ResourceLocation SCANLINES = ui("scanlines");

        public static final int TILE_SIZE = 64;
        /** 9-slice рамка 32x32 с уголками-скобами, угол {@link Spacing#FRAME_CORNER}. */
        public static final net.minecraft.resources.ResourceLocation FRAME = ui("frame");

        public static final int FRAME_SIZE = 32;
        /** 9-slice мягкая тень 32x32, угол {@link Spacing#SHADOW_CORNER}. */
        public static final net.minecraft.resources.ResourceLocation SHADOW = ui("shadow");

        public static final int SHADOW_SIZE = 32;
        /**
         * Атлас иконок 256x128 (ячейки 32x32 текселя, 8x4), индексы — ui.UIIcon. Экранный размер иконки
         * задаёт вызов (16/24 GUI-пикселя), ячейка — только плотность текселей.
         */
        public static final net.minecraft.resources.ResourceLocation ICONS = ui("icons");

        public static final int ICONS_W = 256;
        public static final int ICONS_H = 192;
        public static final int ICON_CELL = 32;

        private Textures() {}
    }

    // ============================================================
    //  СТИЛИ КОМПОНЕНТОВ
    // ============================================================

    public static class Styles {

        public static class Button {
            public static final int PRIMARY_BG = Colors.SURFACE;
            public static final int PRIMARY_BORDER = Colors.BORDER_ACCENT;
            public static final int PRIMARY_HOVER = Colors.SURFACE_LIGHT;
            public static final int PRIMARY_PRESSED = 0xFF3A3733;
            public static final int PRIMARY_TEXT = Colors.TEXT_PRIMARY;
            public static final int PRIMARY_DISABLED_TEXT = Colors.TEXT_DIM;

            public static final int ACCENT_BG = Colors.ACCENT;
            public static final int ACCENT_HOVER = Colors.ACCENT_SOFT;
            public static final int ACCENT_PRESSED = Colors.ACCENT_DIM;
            public static final int ACCENT_TEXT = 0xFF14120A;
            public static final int ACCENT_DISABLED = 0x664A4D54;

            public static final int DANGER_BG = 0xFFA23124; // постоянный: смысл несёт подпись
            public static final int DANGER_HOVER = 0xFF8A2A1E;
            public static final int DANGER_PRESSED = 0xFF701F16;
            public static final int DANGER_TEXT = Colors.TEXT_PRIMARY;

            public static final int DARK_BG = 0xFF262421;
            public static final int DARK_BORDER = Colors.BORDER;
            public static final int DARK_HOVER = Colors.SURFACE_LIGHT;
            public static final int DARK_PRESSED = 0xFF2F2D2A;
            public static final int DARK_TEXT = Colors.TEXT_SECONDARY;
        }

        public static class Tab {
            public static final int BG = Colors.SURFACE;
            public static final int BG_HOVER = Colors.SURFACE_LIGHT;
            public static final int BG_ACTIVE = 0xFF2F2D2A;
            public static final int BORDER = Colors.BORDER;
            public static final int BORDER_ACTIVE = Colors.TEXT_PRIMARY;
            public static final int TEXT = Colors.TEXT_SECONDARY;
            public static final int TEXT_ACTIVE = Colors.TEXT_PRIMARY;
        }

        public static class Card {
            public static final int BG = Colors.SURFACE;
            public static final int BG_HOVER = Colors.SURFACE_LIGHT;
            public static final int BG_SELECTED = 0xFF2A2010;
            public static final int BORDER = Colors.BORDER;
            public static final int BORDER_HOVER = Colors.BORDER_FOCUS;
            public static final int BORDER_SELECTED = Colors.ACCENT;
            public static final int SHADOW = Shadows.LEVEL_1;
            public static final int GLOW_SELECTED = Shadows.ACCENT_GLOW_SMALL;
        }

        public static class Input {
            public static final int BG = 0xFF0E1117;
            public static final int BG_FOCUS = Colors.SURFACE;
            public static final int BORDER = Colors.BORDER;
            public static final int BORDER_FOCUS = Colors.BORDER_ACCENT;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int PLACEHOLDER = Colors.TEXT_DIM;
        }

        public static class Panel {
            public static final int BG = Colors.SURFACE;
            public static final int BG_HOVER = Colors.SURFACE_LIGHT;
            public static final int BORDER = Colors.BORDER;
            public static final int BORDER_HOVER = Colors.BORDER_ACCENT;
            public static final int SHADOW = Shadows.LEVEL_2;
        }

        public static class Progress {
            public static final int BG = 0xFF181C24;
            public static final int FILL_XP = Colors.ACCENT;
            public static int FILL_HEALTH = Colors.SUCCESS;
            public static int FILL_TICKET_BLUE = Colors.TEAM_BLUE;
            public static int FILL_TICKET_RED = Colors.TEAM_RED;
            public static final int FILL_LEVEL = Colors.INFO;
            public static final int TRACK_BG = 0x2AEBCB35;
        }

        public static class Toast {
            public static final int BG_SUCCESS = 0xCC2A5A2E;
            public static final int BG_ERROR = 0xCC5A2A2A;
            public static final int BG_INFO = 0xCC2A3A5A;
            public static final int BG_XP = 0xCC5A3A1A;
            public static final int TEXT = Colors.TEXT_PRIMARY;
        }

        public static class RarityHighlight {
            public static final int COMMON_BG = 0x226A6D73;
            public static final int COMMON_BORDER = 0xFF4A4D54;
            public static final int RARE_BG = 0x223D6FA5;
            public static final int RARE_BORDER = 0xFF3D6FA5;
            public static final int EPIC_BG = 0x227A4A8A;
            public static final int EPIC_BORDER = 0xFF7A4A8A;
            public static final int LEGENDARY_BG = 0x22EBCB35;
            public static final int LEGENDARY_BORDER = 0xFFEBCB35;
            public static final int MYTHIC_BG = 0x22A53D3D;
            public static final int MYTHIC_BORDER = 0xFFA53D3D;
        }

        public static class ScrollBar {
            public static final int TRACK = Colors.SURFACE_DIM;
            public static final int THUMB = Colors.ACCENT;
            public static final int THUMB_HOVER = Colors.ACCENT_SOFT;
        }

        public static class Badge {
            public static final int BG_SUCCESS = 0xFF2D8834; // постоянный: смысл несёт подпись
            public static final int BG_DANGER = 0xFFA23124; // постоянный: смысл несёт подпись
            public static final int BG_WARNING = Colors.WARNING;
            public static final int BG_INFO = Colors.INFO;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int TEXT_DARK = 0xFF0A0C0E;
        }

        public static class Tooltip {
            // почти непрозрачный: сквозь 80 % фона читалась строка подсказок под подсказкой (экран команды)
            public static final int BG = 0xF50E1117;
            public static final int BORDER = Colors.BORDER_LIGHT;
            public static final int TEXT = Colors.TEXT_PRIMARY;
        }

        public static class Divider {
            public static final int COLOR = Colors.BORDER;
        }

        /** Радиальное меню UI-кита (ui.UIRadialMenu). */
        public static class Radial {
            public static final int OVERLAY = Colors.BACKGROUND_DIM;
            public static final int SECTOR = 0xCC12151A;
            public static final int SECTOR_HOVER = 0xE01A1E26;
            public static final int SECTOR_DISABLED = 0x8812151A;
            public static final int SECTOR_BORDER = Colors.BORDER_LIGHT;
            public static final int SECTOR_ACTIVE_EDGE = Colors.ACCENT;
            public static final int CENTER = Colors.SURFACE;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int TEXT_DISABLED = Colors.TEXT_DIM;
            /** Внутренний и внешний радиус в долях меньшей стороны экрана. */
            public static final float INNER_RADIUS = 0.08F;

            public static final float OUTER_RADIUS = 0.26F;

            // ---- Радиальное меню 2 «как Squad» (этап 0.6, warfare WarfareRadialScreen) ----
            /** Диск: один тёмный полупрозрачный круг, секторы разделены волосяными линиями. */
            public static final int DISC = 0x9E141312; // ≈0,62 тёплого чёрного: мир просвечивает (Squad)
            /** Кнопка «назад» на диске: белый круг, тёмная стрелка (G_0358_build_radial.jpg). */
            public static final int BACK_BG = 0xE6F5F5F0;

            public static final int BACK_BG_HOVER = 0xFFFFFFFF;
            public static final int BACK_ICON = 0xFF1A1916;

            public static final int DISC_SEPARATOR = 0x2EFFFFFF;
            /** Наведённый сектор — светлая заливка поверх диска. */
            public static final int SECTOR_SELECTED = 0x40FFFFFF;

            public static final int SECTOR_WARN = 0x40A23124;
            /** Белое кольцо по внутреннему краю (с разрывами на границах секторов). */
            public static final int INNER_RING = 0xE6FFFFFF;

            public static final int ICON = Colors.TEXT_PRIMARY;
            public static final int ICON_DISABLED = 0x80A8A6A0;
            /** Короткая подпись под значком сектора (когда целиком помещается). */
            public static final int CAPTION = Colors.TEXT_SECONDARY;
            /** Бейдж «папка» на значке подуровня. */
            public static final int FOLDER = Colors.ACCENT;
            /** Подсказка сбоку: фон, заголовок, цена, описание. */
            public static final int HINT_BG = 0xE6141311;

            public static final int HINT_TITLE = Colors.TEXT_PRIMARY;
            public static final int HINT_COST = Colors.TEXT_ACCENT;
            public static final int HINT_TEXT = Colors.TEXT_SECONDARY;
            /** Диаметр меню — доля высоты экрана, внутренний диаметр — доля высоты (Squad: 50 % и 28 %). */
            public static final float DIAMETER_H = 0.5F;

            public static final float INNER_DIAMETER_H = 0.28F;
            /** Подложка полосы удержания (по сектору и в центре) и тень бейджа «папка». */
            public static final int HOLD_TRACK = 0x66000000;

            public static final int HOLD_TRACK_CENTER = 0x55000000;
            public static final int FOLDER_SHADOW = 0xAA000000;
        }

        /** Модальное окно и контекстное меню UI-кита. */
        public static class Modal {
            public static final int OVERLAY = Colors.BACKGROUND_DIM;
            public static final int BG = Colors.SURFACE;
            public static final int HEADER_BG = Colors.SURFACE_TOP;
            public static final int BORDER = Colors.BORDER_ACCENT;
            public static final int TITLE = Colors.TEXT_ACCENT;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int MENU_ITEM_HOVER = Colors.SURFACE_LIGHT;
            public static final int MENU_SEPARATOR = Colors.BORDER;
        }

        // ============================================================
        //  Редизайн 2026-11: тактический стиль (Squad / Hell Let Loose)
        // ============================================================

        /** Стеклянная панель поверх затемнённого мира: полупрозрачно + градиент + 1px обводка. */
        public static class Glass {
            public static final int BG = 0xB3262421;
            /**
             * Плотное стекло: тосты, диалоги, плашки поверх яркого фона. 0xE0 пропускал текст карточек под тостом
             * (галерея 01.12: core.toasts, cosmetics.skins) — почти непрозрачно.
             */
            public static final int BG_STRONG = 0xFA1E1D1A;
            /** Вертикальный градиент поверх заливки (сверху светлее). */
            public static final int SHEEN_TOP = 0x00FFFFFF;

            public static final int SHEEN_BOTTOM = 0x00FFFFFF;
            public static final int BORDER = 0x14FFFFFF;
            /** Внутренняя 1px линия-хайлайт у верхней кромки. */
            public static final int HIGHLIGHT = 0x00FFFFFF;
            /** Тинт 9-slice рамки frame.png (уголки-скобы). */
            public static final int FRAME_TINT = 0x00000000;

            public static final int HEADER_TOP = 0x00000000;
            public static final int HEADER_BOTTOM = 0x00000000;
            public static final int HEADER_DIVIDER = 0xFFEBCB35;
            /** Тинт тени shadow.png под панелью. */
            public static final int SHADOW_TINT = 0x66000000;
            /** Тинт тайла шума поверх панели. */
            public static final int NOISE_TINT = 0x00FFFFFF;
        }

        /** Фон экрана поверх картинки мира. */
        public static class Backdrop {
            /** Общее затемнение (верх/низ вертикального градиента). */
            public static final int SCRIM_TOP = 0x8C05070A;

            public static final int SCRIM_BOTTOM = 0xD905070A;
            /** Тень от левого края под колонку меню (слева -> прозрачно), доля ширины. */
            public static final int SIDE_SHADE = 0xC0000000;

            public static final float SIDE_SHADE_FRACTION = 0.55F;
            /** Виньетка: цвет края и доля меньшей стороны экрана, на которую она заходит. */
            public static final int VIGNETTE = 0xA8000000;

            public static final float VIGNETTE_FRACTION = 0.28F;
            public static final int NOISE_TINT = 0x00FFFFFF;
            public static final int SCANLINE_TINT = 0x00FFFFFF;
            /** Полосы шапки/подвала экрана. */
            public static final int BAR_TOP = 0xA0000000;

            public static final int BAR_BOTTOM = 0x60000000;
            public static final int BAR_LINE = 0x26FFFFFF;
        }

        /** Кнопки/карточки UI-кита (UIButton, UICard) в тактическом стиле. */
        public static class Control {
            public static final int BG = 0x80211F1C;
            public static final int BG_HOVER = 0xB03A3733;
            public static final int BG_PRESSED = 0xE0141311;
            public static final int BG_SELECTED = 0xB03A3733;
            public static final int BG_DISABLED = 0x40211F1C;
            public static final int SHEEN_TOP = 0x00FFFFFF;
            public static final int SHEEN_BOTTOM = 0x00FFFFFF;
            public static final int BORDER = 0x4DFFFFFF;
            public static final int BORDER_HOVER = 0xCCFFFFFF;
            public static final int BORDER_SELECTED = Colors.ACCENT;
            public static final int BORDER_DISABLED = 0x14FFFFFF;
            public static final int ACCENT_BAR = Colors.ACCENT;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int TEXT_HOVER = 0xFFF0F1F2;
            public static final int TEXT_DISABLED = Colors.TEXT_DIM;
            public static final int SUBTEXT = Colors.TEXT_SECONDARY;
            public static final int ICON = Colors.TEXT_SECONDARY;
            public static final int ICON_HOVER = Colors.ACCENT;
            /** Главная (акцентная) кнопка: вертикальный градиент. */
            public static final int PRIMARY_TOP = 0xFFEBCB35;

            public static final int PRIMARY_BOTTOM = 0xFFEBCB35;
            public static final int PRIMARY_TOP_HOVER = 0xFFF5DB55;
            public static final int PRIMARY_BOTTOM_HOVER = 0xFFF5DB55;
            public static final int PRIMARY_BORDER = 0xFFEBCB35;
            public static final int PRIMARY_TEXT = 0xFF14120A;
            public static final int DANGER_TOP = 0xFFA23124;
            public static final int DANGER_BOTTOM = 0xFFA23124;
            public static final int DANGER_BORDER = 0xFFA23124;

            // ---- Кнопки трёх уровней «как Squad» (этап 0.3) ----
            /** Главная (одна на экран, справа внизу): плоская красная заливка, как «SELECT SPAWN». */
            public static final int ACTION_BG = 0xFFA23124; // постоянный: смысл несёт подпись

            public static final int ACTION_BG_HOVER = 0xFFB8402F;
            public static final int ACTION_BG_PRESSED = 0xFF7E2419;
            public static final int ACTION_TEXT = Colors.TEXT_PRIMARY;
            /** Обычная: контур 1 px белый, «уголок» внизу слева; при наведении контур ярче и лёгкая подложка. */
            public static final int OUTLINE_BG = 0x00000000;

            public static final int OUTLINE_BG_HOVER = 0x26FFFFFF;
            public static final int OUTLINE_BORDER = 0x99FFFFFF;
            public static final int OUTLINE_BORDER_HOVER = 0xFFFFFFFF;
            public static final int OUTLINE_CORNER = 0xFFFFFFFF;
            /** «Уголок» обычной кнопки: длина каждой стороны и толщина, px. */
            public static final int OUTLINE_CORNER_LEN = 4;

            public static final int OUTLINE_CORNER_W = 2;
            /** Текстовая: без фона и рамки, подчёркивание при наведении. */
            public static final int LINK_TEXT = Colors.TEXT_SECONDARY;

            public static final int LINK_TEXT_HOVER = Colors.TEXT_PRIMARY;
            public static final int LINK_UNDERLINE = 0x99FFFFFF;
            /**
             * Тёмная (вторичная в списке): плотнее и без рамки до наведения — раньше рисовалась как PRIMARY (галерея
             * 01.12: core.components).
             */
            public static final int DARK_BG = 0xD0141311;

            public static final int DARK_BG_HOVER = 0xE02A2825;
            public static final int DARK_BORDER = 0x00FFFFFF;
            public static final int DARK_BORDER_HOVER = 0x59FFFFFF;
            public static final int DARK_TEXT = Colors.TEXT_SECONDARY;

            /** Зелёная «вступить/создать» (свод, раздел 4/6): заливка #2D8834, белый текст. */
            public static final int JOIN_BG = 0xFF2D8834; // постоянный: смысл несёт подпись

            public static final int JOIN_BG_HOVER = 0xFF3A9E42;
            public static final int JOIN_BG_PRESSED = 0xFF226A28;
            public static final int JOIN_TEXT = Colors.TEXT_PRIMARY;
            /** «Срочно» (свод, раздел 21): тот же элемент перекрашивается в красную плашку. */
            public static final int URGENT_BG = 0xFFA23124; // постоянный: смысл несёт подпись

            public static final int URGENT_TEXT = Colors.TEXT_PRIMARY;
            /** Недоступная заливная кнопка — 40 % непрозрачности (свод, раздел 6). */
            public static final float DISABLED_FILL_ALPHA = 0.4F;

            // ---- Размеры кнопок по своду, раздел 6 (единицы GUI 2) ----
            /** Высота главной/контурной кнопки. */
            public static final int SQUAD_BUTTON_H = 20;
            /** Ширина кнопки = подпись + это поле (по 8 с каждой стороны). */
            public static final int SQUAD_BUTTON_PAD = 16;
            /** Кнопка действия справа внизу: 125–140 × 20. */
            public static final int ACTION_W_MIN = 125;

            public static final int ACTION_W_MAX = 140;
            /** Кнопка в строке списка (зелёная «вступить»): 40–60 × 14. */
            public static final int ROW_BUTTON_H = 14;

            public static final int ROW_BUTTON_W_MIN = 40;
            public static final int ROW_BUTTON_W_MAX = 60;
            /** Текстовая кнопка — высота 14. */
            public static final int LINK_H = 14;
        }

        /**
         * Плоская колонка (ui.UIFlatColumn, свод раздел 5/6): заливка как у стекла меню, шапка 20 (подпись КАПС + линия
         * акцента 2 px), внутренний отступ 8.
         */
        public static class Column {
            public static final int BG = Glass.BG;
            public static final int LINE = Colors.ACCENT;
            public static final int LINE_H = 2;
            public static final int CAPTION = Colors.TEXT_PRIMARY;
            /** Шапка 20 = поле сверху 5 + строка 9 + поле 4 + линия 2. */
            public static final int HEADER_H = 20;

            public static final int HEADER_PAD = 4;
            public static final int HEADER_PAD_TOP = 5;
            /** Внутренний отступ колонки (свод: 8 = {@link Spacing#SM}). */
            public static final int PAD = Spacing.SM;
        }

        /**
         * Строка списка (ui.UIListRow, свод раздел 6/21): высота 26 (деплой 24, меню 14), слот значка 22; наведение —
         * подсветка всей строки, выбор — черта 2 px слева + светлая подложка, недоступно — приглушено + красный фон значка,
         * срочно — красная плашка.
         */
        public static class Row {
            public static final int H = 26;
            public static final int H_DENSE = 24;
            public static final int H_COMPACT = 14;
            public static final int ICON_SLOT = 22;
            public static final int ICON = 16;
            public static final int HOVER = 0x1FFFFFFF;
            public static final int SELECTED = 0x1AFFFFFF;
            public static final int MARK = Colors.ACCENT;
            public static final int MARK_W = 2;
            public static final int DISABLED_TINT = 0x33A23124;
            /** Красная подложка значка недоступной строки / ячейки на лимите. */
            public static final int DISABLED_ICON_BG = 0xB3A23124;

            public static final int URGENT = 0xCCA23124;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int SUBTEXT = Colors.TEXT_SECONDARY;
            public static final int TEXT_DISABLED = Colors.TEXT_DIM;
        }

        /** Вкладка верхняя (навигация, свод раздел 6): 90 × 16, зазор 8; активная — белая заливка и чёрный текст. */
        public static class NavTab {
            public static final int W = 90;
            public static final int H = 16;
            public static final int GAP = Spacing.SM;
            public static final int ACTIVE_BG = Colors.TEXT_PRIMARY;
            public static final int ACTIVE_TEXT = 0xFF14120A;
            public static final int BORDER = 0x80FFFFFF;
            public static final int BORDER_HOVER = 0xFFFFFFFF;
            public static final int TEXT = Colors.TEXT_PRIMARY;
            /** Вкладка вторая (раздел): высота 14, белая черта 2 px под словом. */
            public static final int SECOND_H = 14;
        }

        /** Ячейка роли / значка (ui.UIIconCell, свод раздел 6): 22 × 22, зазор 5; выбор — жёлтая заливка, лимит — красная. */
        public static class Cell {
            public static final int SIZE = 22;
            public static final int GAP = 5;
            public static final int BG = 0x66000000;
            public static final int BG_HOVER = 0x33FFFFFF;
            public static final int SELECTED_BG = Colors.ACCENT;
            public static final int SELECTED_ICON = 0xFF14120A;
            public static final int LIMIT_BG = 0xB3A23124;
            public static final int ICON = Colors.TEXT_PRIMARY;
            public static final int ICON_DISABLED = Colors.TEXT_DIM;
            public static final int COUNT = Colors.TEXT_PRIMARY;
        }

        /** Баннер события (ui.UIBanner, свод раздел 5/6): полоса цвета события на всю ширину, 60–120 высоты. */
        public static class Banner {
            public static final int H_MIN = 60;
            public static final int H_MAX = 120;
            /** Полоса — цвет события с этой непрозрачностью, к краям экрана гаснет. */
            public static final int BAND_ALPHA = 0xB3;

            public static final int TEXT = Colors.TEXT_PRIMARY;
            public static final int SUB = Colors.TEXT_SECONDARY;
        }

        /** Рамки проверки наложений и срезов (Ctrl+Shift+G, свод раздел 25): P1/P2 — красный, P3 — оранжевый. */
        public static class Audit {
            public static final int P1 = 0xFFFF3B30;
            public static final int P3 = 0xFFE37520;
            public static final int SECOND = Colors.ACCENT;
            public static final int LABEL_BG = 0xCC000000;
        }

        /** Сетка-наложение галереи /pwpui (свод раздел 20): колонки, поля, шаг 4, якоря. */
        public static class GridGuide {
            public static final int COLUMN = 0x1A2E87C1;
            public static final int COLUMN_EDGE = 0x802E87C1;
            public static final int MARGIN = 0x99A23124;
            public static final int STEP = 0x0DFFFFFF;
            public static final int STEP_MAJOR = 0x1FFFFFFF;
            public static final int BAND = 0x99EBCB35;
            public static final int ANCHOR = 0xFFEBCB35;
            public static final int LABEL = Colors.TEXT_PRIMARY;
            public static final int LABEL_BG = 0xB3000000;
        }

        /** Контролы настроек: ползунок, тумблер, выбор (UISlider/UIToggle/UIChoice). */
        public static class Setting {
            public static final int TRACK = 0x40FFFFFF;
            public static final int TRACK_DISABLED = 0x1AFFFFFF;
            public static final int FILL = Colors.ACCENT;
            public static final int FILL_DISABLED = 0x59FFFFFF;
            public static final int KNOB = 0xFFE6E8EA;
            public static final int KNOB_HOVER = 0xFFFFFFFF;
            public static final int KNOB_BORDER = 0xCC000000;
            public static final int TOGGLE_OFF = 0x66101318;
            public static final int TOGGLE_ON = 0xCCEBCB35;
            public static final int VALUE = Colors.TEXT_ACCENT;
            public static final int LABEL = Colors.TEXT_PRIMARY;
            public static final int LABEL_CHANGED = Colors.TEXT_ACCENT;
            public static final int ROW_HOVER = 0x14FFFFFF;
            public static final int ROW_DIVIDER = 0x14FFFFFF;
            public static final int ARROW = Colors.TEXT_SECONDARY;
            public static final int ARROW_HOVER = Colors.ACCENT;
        }

        /** Цвета категорий ролей (иконки UIIcon.DIRECT_COMBAT..SUPPORT). */
        public static class Role {
            public static final int DIRECT_COMBAT = 0xFFF5F5F0;
            public static final int FIRE_SUPPORT = 0xFFEBCB35;
            public static final int SPECIALIST = 0xFF5F8FC4;
            public static final int SUPPORT = 0xFF5DAA35;
        }

        /** Индикатор загрузки. */
        public static class Loader {
            public static final int TRACK = 0x33FFFFFF;
            public static final int FILL = Colors.ACCENT;
            public static final int FILL_GLOW = 0x40EBCB35;
        }

        private Styles() {}
    }
}
