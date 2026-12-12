package com.pwp.coreclient.social;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.pwp.api.social.SocialConfig;
import com.pwp.coreclient.gui.theme.PWPTheme;
import com.pwp.coreclient.gui.theme.PWPTheme.Colors;
import com.pwp.coreclient.gui.theme.PWPTheme.Spacing;
import com.pwp.coreclient.gui.theme.PWPTheme.Styles;
import com.pwp.coreclient.network.PacketHandler;
import com.pwp.coreclient.network.data.ClientDataResponses;
import com.pwp.coreclient.network.data.DataRequest;
import com.pwp.coreclient.network.data.DataRequests;
import com.pwp.coreclient.network.data.SocialAdmin;
import com.pwp.coreclient.ui.UIButton;
import com.pwp.coreclient.ui.UIDraw;
import com.pwp.coreclient.ui.UIIcon;
import com.pwp.coreclient.ui.UIScrollList;
import com.pwp.coreclient.ui.UITabs;
import com.pwp.coreclient.ui.layout.Flow;
import com.pwp.coreclient.ui.layout.Rect;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * «Сообщество» для админа ({@code docs/SOCIAL_PLAN.md} §6.6): вкладки «Пати», «Кланы», «Друзья», «Discord»; список
 * настроек с текущим значением, внизу — выбранная: что она делает и кнопки (вкл/выкл или −/+). Каждое нажатие —
 * одно значение в core ({@link SocialAdmin.Set}, ADMIN+, аудит), серверы подхватят за минуту, этот — сразу. Значения
 * по умолчанию подписаны. Превью: {@code /pwpui open core.social_cfg}.
 */
@OnlyIn(Dist.CLIENT)
public class SocialConfigScreen extends SocialScreen {
    private static final Logger LOG = LoggerFactory.getLogger(SocialConfigScreen.class);
    private static final int ROW_H = 16;

    /** Поле формы: границы из core и текущее значение. */
    record Field(String key, SocialConfig.Group group, int def, int min, int max, boolean flag, int value) {}

    private static volatile List<Field> fields = List.of();
    private static volatile boolean loaded;
    private static volatile boolean failed;
    private static volatile int version;
    private static volatile Component lastResult = Component.empty();
    private static volatile boolean lastOk;
    private static boolean listening;

    private SocialConfig.Group group = SocialConfig.Group.PARTY;
    private String selected = "";
    private int shownResult;
    private final Map<String, Integer> pending = new HashMap<>();
    private List<Field> previewFields;

    private Rect infoRect = Rect.of(0, 0, 0, 0);
    private Field info;
    private Rect captionRect = Rect.of(0, 0, 0, 0);
    private Component caption = Component.empty();

    public SocialConfigScreen(Screen parent) {
        this(parent, false);
    }

    private SocialConfigScreen(Screen parent, boolean preview) {
        super(Component.translatable("pwp_core.social_cfg.title"), parent, preview);
        listen();
    }

    public static SocialConfigScreen preview(String group) {
        SocialConfigScreen s = new SocialConfigScreen(null, true);
        List<Field> f = new ArrayList<>();
        SocialConfig d = SocialConfig.defaults().with(SocialConfig.CLAN_MAX_MEMBERS, 40);
        for (SocialConfig.Field x : SocialConfig.FIELDS)
            f.add(new Field(x.key(), x.group(), x.def(), x.min(), x.max(), x.flag(), d.get(x.key())));
        s.previewFields = f;
        if (group != null) s.group = SocialConfig.Group.valueOf(group);
        s.selected = SocialConfig.CLAN_MAX_MEMBERS;
        return s;
    }

    private static void listen() {
        if (listening) return;
        listening = true;
        ClientDataResponses.listen((type, json) -> {
            try {
                if (SocialAdmin.TYPE.equals(type)) {
                    List<Field> f = parse(JsonParser.parseString(json).getAsJsonObject());
                    boolean ok = JsonParser.parseString(json).getAsJsonObject().has("fields");
                    Minecraft.getInstance().execute(() -> {
                        fields = f;
                        loaded = true;
                        failed = !ok;
                        version++;
                    });
                } else if (DataRequests.ACTION_RESULT.equals(type)) {
                    JsonObject o = JsonParser.parseString(json).getAsJsonObject();
                    if (!SocialAdmin.SET.equals(str(o, "action"))) return;
                    boolean ok = o.has("success") && o.get("success").getAsBoolean();
                    String err = str(o, "error");
                    Minecraft.getInstance().execute(() -> {
                        lastOk = ok;
                        lastResult = ok
                                ? Component.translatable("pwp_core.social_cfg.saved")
                                : I18n.exists(err) ? Component.translatable(err) : Component.literal(err);
                        version++;
                    });
                }
            } catch (JsonParseException | IllegalStateException | UnsupportedOperationException e) {
                LOG.warn("Настройки сообщества: битый ответ {}", type, e);
            }
        });
    }

