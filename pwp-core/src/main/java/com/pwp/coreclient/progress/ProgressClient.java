package com.pwp.coreclient.progress;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pwp.api.progress.LevelCurve;
import com.pwp.api.progress.WeeklyQuests;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.ProgressData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Клиентская сторона прогресса (этапы 5–7 беты): задания недели и уровень для карточки «Задания», прогресс после
 * матча для экрана итогов, ответ на «Баг или идея». Данные только с сервера ({@code DataResponse}); здесь — кэш и
 * строки для {@link InfoBlock}. Только клиентский поток.
 */
@OnlyIn(Dist.CLIENT)
public final class ProgressClient {
    private static final Logger LOG = LoggerFactory.getLogger(ProgressClient.class);

    /** Состояние загрузки заданий. */
    public enum State {
        LOADING,
        OK,
        OFFLINE
    }

    public static State weeklyState = State.LOADING;
    /** {@code {weekStart, endsAt, quests, level, founder}} или null. */
    public static JsonObject weekly;
    /** Прогресс после матча: {@code {offline} | {xp, level: {before, after}, quests, founder}}; null — ещё нет. */
    public static JsonObject matchProgress;
    /** Ответ на «Баг или идея»: {@code {ok, key, arg}}; null — ещё нет. */
    public static JsonObject feedbackResult;
    /** Меняется при любом новом ответе — экраны перекладывают блоки. */
    public static int version;

    private ProgressClient() {}

    public static void init() {
        ClientDataResponses.listen(ProgressClient::onData);
    }

    static void onData(String type, String json) {
        try {
            switch (type) {
                case ProgressData.QUESTS_TYPE -> {
                    JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                    boolean ok = o.has("ok") && o.get("ok").getAsBoolean() && o.has("data");
                    weekly = ok ? o.getAsJsonObject("data") : null;
                    weeklyState = ok ? State.OK : State.OFFLINE;
                    version++;
                }
                case ProgressData.MATCH_PROGRESS_TYPE -> {
                    matchProgress = JsonParser.parseString(json).getAsJsonObject();
                    version++;
                }
                case ProgressData.FEEDBACK_RESULT_TYPE -> {
                    feedbackResult = JsonParser.parseString(json).getAsJsonObject();
                    version++;
                }
                default -> {}
            }
        } catch (RuntimeException e) {
            LOG.warn("Прогресс: ответ {} не разобран", type, e);
        }
    }

    public static void requestWeekly() {
        // без соединения (превью «Главной» лобби в галерее) — не спрашивать: sendToServer падает с NPE
        if (net.minecraft.client.Minecraft.getInstance().getConnection() == null) return;
        weeklyState = State.LOADING;
        version++;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(ProgressData.QUESTS_TYPE, ""));
    }

    /** Новый экран итогов: прогресс прошлого матча не показываем. */
    public static void resetMatch() {
        matchProgress = null;
        version++;
    }

    // ===================================================== строки блоков

    static String num(long v) {
        return String.format("%,d", v);
    }

    private static int i(JsonObject o, String k, int def) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : def;
    }

    private static long l(JsonObject o, String k, long def) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsLong() : def;
    }

    private static boolean b(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean();
    }

    public static LevelCurve.Level level(JsonObject o) {
        return o == null ? null : new LevelCurve.Level(i(o, "level", 1), l(o, "xp", 0));
    }

    /**
     * Полоса уровня. {@code before} — уровень до матча (null — просто текущий), {@code gained} — XP за матч и
     * задания (≤ 0 — не показывать).
     */
    public static List<InfoBlock.Row> levelRows(LevelCurve.Level after, LevelCurve.Level before, long gained) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (after == null) return rows;
        Component label = before != null && before.level() != after.level()
                ? Component.translatable("pwp_core.progress.level_up", before.level(), after.level())
                : Component.translatable("pwp_core.progress.level", after.level());
        float ghost = before == null ? -1F : before.level() == after.level() ? before.fraction() : 0F;
        rows.add(InfoBlock.Row.bar(
                label,
                Component.translatable("pwp_core.progress.xp_of", num(after.xp()), num(after.cost())),
                after.fraction(),
                ghost,
                PWPTheme.Styles.Progress.FILL_XP));
        rows.add(InfoBlock.Row.text(
                Component.translatable("pwp_core.progress.to_next", after.level() + 1, num(after.toNext()))));
        if (gained > 0) {
            rows.add(InfoBlock.Row.accent(
                    Component.translatable("pwp_core.progress.gained"),
                    Component.translatable("pwp_core.progress.xp_plus", num(gained))));
        }
        return rows;
    }

    /** Задание: название с целью из lang ({@code pwp_core.quest.<kind>}). */
    public static Component questTitle(JsonObject q) {
        WeeklyQuests.Kind k =
                WeeklyQuests.Kind.byId(q.has("kind") ? q.get("kind").getAsString() : "");
        int target = i(q, "target", 0);
        return k == null ? Component.literal(String.valueOf(q.get("id"))) : Component.translatable(k.langKey(), target);
    }

    public static List<InfoBlock.Row> questRows(JsonArray quests) {
        List<InfoBlock.Row> rows = new ArrayList<>();
        if (quests == null) return rows;
        for (JsonElement e : quests) {
            if (!e.isJsonObject()) continue;
            JsonObject q = e.getAsJsonObject();
            int target = Math.max(1, i(q, "target", 1));
            int progress = Math.min(target, i(q, "progress", 0));
            boolean done = b(q, "done") || progress >= target;
            Component value = done
                    ? Component.translatable("pwp_core.quest.done")
                    : Component.translatable("pwp_core.quest.progress", progress, target);
            int color = done ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Styles.Progress.FILL_XP;
            rows.add(new InfoBlock.Row(
                    questTitle(q),
                    value,
                    done ? PWPTheme.Colors.SUCCESS_LIGHT : PWPTheme.Text.BODY,
                    progress / (float) target,
                    -1F,
                    color));
            Component reward = Component.translatable(
                    "pwp_core.quest.reward", num(i(q, "rewardXp", 0)), num(i(q, "rewardCoins", 0)));
            rows.add(
                    b(q, "justDone")
                            ? InfoBlock.Row.accent(Component.translatable("pwp_core.quest.just_done"), reward)
                            : InfoBlock.Row.text(reward));
        }
        return rows;
    }

    /** «Неделя закончится через 3 д 4 ч» по {@code endsAt} (epoch ms). */
    public static Component weekLeft(long endsAt, long now) {
        long min = Math.max(0, (endsAt - now) / 60_000);
        long d = min / (60 * 24), h = (min / 60) % 24, m = min % 60;
        Component left = d > 0
                ? Component.translatable("pwp_core.time.days_hours", d, h)
                : Component.translatable("pwp_core.time.hours_minutes", h, m);
        return Component.translatable("pwp_core.quest.week_left", left);
    }
}
