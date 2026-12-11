package com.pigeostudios.pwp.warfare.client.gui.ui;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Иконки атласа {@code assets/pwpwarfare/textures/gui/ui/icons.png} (256x256, ячейки 32x32, белые
 * силуэты — цвет задаётся при рисовании, {@link WDraw#icon}). Порядок = индекс ячейки; ДОЛЖЕН
 * совпадать со списком ICONS в {@code tools/generate_warfare_ui_textures.py}.
 */
@OnlyIn(Dist.CLIENT)
public enum WarfareIcon {
    SPAWN_MAIN,
    SPAWN_RALLY,
    SPAWN_FOB,
    LOCK,
    CLOCK,
    MAP,
    SQUAD,
    CHAT,
    RULES,
    TEAM,
    TICKET,
    DEPLOY,
    PERSON,
    BACKPACK,
    COMPASS,
    TARGET,
    WALL,
    WIRE,
    SHIELD,
    GUN,
    CRATE,
    RADIO,
    MARKER,
    PATH,
    EDIT,
    PLUS,
    MINUS,
    STAR,
    GRID,
    LAYERS,
    TRASH,
    VEHICLE,
    /** Кнопки мыши у подсказок прицела (лопата: ПКМ — строить, ЛКМ — разбирать). */
    MOUSE_LEFT,
    MOUSE_RIGHT,
    /** Очки стройки ФОБа («молоточки»). */
    HAMMER,
    /** Боеприпасы ФОБа. */
    AMMO,
    SHOVEL,
    WRENCH,
    FLAG,
    EYE,
    // постройки и способности — у каждой свой силуэт (радиалки стройки, снабжения, командира)
    /** Миномёт: труба под углом на плите с двуногой. */
    MORTAR,
    /** ПТРК: пусковая труба с ракетой на треноге. */
    ATGM,
    /** РЭБ: мачта с антеннами на коробе, по две волны в стороны. */
    REB,
    /** Мини-РЭБ: маленький блок с короткой антенной. */
    REB_MINI,
    /** Бункер: купол со смотровой щелью. */
    BUNKER,
    /** Бойница: зубчатая стена со стволом из амбразуры. */
    EMBRASURE,
    /** Стена с колючкой: кладка со спиралью сверху. */
    WALL_WIRE,
    WALL_1X1,
    WALL_2X2,
    WALL_3X3,
    /** Станция техники: ангар с гаечным ключом. */
    VEHICLE_STATION,
    /** Дрон разведки командира (квадрокоптер). */
    UAV,
    /** Артналёт: падающий снаряд и разрыв. */
    ARTILLERY,
    /** Штурмовик (CAS): реактивный самолёт сверху. */
    CAS,
    /** Пулемёт M2 на треноге: длинный ствол и короб патронов. */
    M2,
    /** АГС-30: короткий толстый ствол с барабаном на треноге. */
    AGS,
    // заголовки рядов-групп выбора роли (K, смена роли): залитый шестиугольный знак с прорезью-символом — не похож
    // ни на один значок роли (те — контурные силуэты), читается как заголовок (Squad A_0820)
    /** Группа «Командование и поддержка»: знак с прорезью-звездой. */
    GROUP_COMMAND,
    /** Группа «Прямой бой»: знак с прорезью — двойной шеврон вверх. */
    GROUP_DIRECT,
    /** Группа «Огневая поддержка»: знак с прорезью — разрыв. */
    GROUP_FIRE,
    /** Группа «Специалисты»: знак с прорезью — молния. */
    GROUP_SPECIALIST,
    /** Вражеская точка при формах (режим дальтоника): контур ромба с флагом внутри. */
    FLAG_ENEMY,
    /** Спавн-бункер ФОБа (HAB): купол из мешков со входом — как значок HAB на карте. */
    HAB;

    private static final int COLUMNS = WTheme.ICONS_W / WTheme.ICON_CELL;

    public int u() {
        return (ordinal() % COLUMNS) * WTheme.ICON_CELL;
    }

    public int v() {
        return (ordinal() / COLUMNS) * WTheme.ICON_CELL;
    }
}