    private static List<Field> parse(JsonObject o) {
        List<Field> out = new ArrayList<>();
        if (!o.has("fields") || !o.get("fields").isJsonArray()) return out;
        for (JsonElement e : o.getAsJsonArray("fields")) {
            JsonObject f = e.getAsJsonObject();
            SocialConfig.Group g;
            try {
                g = SocialConfig.Group.valueOf(str(f, "group"));
            } catch (IllegalArgumentException ex) {
                continue; // новая группа core, которой нет в этой версии мода
            }
            out.add(new Field(
                    str(f, "key"),
                    g,
                    f.get("def").getAsInt(),
                    f.get("min").getAsInt(),
                    f.get("max").getAsInt(),
                    f.get("flag").getAsBoolean(),
                    f.get("value").getAsInt()));
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    private List<Field> all() {
        return previewFields != null ? previewFields : fields;
    }

    @Override
    protected int dataVersion() {
        return previewFields != null ? 0 : version;
    }

    @Override
    public void added() {
        super.added();
        if (!preview) request();
    }

    private static void request() {
        if (Minecraft.getInstance().getConnection() == null) return;
        PacketHandler.INSTANCE.sendToServer(new DataRequest(SocialAdmin.TYPE, ""));
    }

    @Override
    protected void build(Rect r) {
        int bh = Spacing.BUTTON_SMALL_HEIGHT;
        captionRect = Rect.of(0, 0, 0, 0);
        infoRect = Rect.of(0, 0, 0, 0);
        info = null;
        if (previewFields == null
                && shownResult != version
                && !lastResult.getString().isEmpty()) {
            shownResult = version;
            status(lastResult, lastOk);
            pending.clear();
        }
        if (previewFields == null && (!loaded || failed)) {
            captionRect = r;
            caption = Component.translatable(failed ? "pwp_core.social_cfg.offline" : "pwp_core.social_cfg.loading");
            return;
        }
        List<SocialConfig.Group> groups = List.of(SocialConfig.Group.values());
        List<Component> labels = new ArrayList<>();
        for (SocialConfig.Group g : groups)
            labels.add(Component.translatable(
                    "pwp_core.social_cfg.group." + g.name().toLowerCase(Locale.ROOT)));
        UITabs tabs = new UITabs(r.x(), r.y(), r.w(), labels, i -> {
            group = groups.get(i);
            selected = "";
            rebuildWidgets();
        });
        tabs.select(groups.indexOf(group), false);
        layer.add(tabs);
        int th = Spacing.BUTTON_TAB_HEIGHT + Spacing.SM;
        Font font = Minecraft.getInstance().font;
        int infoH = font.lineHeight * 3 + Spacing.SM;
        Rect listR = Rect.of(r.x(), r.y() + th, r.w(), r.h() - th - infoH - bh - 2 * Spacing.XS);
        List<Field> rows = new ArrayList<>();
        for (Field f : all()) if (f.group() == group) rows.add(f);
        UIScrollList<Field> list = new UIScrollList<>(listR.x(), listR.y(), listR.w(), listR.h(), ROW_H, this::row);
        list.setItems(rows);
        Field sel = null;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).key().equals(selected)) {
                list.select(i);
                sel = rows.get(i);
            }
        }
        if (sel == null && !rows.isEmpty()) {
            sel = rows.get(0);
            selected = sel.key();
            list.select(0);
        }
        list.onSelect(f -> {
            selected = f.key();
            rebuildWidgets();
        });
        layer.add(list);
        if (sel == null) return;
        info = sel;
        infoRect = Rect.of(r.x(), listR.bottom() + Spacing.XS, r.w(), infoH);
        Rect ctl = Rect.of(r.x(), infoRect.bottom() + Spacing.XS, r.w(), bh);
        Field f = sel;
        int v = value(f);
        if (f.flag()) {
            Rect[] a = Flow.row(ctl, Spacing.XS, Flow.Justify.START, Flow.flex(1), Spacing.BUTTON_WIDTH);
            add(
                    new UIButton(
                                    Component.translatable(
                                            v != 0 ? "pwp_core.social_cfg.turn_off" : "pwp_core.social_cfg.turn_on"),
                                    () -> set(f, v != 0 ? 0 : 1))
                            .style(v != 0 ? UIButton.Style.DARK : UIButton.Style.ACCENT)
                            .icon(v != 0 ? UIIcon.CLOSE : UIIcon.CHECK),
                    a[1]);
        } else {
            int big = Math.max(1, (f.max() - f.min()) / 10);
            Rect[] a = Flow.row(
                    ctl,
                    Spacing.XS,
                    Flow.Justify.START,
                    Flow.flex(1),
                    Flow.flex(1),
                    Flow.flex(1),
                    Flow.flex(1),
                    Flow.flex(1),
                    Flow.flex(3)); // «По умолчанию (N)» — длинная подпись, ей места больше
            stepButton(a[1], "−" + big, f, v - big);
            stepButton(a[2], "−1", f, v - 1);
            stepButton(a[3], "+1", f, v + 1);
            stepButton(a[4], "+" + big, f, v + big);
            UIButton def = add(
                    new UIButton(Component.translatable("pwp_core.social_cfg.reset", f.def()), () -> set(f, f.def()))
                            .style(UIButton.Style.DARK),
                    a[5]);
            def.setEnabled(v != f.def());
        }
    }

    private void stepButton(Rect r, String label, Field f, int to) {
        int clamped = Math.max(f.min(), Math.min(f.max(), to));
        UIButton b = add(new UIButton(Component.literal(label), () -> set(f, clamped)).style(UIButton.Style.DARK), r);
        b.setEnabled(clamped != value(f));
    }

    private int value(Field f) {
        Integer p = pending.get(f.key());
        return p != null ? p : f.value();
    }

    private void set(Field f, int v) {
        if (previewFields != null) {
            LOG.info("[PWPUI] social_cfg: {}={} (preview — без пакета)", f.key(), v);
            return;
        }
        pending.put(f.key(), v);
        PacketHandler.INSTANCE.sendToServer(new SocialAdmin.Set(f.key(), v));
        rebuildWidgets();
    }

    private void row(GuiGraphics g, Field f, int x, int y, int w, int h, boolean hover, boolean sel) {
        Font font = Minecraft.getInstance().font;
        if (sel || hover) g.fill(x, y, x + w, y + h, sel ? Styles.Control.BG_SELECTED : Styles.Control.BG_HOVER);
        int cy = y + (h - font.lineHeight) / 2 + 1;
        int v = value(f);
        Component val = f.flag()
                ? Component.translatable(v != 0 ? "pwp_core.social_cfg.on" : "pwp_core.social_cfg.off")
                : Component.literal(String.valueOf(v));
        int vw = font.width(val);
        UIDraw.text(
                g,
                font,
                UIDraw.ellipsize(font, Component.translatable(labelKey(f.key())), w - vw - Spacing.SM - 8),
                x + 4,
                cy,
                PWPTheme.Text.BODY,
                false);
        int color = v != f.def() ? Colors.ACCENT : PWPTheme.Text.MUTED;
        if (f.flag()) color = v != 0 ? Colors.SUCCESS_LIGHT : PWPTheme.Text.MUTED;
        UIDraw.text(g, font, val, x + w - vw - 4, cy, color, false);
    }

    static String labelKey(String key) {
        return "pwp_core.social_cfg." + key.replace('.', '_').toLowerCase(Locale.ROOT);
    }

    @Override
    protected void renderUnder(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Font font = Minecraft.getInstance().font;
        if (info != null && infoRect.w() > 0) {
            UIDraw.text(
                    g,
                    font,
                    UIDraw.ellipsize(font, Component.translatable(labelKey(info.key())), infoRect.w()),
                    infoRect.x(),
                    infoRect.y(),
                    PWPTheme.Text.HEADING,
                    false);
            Component desc = Component.translatable(
                    info.flag() ? "pwp_core.social_cfg.flag_hint" : "pwp_core.social_cfg.range_hint",
                    Component.translatable(labelKey(info.key()) + ".desc"),
                    info.min(),
                    info.max(),
                    info.flag()
                            ? Component.translatable(
                                    info.def() != 0 ? "pwp_core.social_cfg.on" : "pwp_core.social_cfg.off")
                            : Component.literal(String.valueOf(info.def())));
            caption(
                    g,
                    font,
                    desc,
                    Rect.of(
                            infoRect.x(),
                            infoRect.y() + font.lineHeight + 2,
                            infoRect.w(),
                            infoRect.h() - font.lineHeight - 2),
                    PWPTheme.Text.MUTED);
        }
        if (captionRect.w() > 0) caption(g, font, caption, captionRect, PWPTheme.Text.MUTED);
    }
}
