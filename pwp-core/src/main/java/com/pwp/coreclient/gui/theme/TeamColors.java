package com.pwp.coreclient.gui.theme;

import com.pwp.coreclient.settings.CoreUiSettings;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.color.ColorVision;
import com.pwp.coreclient.ui.color.TeamPalette;
import com.pwp.coreclient.ui.color.TeamShape;
import com.pwp.coreclient.ui.color.TeamShape.Relation;
import com.pwp.coreclient.ui.hud.HudTheme;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Режим цветового зрения на клиенте — единственная точка, которая кладёт {@link TeamPalette} в тему
 * ({@code PWPTheme}, {@code HudTheme}) и зовёт подписчиков (warfare: {@code WTheme}, значки карты
 * {@code MapIconRecolor}). Рисующий код берёт цвета из темы или отсюда ({@link #friendly()}, {@link #mark}) и формы —
 * {@link #drawShape}; зашивать свои цвета своих/врагов нельзя (docs/COLORBLIND.md).
 */
@OnlyIn(Dist.CLIENT)
public final class TeamColors {
    private TeamColors() {}

    private static volatile TeamPalette palette = TeamPalette.NORMAL;
    private static volatile boolean shapes;
    /** Предпросмотр экрана выбора: палитра без записи в настройки (null — по настройкам). */
    private static volatile TeamPalette preview;

    private static volatile Boolean previewShapes;
    /** Режим, навязанный съёмкой галереи ({@code -Dpwp.uitest.shoot.visions}); предпросмотр экрана его не снимает. */
    private static volatile TeamPalette forced;

    private static volatile Boolean forcedShapes;
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<>();

    /** Подписаться на настройки «Доступности» (из инициализации core-client, до чтения файла настроек). */
    public static void init() {
        Runnable r = TeamColors::reapply;
        CoreUiSettings.COLOR_VISION.onChange(r);
        CoreUiSettings.TEAM_SHAPES.onChange(r);
        CoreUiSettings.COLOR_FRIENDLY.onChange(r);
        CoreUiSettings.COLOR_ENEMY.onChange(r);
    }

    /** Подписчик смены палитры (вызывается сразу и после каждой смены; поток — тот, где менялась настройка). */
    public static void onChange(Runnable r) {
        LISTENERS.add(r);
        r.run();
    }

    /** Временно показать палитру (экран первого запуска); {@link #endPreview} — вернуть настройки. */
    public static void preview(TeamPalette p, boolean withShapes) {
        preview = p;
        previewShapes = withShapes;
        reapply();
    }

    public static void endPreview() {
        if (preview == null && previewShapes == null) return;
        preview = null;
        previewShapes = null;
        reapply();
    }

    /** Съёмка галереи: режим поверх настроек ({@code null} — снять). */
    public static void force(TeamPalette p, Boolean withShapes) {
        forced = p;
        forcedShapes = withShapes;
        reapply();
    }

    /** Режим, навязанный съёмкой галереи, или {@code null} (экран выбора показывает его выбранным). */
    public static ColorVision forcedVision() {
        TeamPalette f = forced;
        return f == null ? null : f.vision();
    }

    private static synchronized void reapply() {
        TeamPalette p = preview != null ? preview : forced != null ? forced : CoreUiSettings.teamPalette();
        boolean s = previewShapes != null
                ? previewShapes
                : forcedShapes != null ? forcedShapes : CoreUiSettings.teamShapes();
        if (p.equals(palette) && s == shapes) return;
        palette = p;
        shapes = s;
        PWPTheme.applyPalette(p);
        HudTheme.refreshPalette();
        for (Runnable l : LISTENERS) l.run();
    }

    public static TeamPalette palette() {
        return palette;
    }

    /** Формы своих/врагов включены (настройка «Формы» или режим дальтоника при «Авто»). */
    public static boolean shapes() {
        return shapes;
    }

    public static int friendly() {
        return palette.friendly();
    }

    public static int enemy() {
        return palette.enemy();
    }

    public static int squad() {
        return palette.squad();
    }

    public static int command() {
        return palette.command();
    }

    public static int neutral() {
        return palette.neutral();
    }

    public static int mark(Relation r) {
        return palette.mark(r);
    }

    /**
     * Строка сервера с цветами ChatFormatting в палитре режима: зелёный → «успех», красный → «опасность»
     * ({@link TeamPalette#recolorText}). Обычный режим — та же строка.
     */
    public static FormattedCharSequence recolor(FormattedCharSequence line) {
        TeamPalette p = palette;
        if (p.vision() == ColorVision.NORMAL) return line;
        return sink -> line.accept((i, style, cp) -> {
            TextColor c = style.getColor();
            if (c == null) return sink.accept(i, style, cp);
            int rgb = p.recolorText(c.getValue());
            return sink.accept(i, rgb == c.getValue() ? style : style.withColor(rgb), cp);
        });
    }

    /** Отношение команды к смотрящему ({@link TeamShape#relation}). */
    public static Relation relation(String team, String myTeam) {
        return TeamShape.relation(team, myTeam);
    }

    /** Значок формы атласа UI-кита по отношению (null — без формы). */
    public static UIIcon shapeIcon(Relation r) {
        return switch (TeamShape.of(r)) {
            case CIRCLE -> UIIcon.SHAPE_CIRCLE;
            case DIAMOND -> UIIcon.SHAPE_DIAMOND;
            case SQUARE -> UIIcon.SHAPE_SQUARE;
            case NONE -> null;
        };
    }

    /**
     * Форма-значок отношения в квадрате {@code size} с тёмным ободком (читается на карте и на HUD-стекле). Рисуется
     * только при включённых формах; цвет — метка палитры.
     */
    public static void drawShape(GuiGraphics g, Relation r, int x, int y, int size) {
        if (!shapes) return;
        drawShapeAlways(g, r, x, y, size, mark(r));
    }

    /** То же без проверки настройки (легенда, экран выбора режима). */
    public static void drawShapeAlways(GuiGraphics g, Relation r, int x, int y, int size, int color) {
        UIIcon icon = shapeIcon(r);
        if (icon == null || size < 3) return;
        UIDraw.icon(g, icon, x - 1, y - 1, size + 2, 0xE0000000);
        UIDraw.icon(g, icon, x, y, size, color);
    }
}
