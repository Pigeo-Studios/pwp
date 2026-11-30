package com.pwp.coreclient.progress;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.pwp.api.progress.WeeklyQuests;
import com.pwp.api.time.GameClock;
import com.pwp.coreclient.gui.screens.PWPQuestsScreen;
import com.pwp.coreclient.gui.screens.tabs.HomeTabRenderer;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/**
 * Карточка «Уровень и задания недели» в правой колонке «Главной» лобби (этап 6 беты): слот
 * {@link HomeTabRenderer#sideSlot} (ставит {@code CoreClientMod}). Коротко: полоса уровня и три задания полосками;
 * клик — экран «Задания» с наградами. Данные (тип {@code weeklyQuests}) запрашивает сама, не чаще раза в
 * {@link #REFRESH_MS}. Высота стабильна (по шаблону из трёх заданий), чтобы раскладка лобби не прыгала, когда придут
 * данные; рисунок не выходит за свой прямоугольник.
 */
@OnlyIn(Dist.CLIENT)
public final class LobbyProgressPanel implements HomeTabRenderer.SideSlot {
    public static final LobbyProgressPanel INSTANCE = new LobbyProgressPanel();
    static final long REFRESH_MS = 60_000;
    private long requestedAt;
    private final InfoBlock block = new InfoBlock(() -> Component.translatable("pwp_core.quests.title"), this::rows);
    /** Шаблон для высоты: уровень + три задания с самым длинным названием. */
    private final InfoBlock template = new InfoBlock(() -> Component.translatable("pwp_core.quests.title"), () -> {
        List<InfoBlock.Row> rows = new ArrayList<>();
        rows.add(InfoBlock.Row.bar(
                Component.translatable("pwp_core.progress.level", 99),
                Component.translatable("pwp_core.progress.xp_of", "99,999", "99,999"),
                0F,
                -1F,
                0));
        for (int i = 0; i < 3; i++) {
            rows.add(InfoBlock.Row.bar(
                    Component.translatable(WeeklyQuests.Kind.LOGISTICS.langKey(), 99),
                    Component.translatable("pwp_core.quest.progress", 99, 99),
                    0F,
                    -1F,
                    0));
        }
        return rows;
    });

    private LobbyProgressPanel() {
        // мало высоты (GUI 3-4): целые строки сверху и "ещё N" вместо обрезанных по краю заданий
        block.more(n -> Component.translatable("pwp_core.quests.more", n));
        template.more(n -> Component.translatable("pwp_core.quests.more", n));
    }

    private List<InfoBlock.Row> rows() {
        JsonObject d = ProgressClient.weekly;
        if (d == null) {
            return List.of(InfoBlock.Row.text(Component.translatable(
                    ProgressClient.weeklyState == ProgressClient.State.OFFLINE
                            ? "pwp_core.quests.offline"
                            : "pwp_core.quests.loading")));
        }
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (d.has("level")) {
            List<InfoBlock.Row> lvl =
                    ProgressClient.levelRows(ProgressClient.level(d.getAsJsonObject("level")), null, 0);
            if (!lvl.isEmpty()) rows.add(lvl.get(0)); // только полоса — подробности на экране «Задания»
        }
        if (d.has("quests")) {
            for (JsonElement e : d.getAsJsonArray("quests")) {
                JsonObject q = e.getAsJsonObject();
                int target = Math.max(1, q.has("target") ? q.get("target").getAsInt() : 1);
                int progress =
                        Math.min(target, q.has("progress") ? q.get("progress").getAsInt() : 0);
                boolean done = progress >= target;
                int color = done ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Styles.Progress.FILL_XP;
                rows.add(new InfoBlock.Row(
                        ProgressClient.questTitle(q),
                        done
                                ? Component.translatable("pwp_core.quest.done")
                                : Component.translatable("pwp_core.quest.progress", progress, target),
                        done ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Text.BODY,
                        progress / (float) target,
                        -1F,
                        color));
            }
        }
        return rows;
    }

    @Override
    public int height(int w) {
        return Math.max(template.measure(w), ProgressClient.weekly != null ? block.measure(w) : 0);
    }

    /** Сжатый вид: заголовок, полоса уровня и "ещё N". */
    @Override
    public int minHeight(int w) {
        return template.measureHead(w, 1);
    }

    @Override
    public void render(GuiGraphics g, Rect r, int mx, int my, float fade) {
        long now = GameClock.realMillis();
        if (requestedAt == 0 || now - requestedAt > REFRESH_MS) {
            requestedAt = now;
            ProgressClient.requestWeekly();
        }
        block.setBounds(r);
        block.setAppearance(fade, 0, 0);
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        block.render(g, mx, my, 0F);
        g.disableScissor();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return false;
        Minecraft mc = Minecraft.getInstance();
        mc.setScreen(new PWPQuestsScreen(mc.screen));
        return true;
    }
}
